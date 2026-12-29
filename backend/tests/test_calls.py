from datetime import UTC, datetime, timedelta
from typing import Any

import pytest
from httpx import AsyncClient

from app.modules.aura import rules
from app.modules.calls import service as call_service
from tests.conftest import SignUp, upload_image


async def _publish(client: AsyncClient, creator: dict[str, str], title: str, domain: str = "photo") -> str:
    media_id = await upload_image(client, creator)
    response = await client.post(
        "/v1/contents", json={"domain": domain, "title": title, "media_id": media_id}, headers=creator
    )
    assert response.status_code == 201, response.text
    return str(response.json()["id"])


async def _recognised(client: AsyncClient, sign_up: SignUp, handle: str) -> dict[str, str]:
    """Un créateur qui atteint le palier 8 en photo : seul à recevoir de l'aura, il est en tête du domaine."""
    curator = await sign_up(handle)
    work = await _publish(client, curator, "Référence")
    fan = await sign_up(f"{handle}.fan")
    response = await client.post(f"/v1/contents/{work}/aura", json={"points": 3, "watched_ratio": 1}, headers=fan)
    assert response.status_code == 200
    return curator


async def _launch(client: AsyncClient, curator: dict[str, str], theme: str = "Nuit bleue") -> Any:
    response = await client.post(
        "/v1/calls", json={"domain": "photo", "theme": theme, "duration_days": 7}, headers=curator
    )
    assert response.status_code == 201, response.text
    return response.json()


async def _enter(client: AsyncClient, who: dict[str, str], call_id: str, title: str) -> Any:
    media_id = await upload_image(client, who)
    response = await client.post(
        f"/v1/calls/{call_id}/entries", json={"title": title, "media_id": media_id}, headers=who
    )
    assert response.status_code == 200, response.text
    return response.json()


def _content(call: Any, title: str) -> str:
    return str(next(e["content"]["id"] for e in call["entries"] if e["content"]["title"] == title))


async def test_launching_requires_palier_8_in_the_domain(client: AsyncClient, sign_up: SignUp) -> None:
    newcomer = await sign_up("debutant")
    response = await client.post(
        "/v1/calls", json={"domain": "photo", "theme": "Nuit", "duration_days": 7}, headers=newcomer
    )
    assert response.status_code == 403
    assert "palier 8" in response.json()["message"]

    curator = await _recognised(client, sign_up, "curatrice")
    bad = await client.post("/v1/calls", json={"domain": "photo", "theme": "Nuit", "duration_days": 5}, headers=curator)
    assert bad.status_code == 403
    call = await _launch(client, curator)
    assert call["status"] == "open" and call["reserve"] == 5 and call["can_enter"] is False and call["can_vote"]
    anonymous = (await client.get(f"/v1/calls/{call['id']}")).json()
    assert not anonymous["can_vote"] and not anonymous["can_enter"]


async def test_anyone_but_the_organizer_enters_once_with_names_shown(client: AsyncClient, sign_up: SignUp) -> None:
    curator = await _recognised(client, sign_up, "curatrice")
    call = await _launch(client, curator)
    lina = await sign_up("lina")
    after = await _enter(client, lina, call["id"], "Néon")
    assert after["my_entry_sent"] and not after["can_enter"]
    assert after["entries"][0]["author"]["handle"] == "lina" and after["entries"][0]["is_mine"]

    media_id = await upload_image(client, lina)
    again = await client.post(
        f"/v1/calls/{call['id']}/entries", json={"title": "Bis", "media_id": media_id}, headers=lina
    )
    assert again.status_code == 409
    media_id = await upload_image(client, curator)
    own = await client.post(
        f"/v1/calls/{call['id']}/entries", json={"title": "X", "media_id": media_id}, headers=curator
    )
    assert own.status_code == 403

    # l'œuvre entre aussi dans le salon, avec son nom
    library = (await client.get("/v1/salons/photo/library", params={"sort": "recent"})).json()
    assert library[0]["content"]["title"] == "Néon" and library[0]["creator"]["handle"] == "lina"


async def test_reserve_rules_and_hidden_scores(client: AsyncClient, sign_up: SignUp) -> None:
    curator = await _recognised(client, sign_up, "curatrice")
    call = await _launch(client, curator)
    lina, omar, nour, visitor = [await sign_up(h) for h in ("lina", "omar", "nour", "visiteur")]
    for who, title in ((lina, "Néon"), (omar, "Brume"), (nour, "Quai")):
        call = await _enter(client, who, call["id"], title)
    vote = f"/v1/calls/{call['id']}/votes"

    assert (
        await client.post(vote, json={"content_id": _content(call, "Néon"), "points": 2}, headers=lina)
    ).status_code == 403
    ok = await client.post(vote, json={"content_id": _content(call, "Néon"), "points": 2}, headers=visitor)
    assert ok.status_code == 200
    body = ok.json()
    assert body["reserve_left"] == 3
    assert next(e for e in body["entries"] if e["content"]["title"] == "Néon")["my_points"] == 2
    assert all(e["score"] == 0 and e["rank"] == 0 for e in body["entries"])  # caché jusqu'à la clôture

    too_much = await client.post(vote, json={"content_id": _content(call, "Néon"), "points": 1}, headers=visitor)
    assert too_much.status_code == 403 and "2 points" in too_much.json()["message"]
    await client.post(vote, json={"content_id": _content(call, "Brume"), "points": 2}, headers=visitor)
    over = await client.post(vote, json={"content_id": _content(call, "Quai"), "points": 2}, headers=visitor)
    assert over.status_code == 403 and "Il te reste 1 point" in over.json()["message"]

    # la réserve ne compte pas dans l'aura des œuvres
    assert all(e["aura"]["plus"] == 0 for e in body["entries"])


async def test_closing_ranks_entries_and_weights_close_supporters(
    client: AsyncClient, sign_up: SignUp, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setattr(rules, "CLOSE_MIN_GIFTS", 2)
    curator = await _recognised(client, sign_up, "curatrice")
    call = await _launch(client, curator)
    lina, omar = await sign_up("lina"), await sign_up("omar")
    call = await _enter(client, lina, call["id"], "Néon")
    call = await _enter(client, omar, call["id"], "Brume")
    # deux proches d'Omar (ils lui ont surtout donné) et un visiteur pour Lina
    omar_work = await _publish(client, omar, "Ancienne")
    supporters = [await sign_up(f"proche{i}") for i in range(2)]
    for s in supporters:
        for _ in range(2):
            await client.post(f"/v1/contents/{omar_work}/aura", json={"points": 1, "watched_ratio": 1}, headers=s)
    vote = f"/v1/calls/{call['id']}/votes"
    for s in supporters:
        await client.post(vote, json={"content_id": _content(call, "Brume"), "points": 2}, headers=s)
    await client.post(vote, json={"content_id": _content(call, "Néon"), "points": 2}, headers=await sign_up("visiteur"))

    later = datetime.now(UTC) + timedelta(days=8)
    monkeypatch.setattr(call_service, "now", lambda: later)
    closed = (await client.get(f"/v1/calls/{call['id']}")).json()
    assert closed["status"] == "closed" and closed["reserve_left"] == 0 and not closed["can_enter"]
    assert [e["content"]["title"] for e in closed["entries"]] == ["Néon", "Brume"]
    assert [e["rank"] for e in closed["entries"]] == [1, 2]
    assert closed["entries"][0]["score"] > closed["entries"][1]["score"] > 0

    spotlight = (await client.get("/v1/calls", params={"listing": "spotlight", "domain": "photo"})).json()
    assert [c["theme"] for c in spotlight] == ["Nuit bleue"]
    assert (await client.get("/v1/calls", params={"listing": "open"})).json() == []
    refused = await client.post(vote, json={"content_id": _content(call, "Néon"), "points": 1}, headers=omar)
    assert refused.status_code == 403

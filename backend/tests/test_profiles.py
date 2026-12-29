from datetime import UTC, datetime, timedelta

import pytest
from httpx import AsyncClient

from app.modules.battles import service as battle_service
from app.modules.calls import service as call_service
from tests.conftest import SignUp, upload_image


async def _publish(client: AsyncClient, creator: dict[str, str], title: str, domain: str = "photo") -> str:
    media_id = await upload_image(client, creator)
    response = await client.post(
        "/v1/contents", json={"domain": domain, "title": title, "media_id": media_id}, headers=creator
    )
    assert response.status_code == 201, response.text
    return str(response.json()["id"])


async def test_unknown_creator_is_404(client: AsyncClient) -> None:
    assert (await client.get("/v1/creators/personne")).status_code == 404


async def test_profile_shows_works_aura_and_palmares(
    client: AsyncClient, sign_up: SignUp, monkeypatch: pytest.MonkeyPatch
) -> None:
    lina, karim, fan = await sign_up("lina"), await sign_up("karim"), await sign_up("fan")
    work = await _publish(client, lina, "Rivage")
    await client.post(f"/v1/contents/{work}/aura", json={"points": 3, "watched_ratio": 1}, headers=fan)

    # appel à œuvres : Lina l'organise (palier 8), Karim y gagne la 1re place
    call = (
        await client.post("/v1/calls", json={"domain": "photo", "theme": "Nuit", "duration_days": 3}, headers=lina)
    ).json()
    media_id = await upload_image(client, karim)
    entered = (
        await client.post(
            f"/v1/calls/{call['id']}/entries", json={"title": "Néon", "media_id": media_id}, headers=karim
        )
    ).json()
    neon = entered["entries"][0]["content"]["id"]
    await client.post(f"/v1/calls/{call['id']}/votes", json={"content_id": neon, "points": 2}, headers=fan)

    # battle entre Lina et Karim : sa participation reste anonyme tant qu'elle court
    battle = (
        await client.post(
            "/v1/battles",
            json={"domain": "photo", "theme": "Brume", "duration_hours": 24, "invitees": ["karim"]},
            headers=lina,
        )
    ).json()
    await client.post(f"/v1/battles/{battle['id']}/respond", json={"accept": True}, headers=karim)
    for who, title in ((lina, "Voile"), (karim, "Écume")):
        media_id = await upload_image(client, who)
        await client.post(f"/v1/battles/{battle['id']}/entry", json={"title": title, "media_id": media_id}, headers=who)

    running = (await client.get("/v1/creators/karim")).json()
    assert [w["content"]["title"] for w in running["works"]] == ["Néon"]
    assert running["palmares"] == []

    later = datetime.now(UTC) + timedelta(days=4)
    monkeypatch.setattr(call_service, "now", lambda: later)
    monkeypatch.setattr(battle_service, "now", lambda: later)
    karim_profile = (await client.get("/v1/creators/Karim")).json()
    assert karim_profile["creator"] == {"handle": "karim", "display_name": "Karim", "avatar_url": ""}
    assert {w["content"]["title"] for w in karim_profile["works"]} == {"Néon", "Écume"}
    kinds = {(p["kind"], p["theme"], p["rank"]) for p in karim_profile["palmares"]}
    assert ("call", "Nuit", 1) in kinds and any(k == "battle" and t == "Brume" for k, t, _ in kinds)

    lina_profile = (await client.get("/v1/creators/lina")).json()
    assert lina_profile["auras"][0]["domain"] == "photo" and lina_profile["auras"][0]["score"] > 0

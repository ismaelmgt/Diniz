from datetime import UTC, datetime, timedelta
from typing import Any

import pytest
from httpx import AsyncClient

from app.modules.aura import rules
from app.modules.battles import service as battle_service
from tests.conftest import SignUp, upload_image


async def _challenge(
    client: AsyncClient, challenger: dict[str, str], invitees: list[str], theme: str = "Lumière"
) -> Any:
    response = await client.post(
        "/v1/battles",
        json={"domain": "cinema", "theme": theme, "duration_hours": 24, "invitees": invitees},
        headers=challenger,
    )
    assert response.status_code == 201, response.text
    return response.json()


async def _respond(client: AsyncClient, who: dict[str, str], battle_id: str, accept: bool = True) -> Any:
    response = await client.post(f"/v1/battles/{battle_id}/respond", json={"accept": accept}, headers=who)
    assert response.status_code == 200, response.text
    return response.json()


async def _enter(client: AsyncClient, who: dict[str, str], battle_id: str, title: str) -> Any:
    media_id = await upload_image(client, who)
    response = await client.post(
        f"/v1/battles/{battle_id}/entry", json={"title": title, "media_id": media_id}, headers=who
    )
    assert response.status_code == 200, response.text
    return response.json()


async def test_battle_starts_when_everyone_has_answered(client: AsyncClient, sign_up: SignUp) -> None:
    nadia, karim = await sign_up("nadia"), await sign_up("karim")
    battle = await _challenge(client, nadia, ["karim"])
    assert battle["status"] == "pending" and not battle["started"]
    invitations = (await client.get("/v1/battles", params={"scope": "invitations"}, headers=karim)).json()
    assert [b["theme"] for b in invitations] == ["Lumière"]
    assert invitations[0]["my_role"] == "invited"
    active = await _respond(client, karim, battle["id"])
    assert active["status"] == "active" and active["started"]
    assert active["participants_count"] == 2


async def test_a_refusal_stays_private_and_cancels_a_duel(client: AsyncClient, sign_up: SignUp) -> None:
    nadia, karim = await sign_up("nadia"), await sign_up("karim")
    battle = await _challenge(client, nadia, ["karim"])
    after = await _respond(client, karim, battle["id"], accept=False)
    assert after["status"] == "cancelled"
    assert "declined" not in str(after)


async def test_a_refusal_does_not_stop_the_others(client: AsyncClient, sign_up: SignUp) -> None:
    nadia, karim, lina = await sign_up("nadia"), await sign_up("karim"), await sign_up("lina")
    battle = await _challenge(client, nadia, ["karim", "lina"])
    await _respond(client, karim, battle["id"], accept=False)
    active = await _respond(client, lina, battle["id"])
    assert active["status"] == "active" and active["participants_count"] == 2


async def test_cannot_challenge_the_same_person_twice_a_month(client: AsyncClient, sign_up: SignUp) -> None:
    nadia = await sign_up("nadia")
    await sign_up("karim")
    await _challenge(client, nadia, ["karim"])
    again = await client.post(
        "/v1/battles",
        json={"domain": "cinema", "theme": "Encore", "duration_hours": 24, "invitees": ["karim"]},
        headers=nadia,
    )
    assert again.status_code == 403


async def test_entries_are_anonymous_in_the_feed_until_the_end(client: AsyncClient, sign_up: SignUp) -> None:
    nadia, karim = await sign_up("nadia"), await sign_up("karim")
    battle = await _challenge(client, nadia, ["karim"])
    await _respond(client, karim, battle["id"])
    await _enter(client, nadia, battle["id"], "Aube")
    detail = await _enter(client, karim, battle["id"], "Crépuscule")
    assert detail["entries_count"] == 2 and all(not e["revealed"] for e in detail["entries"])
    assert {e["author"]["display_name"] for e in detail["entries"]} == {"Participation anonyme"}
    feed = (await client.get("/v1/feed/recent")).json()
    assert all(item["creator"]["display_name"] == "Participation anonyme" for item in feed)
    assert all(item["battle"][0]["theme"] == "Lumière" for item in feed)


async def test_close_supporter_vote_weighs_a_tenth(
    client: AsyncClient, sign_up: SignUp, monkeypatch: pytest.MonkeyPatch
) -> None:
    # Un proche se constitue sur plusieurs semaines ; le plafond hebdomadaire (3 points par créateur) empêche
    # de le reproduire en une seule semaine de test : on abaisse donc le seuil à 2 dons pour ce test.
    monkeypatch.setattr(rules, "CLOSE_MIN_GIFTS", 2)
    nadia, karim, fan = await sign_up("nadia"), await sign_up("karim"), await sign_up("fan")
    media_id = await upload_image(client, nadia)
    work = (
        await client.post(
            "/v1/contents", json={"domain": "cinema", "title": "Avant", "media_id": media_id}, headers=nadia
        )
    ).json()
    for _ in range(2):
        await client.post(f"/v1/contents/{work['id']}/aura", json={"points": 1, "watched_ratio": 1}, headers=fan)
    battle = await _challenge(client, nadia, ["karim"])
    await _respond(client, karim, battle["id"])
    detail = await _enter(client, nadia, battle["id"], "Aube")
    entry = detail["entries"][0]["content"]["id"]
    response = await client.post(f"/v1/contents/{entry}/aura", json={"points": 1, "watched_ratio": 1}, headers=fan)
    assert response.status_code == 200, response.text
    gift = response.json()
    assert gift["content"]["plus"] == 0  # 1 point × 0,1 (proche) arrondi à 0


async def test_closing_reveals_authors_ranks_and_stakes(
    client: AsyncClient, sign_up: SignUp, monkeypatch: pytest.MonkeyPatch
) -> None:
    nadia, karim, public = await sign_up("nadia"), await sign_up("karim"), await sign_up("public")
    battle = await _challenge(client, nadia, ["karim"])
    await _respond(client, karim, battle["id"])
    await _enter(client, nadia, battle["id"], "Aube")
    detail = await _enter(client, karim, battle["id"], "Crépuscule")
    aube = next(e for e in detail["entries"] if e["content"]["title"] == "Aube")["content"]["id"]
    await client.post(f"/v1/contents/{aube}/aura", json={"points": 3, "watched_ratio": 1}, headers=public)
    monkeypatch.setattr(battle_service, "now", lambda: datetime.now(UTC) + timedelta(hours=25))
    closed = (await client.get(f"/v1/battles/{battle['id']}")).json()
    assert closed["status"] == "closed"
    winner, second = closed["entries"]
    assert winner["revealed"] and winner["author"]["handle"] == "nadia" and winner["rank"] == 1
    assert winner["share_percent"] == 100.0 and winner["stake"] == pytest.approx(5)
    assert second["stake"] == pytest.approx(-5)
    results = (await client.get("/v1/battles", params={"scope": "results"})).json()
    assert [b["id"] for b in results] == [battle["id"]]


async def test_a_spectator_shares_five_points_between_the_two_works(client: AsyncClient, sign_up: SignUp) -> None:
    """En duel, 5 points à partager : −1 sur l'une, il en reste 4 pour l'autre ; reprendre libère la place."""
    nadia, karim, public = await sign_up("nadia"), await sign_up("karim"), await sign_up("public")
    battle = await _challenge(client, nadia, ["karim"])
    await _respond(client, karim, battle["id"])
    await _enter(client, nadia, battle["id"], "Aube")
    detail = await _enter(client, karim, battle["id"], "Crépuscule")
    aube, nuit = (e["content"]["id"] for e in detail["entries"])

    async def put(work: str, points: int) -> Any:
        return await client.put(
            f"/v1/contents/{work}/aura/mine", json={"points": points, "watched_ratio": 1}, headers=public
        )

    async def mine(work: str) -> Any:
        return (await client.get(f"/v1/contents/{work}/aura/mine", headers=public)).json()

    assert (await put(aube, -1)).json()["mine"] == {"points": -1, "cap": 5, "own": False}
    assert (await mine(nuit))["cap"] == 4
    refused = await put(nuit, 5)
    assert refused.status_code == 403 and "4 points" in refused.json()["message"]
    assert (await mine(aube))["points"] == -1  # un réglage refusé ne défait rien
    assert (await put(nuit, 4)).json()["mine"]["cap"] == 4
    full = await client.post(f"/v1/contents/{aube}/aura", json={"points": -1, "watched_ratio": 1}, headers=public)
    assert full.status_code == 403 and "duel" in full.json()["message"]
    over = await put(nuit, 5)
    assert over.status_code == 403 and "duel" in over.json()["message"]
    assert (await put(nuit, 2)).status_code == 200
    assert (await mine(aube))["cap"] == 3
    # Hors battle, rien ne change : 5 points par œuvre.
    work = await client.post(
        "/v1/contents",
        json={"domain": "cinema", "title": "Libre", "media_id": await upload_image(client, nadia)},
        headers=nadia,
    )
    assert (await mine(work.json()["id"]))["cap"] == 5


async def test_players_do_not_vote_in_their_own_duel(client: AsyncClient, sign_up: SignUp) -> None:
    """Ni pour soi, ni contre (ou pour) l'autre : c'est le public qui choisit."""
    nadia, karim = await sign_up("nadia"), await sign_up("karim")
    battle = await _challenge(client, nadia, ["karim"])
    await _respond(client, karim, battle["id"])
    await _enter(client, nadia, battle["id"], "Aube")
    detail = await _enter(client, karim, battle["id"], "Crépuscule")
    for entry in detail["entries"]:
        work = entry["content"]["id"]
        for player in (nadia, karim):
            given = await client.post(
                f"/v1/contents/{work}/aura", json={"points": -5, "watched_ratio": 1}, headers=player
            )
            assert given.status_code == 403 and "public" in given.json()["message"]
            put = await client.put(
                f"/v1/contents/{work}/aura/mine", json={"points": 2, "watched_ratio": 1}, headers=player
            )
            assert put.status_code == 403
            assert (await client.get(f"/v1/contents/{work}/aura/mine", headers=player)).json()["cap"] == 0


async def test_only_participants_can_send_an_entry(client: AsyncClient, sign_up: SignUp) -> None:
    nadia, karim, other = await sign_up("nadia"), await sign_up("karim"), await sign_up("autre")
    battle = await _challenge(client, nadia, ["karim"])
    await _respond(client, karim, battle["id"])
    media_id = await upload_image(client, other)
    response = await client.post(
        f"/v1/battles/{battle['id']}/entry", json={"title": "Intrus", "media_id": media_id}, headers=other
    )
    assert response.status_code == 404

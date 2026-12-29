"""Blocage et règle des défis."""

from httpx import AsyncClient

from tests.conftest import SignUp, upload_image


async def _publish(client: AsyncClient, creator: dict[str, str], title: str) -> str:
    media_id = await upload_image(client, creator)
    response = await client.post(
        "/v1/contents", json={"domain": "cinema", "title": title, "media_id": media_id}, headers=creator
    )
    assert response.status_code == 201, response.text
    return str(response.json()["id"])


async def _challenge(client: AsyncClient, who: dict[str, str], invitee: str) -> int:
    response = await client.post(
        "/v1/battles",
        json={"domain": "cinema", "theme": "Nuit", "duration_hours": 24, "invitees": [invitee]},
        headers=who,
    )
    return response.status_code


async def test_block_separates_both_ways(client: AsyncClient, sign_up: SignUp) -> None:
    lina, troll = await sign_up("lina"), await sign_up("troll")
    rivage = await _publish(client, lina, "Rivage")
    await _publish(client, troll, "Bruit")
    await client.put("/v1/creators/lina/following", headers=troll)
    assert (await client.put("/v1/creators/troll/block", headers=lina)).status_code == 204

    assert (await client.get("/v1/creators/lina", headers=troll)).status_code == 404
    gift = await client.post(f"/v1/contents/{rivage}/aura", json={"points": 1, "watched_ratio": 1}, headers=troll)
    assert gift.status_code == 404  # comme le reste : l'œuvre n'existe plus pour lui (le blocage ne se devine pas)
    assert (await client.put("/v1/creators/lina/following", headers=troll)).status_code == 404
    assert await _challenge(client, troll, "lina") == 404
    titles = [i["content"]["title"] for i in (await client.get("/v1/feed/recent", headers=lina)).json()]
    assert "Bruit" not in titles and "Rivage" in titles
    assert "Rivage" not in [i["content"]["title"] for i in (await client.get("/v1/feed/recent", headers=troll)).json()]

    mine = (await client.get("/v1/creators/troll", headers=lina)).json()
    assert mine["is_blocked"] is True and mine["works"] == []
    assert [b["account"]["handle"] for b in (await client.get("/v1/me/blocked", headers=lina)).json()] == ["troll"]
    assert (await client.get("/v1/me/stats", headers=lina)).json()["followers_count"] == 0  # abonnement défait

    assert (await client.delete("/v1/creators/troll/block", headers=lina)).status_code == 204
    assert (await client.get("/v1/creators/lina", headers=troll)).status_code == 200


async def test_challenge_policy(client: AsyncClient, sign_up: SignUp) -> None:
    lina, fan, stranger = await sign_up("lina"), await sign_up("fan"), await sign_up("stranger")
    assert (await client.get("/v1/accounts/me", headers=lina)).json()["challenge_policy"] == "everyone"
    await client.put("/v1/creators/lina/following", headers=fan)

    assert (
        await client.put("/v1/accounts/me/challenge-policy", json={"policy": "close"}, headers=lina)
    ).status_code == 204
    assert await _challenge(client, stranger, "lina") == 403
    assert await _challenge(client, fan, "lina") == 201

    await client.put("/v1/accounts/me/challenge-policy", json={"policy": "nobody"}, headers=lina)
    assert await _challenge(client, stranger, "lina") == 403


async def test_search_suggests_accounts_but_not_blocked_ones(client: AsyncClient, sign_up: SignUp) -> None:
    lina, _, _ = await sign_up("lina"), await sign_up("nora"), await sign_up("noam")
    troll = await sign_up("norbert")
    found = (await client.get("/v1/creators/search", params={"q": "@no"}, headers=lina)).json()
    assert [c["handle"] for c in found] == ["noam", "nora", "norbert"]
    assert (await client.put("/v1/creators/norbert/block", headers=lina)).status_code == 204
    found = (await client.get("/v1/creators/search", params={"q": "nor"}, headers=lina)).json()
    assert [c["handle"] for c in found] == ["nora"]
    # Ni soi-même, ni le compte qui m'a bloqué.
    assert (await client.get("/v1/creators/search", params={"q": "lina"}, headers=lina)).json() == []
    assert [
        c["handle"] for c in (await client.get("/v1/creators/search", params={"q": "lin"}, headers=troll)).json()
    ] == []

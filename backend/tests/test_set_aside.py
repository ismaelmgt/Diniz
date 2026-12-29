"""Ce qu'un lecteur écarte de ses fils : un artiste masqué, une œuvre « pas pour moi »."""

from httpx import AsyncClient

from tests.conftest import SignUp, upload_image


async def _publish(client: AsyncClient, creator: dict[str, str], title: str) -> str:
    media_id = await upload_image(client, creator)
    response = await client.post(
        "/v1/contents", json={"domain": "cinema", "title": title, "media_id": media_id}, headers=creator
    )
    assert response.status_code == 201, response.text
    return str(response.json()["id"])


async def _titles(client: AsyncClient, who: dict[str, str] | None = None) -> list[str]:
    response = await client.get("/v1/feed/recent", headers=who or {})
    return [i["content"]["title"] for i in response.json()]


async def test_mute_hides_artist_from_feed_only(client: AsyncClient, sign_up: SignUp) -> None:
    lina, sam, other = await sign_up("lina"), await sign_up("sam"), await sign_up("other")
    await _publish(client, sam, "Bruit")
    await _publish(client, other, "Rivage")
    await client.put("/v1/creators/sam/following", headers=lina)

    assert (await client.put("/v1/creators/sam/mute", headers=lina)).status_code == 204
    assert await _titles(client, lina) == ["Rivage"]
    # Rien ne change pour les autres, ni pour l'artiste : son profil reste ouvert, l'abonnement demeure.
    assert "Bruit" in await _titles(client, other)
    profile = (await client.get("/v1/creators/sam", headers=lina)).json()
    assert [w["content"]["title"] for w in profile["works"]] == ["Bruit"]
    assert profile["is_following"] is True

    # Paramètres → Artistes masqués : on y revient sur sa décision.
    muted = (await client.get("/v1/me/muted", headers=lina)).json()
    assert [m["account"]["handle"] for m in muted] == ["sam"]
    assert (await client.delete("/v1/creators/sam/mute", headers=lina)).status_code == 204
    assert "Bruit" in await _titles(client, lina)
    assert (await client.get("/v1/me/muted", headers=lina)).json() == []


async def test_cannot_mute_oneself(client: AsyncClient, sign_up: SignUp) -> None:
    lina = await sign_up("lina")
    assert (await client.put("/v1/creators/lina/mute", headers=lina)).status_code == 403


async def test_not_for_me_hides_one_work(client: AsyncClient, sign_up: SignUp) -> None:
    lina, sam = await sign_up("lina"), await sign_up("sam")
    bruit = await _publish(client, sam, "Bruit")
    await _publish(client, sam, "Écume")

    assert (await client.put(f"/v1/feed/hidden/{bruit}", headers=lina)).status_code == 204
    assert await _titles(client, lina) == ["Écume"]
    assert "Bruit" in await _titles(client)  # sans compte, le fil reste entier
    profile = (await client.get("/v1/creators/sam", headers=lina)).json()
    assert {w["content"]["title"] for w in profile["works"]} == {"Bruit", "Écume"}

    assert (await client.delete(f"/v1/feed/hidden/{bruit}", headers=lina)).status_code == 204
    assert "Bruit" in await _titles(client, lina)


async def test_not_for_me_unknown_work(client: AsyncClient, sign_up: SignUp) -> None:
    lina = await sign_up("lina")
    missing = "00000000-0000-0000-0000-000000000000"
    assert (await client.put(f"/v1/feed/hidden/{missing}", headers=lina)).status_code == 404

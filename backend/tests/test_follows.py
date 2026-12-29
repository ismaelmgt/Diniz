import pytest
from httpx import AsyncClient

from app.modules.aura import rules
from tests.conftest import SignUp, upload_image


async def _publish(client: AsyncClient, creator: dict[str, str], title: str, domain: str = "cinema") -> str:
    media_id = await upload_image(client, creator)
    response = await client.post(
        "/v1/contents", json={"domain": domain, "title": title, "media_id": media_id}, headers=creator
    )
    assert response.status_code == 201, response.text
    return str(response.json()["id"])


async def test_follow_and_unfollow_a_creator(client: AsyncClient, sign_up: SignUp) -> None:
    lina, fan = await sign_up("lina"), await sign_up("fan")
    await _publish(client, lina, "Rivage")

    assert (await client.put("/v1/creators/lina/following")).status_code == 401  # connexion requise

    followed = await client.put("/v1/creators/Lina/following", headers=fan)
    assert followed.status_code == 200 and followed.json() == {"following": True, "requested": False}

    # le profil, vu par l'abonné, le signale ; le nombre d'abonnés n'est jamais exposé
    profile = (await client.get("/v1/creators/lina", headers=fan)).json()
    assert profile["is_following"] is True and profile["is_me"] is False
    assert "followers" not in profile and "followers_count" not in profile

    # le fil Récent, vu par l'abonné, marque l'œuvre du créateur suivi
    feed = (await client.get("/v1/feed/recent", headers=fan)).json()
    assert feed[0]["is_following"] is True
    # vu sans connexion, aucun abonnement n'est signalé
    assert (await client.get("/v1/feed/recent")).json()[0]["is_following"] is False

    unfollowed = await client.delete("/v1/creators/lina/following", headers=fan)
    assert unfollowed.status_code == 200 and unfollowed.json() == {"following": False, "requested": False}
    assert (await client.get("/v1/creators/lina", headers=fan)).json()["is_following"] is False


async def test_cannot_follow_oneself_or_an_unknown_handle(client: AsyncClient, sign_up: SignUp) -> None:
    lina = await sign_up("lina")
    assert (await client.put("/v1/creators/lina/following", headers=lina)).status_code == 403
    assert (await client.put("/v1/creators/fantome/following", headers=lina)).status_code == 404


async def test_following_twice_is_idempotent_and_my_profile_knows_me(client: AsyncClient, sign_up: SignUp) -> None:
    lina, fan = await sign_up("lina"), await sign_up("fan")
    assert (await client.put("/v1/creators/lina/following", headers=fan)).json()["following"] is True
    assert (await client.put("/v1/creators/lina/following", headers=fan)).json()["following"] is True
    mine = (await client.get("/v1/creators/lina", headers=lina)).json()
    assert mine["is_me"] is True and mine["is_following"] is False


async def test_a_follower_counts_as_a_close_supporter_in_a_battle(
    client: AsyncClient, sign_up: SignUp, monkeypatch: pytest.MonkeyPatch
) -> None:
    # sans aucun don préalable, l'abonnement seul fait du fan un « proche » (vote ×0,1)
    nadia, karim, fan = await sign_up("nadia"), await sign_up("karim"), await sign_up("fan")
    await client.put("/v1/creators/karim/following", headers=fan)

    battle = (
        await client.post(
            "/v1/battles",
            json={"domain": "cinema", "theme": "Nuit", "duration_hours": 24, "invitees": ["karim"]},
            headers=nadia,
        )
    ).json()
    await client.post(f"/v1/battles/{battle['id']}/respond", json={"accept": True}, headers=karim)
    ids = {}
    for who, title in ((nadia, "Aube"), (karim, "Brume")):
        media_id = await upload_image(client, who)
        ids[title] = (
            await client.post(
                f"/v1/battles/{battle['id']}/entry", json={"title": title, "media_id": media_id}, headers=who
            )
        ).json()
    # l'œuvre de karim est anonyme pendant la battle ; on retrouve son content_id via le fil
    karim_content = next(
        i["content"]["id"] for i in (await client.get("/v1/feed/recent")).json() if i["content"]["title"] == "Brume"
    )
    # le fan (proche de karim par abonnement) vote pour karim : son poids ×0,1 (3 points → 0,03 ≈ 0 affiché)
    voted = await client.post(f"/v1/contents/{karim_content}/aura", json={"points": 3, "watched_ratio": 1}, headers=fan)
    assert voted.status_code == 200 and voted.json()["content"]["plus"] == 0

    # hors battle et sans abonnement, les mêmes 3 points pèsent plein (référence)
    outsider = await sign_up("passante")
    other = await _publish(client, karim, "Ailleurs")
    normal = await client.post(f"/v1/contents/{other}/aura", json={"points": 3, "watched_ratio": 1}, headers=outsider)
    assert normal.json()["content"]["plus"] == 3
    _ = rules


async def test_i_see_my_followers_and_can_remove_one(client: AsyncClient, sign_up: SignUp) -> None:
    lina, fan, ami = await sign_up("lina"), await sign_up("fan"), await sign_up("ami")
    await client.put("/v1/creators/lina/following", headers=fan)
    await client.put("/v1/creators/lina/following", headers=ami)

    assert (await client.get("/v1/me/followers")).status_code == 401  # connexion requise
    followers = (await client.get("/v1/me/followers", headers=lina)).json()
    assert [f["account"]["handle"] for f in followers] == ["ami", "fan"]  # le plus récent d'abord
    assert (await client.get("/v1/me/followers", headers=fan)).json() == []

    # retirer un abonné : il ne me suit plus, sans en être prévenu ; l'autre reste
    assert (await client.delete("/v1/me/followers/Fan", headers=lina)).status_code == 204
    assert [f["account"]["handle"] for f in (await client.get("/v1/me/followers", headers=lina)).json()] == ["ami"]
    assert (await client.get("/v1/creators/lina", headers=fan)).json()["is_following"] is False
    assert (await client.get("/v1/me/following", headers=fan)).json() == []
    assert (await client.delete("/v1/me/followers/fantome", headers=lina)).status_code == 404

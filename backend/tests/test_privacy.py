"""Profil privé : demandes d'abonnement, vitrine réservée, retour au public."""

from httpx import AsyncClient

from tests.conftest import SignUp, upload_image


async def test_follow_private_profile_creates_request(client: AsyncClient, sign_up: SignUp) -> None:
    lea = await sign_up("lea")
    sam = await sign_up("sam")
    assert (await client.put("/v1/me/privacy", json={"is_private": True}, headers=lea)).status_code == 204
    assert (await client.get("/v1/accounts/me", headers=lea)).json()["is_private"] is True

    out = (await client.put("/v1/creators/lea/following", headers=sam)).json()
    assert out == {"following": False, "requested": True}

    profile = (await client.get("/v1/creators/lea", headers=sam)).json()
    assert profile["is_locked"] is True and profile["is_requested"] is True
    assert profile["works"] == [] and profile["palmares"] == []

    requests = (await client.get("/v1/me/follow-requests", headers=lea)).json()
    assert [r["requester"]["handle"] for r in requests] == ["sam"]


async def test_accept_unlocks_profile(client: AsyncClient, sign_up: SignUp) -> None:
    lea = await sign_up("lea")
    sam = await sign_up("sam")
    await client.put("/v1/me/privacy", json={"is_private": True}, headers=lea)
    await client.put("/v1/creators/lea/following", headers=sam)

    assert (await client.put("/v1/me/follow-requests/sam", headers=lea)).status_code == 204
    profile = (await client.get("/v1/creators/lea", headers=sam)).json()
    assert profile["is_locked"] is False and profile["is_following"] is True
    assert (await client.get("/v1/me/follow-requests", headers=lea)).json() == []


async def test_decline_and_cancel(client: AsyncClient, sign_up: SignUp) -> None:
    lea = await sign_up("lea")
    sam = await sign_up("sam")
    await client.put("/v1/me/privacy", json={"is_private": True}, headers=lea)
    await client.put("/v1/creators/lea/following", headers=sam)
    assert (await client.delete("/v1/me/follow-requests/sam", headers=lea)).status_code == 204
    assert (await client.get("/v1/creators/lea", headers=sam)).json()["is_requested"] is False

    await client.put("/v1/creators/lea/following", headers=sam)
    out = (await client.delete("/v1/creators/lea/following", headers=sam)).json()
    assert out == {"following": False, "requested": False}
    assert (await client.get("/v1/me/follow-requests", headers=lea)).json() == []


async def test_going_public_accepts_pending(client: AsyncClient, sign_up: SignUp) -> None:
    lea = await sign_up("lea")
    sam = await sign_up("sam")
    await client.put("/v1/me/privacy", json={"is_private": True}, headers=lea)
    await client.put("/v1/creators/lea/following", headers=sam)
    await client.put("/v1/me/privacy", json={"is_private": False}, headers=lea)

    profile = (await client.get("/v1/creators/lea", headers=sam)).json()
    assert profile["is_following"] is True and profile["is_private"] is False


async def test_owner_and_anonymous_views(client: AsyncClient, sign_up: SignUp) -> None:
    lea = await sign_up("lea")
    await client.put("/v1/me/privacy", json={"is_private": True}, headers=lea)
    assert (await client.get("/v1/creators/lea", headers=lea)).json()["is_locked"] is False
    assert (await client.get("/v1/creators/lea")).json()["is_locked"] is True
    assert (await client.put("/v1/me/follow-requests/lea", headers=lea)).status_code == 404


async def test_followers_count_is_mine_only(client: AsyncClient, sign_up: SignUp) -> None:
    lea = await sign_up("lea")
    sam = await sign_up("sam")
    await client.put("/v1/creators/lea/following", headers=sam)
    assert (await client.get("/v1/me/stats", headers=lea)).json()["followers_count"] == 1
    assert "followers_count" not in (await client.get("/v1/creators/lea", headers=sam)).json()
    assert (await client.get("/v1/me/stats")).status_code == 401


async def test_a_private_account_shows_its_works_to_its_followers_only(client: AsyncClient, sign_up: SignUp) -> None:
    lea, sam, noa = await sign_up("lea"), await sign_up("sam"), await sign_up("noa")
    media = await upload_image(client, lea)
    work = (await client.post("/v1/contents", json={"title": "Carnet", "media_id": media}, headers=lea)).json()
    await client.put("/v1/me/privacy", json={"is_private": True}, headers=lea)
    # Sam la suit (demande acceptée) ; Noa non.
    await client.put("/v1/creators/lea/following", headers=sam)
    await client.put("/v1/me/follow-requests/sam", headers=lea)

    async def sees(who: dict[str, str] | None) -> dict[str, bool]:
        headers = who or {}
        return {
            "œuvre": (await client.get(f"/v1/contents/{work['id']}", headers=headers)).status_code == 200,
            "récent": work["id"] in (await client.get("/v1/feed/recent", headers=headers)).text,
        }

    assert await sees(None) == {"œuvre": False, "récent": False}
    assert await sees(noa) == {"œuvre": False, "récent": False}
    assert work["id"] not in (await client.get("/v1/feed/for-you", headers=noa)).text
    assert await sees(sam) == {"œuvre": True, "récent": True}
    assert await sees(lea) == {"œuvre": True, "récent": True}

    # De nouveau public : tout le monde la voit.
    await client.put("/v1/me/privacy", json={"is_private": False}, headers=lea)
    assert await sees(None) == {"œuvre": True, "récent": True}


async def test_a_work_disappears_for_who_is_blocked(client: AsyncClient, sign_up: SignUp) -> None:
    lea, sam = await sign_up("lea"), await sign_up("sam")
    work = (
        await client.post(
            "/v1/contents", json={"title": "Seule", "media_id": await upload_image(client, lea)}, headers=lea
        )
    ).json()
    await client.put("/v1/creators/sam/block", headers=lea)
    assert (await client.get(f"/v1/contents/{work['id']}", headers=sam)).status_code == 404
    assert (await client.get(f"/v1/contents/{work['id']}", headers=lea)).status_code == 200


async def test_no_aura_nor_donors_on_a_private_work_for_strangers(client: AsyncClient, sign_up: SignUp) -> None:
    lea, noa = await sign_up("lea"), await sign_up("noa")
    media = await upload_image(client, lea)
    work = (await client.post("/v1/contents", json={"title": "Privée", "media_id": media}, headers=lea)).json()
    await client.put("/v1/me/privacy", json={"is_private": True}, headers=lea)
    gift = await client.post(f"/v1/contents/{work['id']}/aura", json={"points": 1, "watched_ratio": 1.0}, headers=noa)
    assert gift.status_code == 404
    assert (await client.get(f"/v1/contents/{work['id']}/donors", headers=noa)).status_code == 404
    assert (await client.get(f"/v1/contents/{work['id']}/donors")).status_code == 404

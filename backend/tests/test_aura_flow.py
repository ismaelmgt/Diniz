from typing import Any

from httpx import AsyncClient

from tests.conftest import SignUp, upload_image


async def _publish(client: AsyncClient, creator: dict[str, str], title: str = "Titre", domain: str = "cinema") -> str:
    media_id = await upload_image(client, creator)
    response = await client.post(
        "/v1/contents", json={"domain": domain, "title": title, "media_id": media_id}, headers=creator
    )
    assert response.status_code == 201
    return str(response.json()["id"])


async def test_publishing_requires_a_connection(client: AsyncClient) -> None:
    response = await client.post(
        "/v1/contents", json={"domain": "cinema", "title": "X", "media_id": "00000000-0000-0000-0000-000000000000"}
    )
    assert response.status_code == 401


async def test_my_gift_starts_at_zero_on_five(client: AsyncClient, sign_up: SignUp) -> None:
    creator, member = await sign_up("createur"), await sign_up("membre")
    content_id = await _publish(client, creator)
    mine = (await client.get(f"/v1/contents/{content_id}/aura/mine", headers=member)).json()
    assert mine == {"points": 0, "cap": 5, "own": False}


async def test_gift_updates_content_aura_and_my_gift(client: AsyncClient, sign_up: SignUp) -> None:
    creator, member = await sign_up("createur"), await sign_up("membre")
    content_id = await _publish(client, creator)
    response = await client.post(
        f"/v1/contents/{content_id}/aura", json={"points": 3, "watched_ratio": 1}, headers=member
    )
    assert response.status_code == 200
    body = response.json()
    assert body["content"]["plus"] == 3
    assert body["mine"] == {"points": 3, "cap": 5, "own": False}


async def test_negative_gift_is_shown_apart(client: AsyncClient, sign_up: SignUp) -> None:
    creator, member = await sign_up("createur"), await sign_up("membre")
    content_id = await _publish(client, creator)
    other = await _publish(client, await sign_up("autre"), domain="cinema")
    # ancrage : 5 dons positifs dans le domaine avant que le négatif pèse pleinement
    for _ in range(3):
        await client.post(f"/v1/contents/{other}/aura", json={"points": 1, "watched_ratio": 1}, headers=member)
    response = await client.post(
        f"/v1/contents/{content_id}/aura", json={"points": -2, "watched_ratio": 1}, headers=member
    )
    body = response.json()
    assert body["mine"]["points"] == -2
    assert body["content"]["plus"] == 0
    assert body["content"]["minus"] == round(2 * 3 / 5)


async def test_negative_without_anchoring_weighs_nothing(client: AsyncClient, sign_up: SignUp) -> None:
    creator, member = await sign_up("createur"), await sign_up("membre")
    content_id = await _publish(client, creator)
    body = (
        await client.post(f"/v1/contents/{content_id}/aura", json={"points": -2, "watched_ratio": 1}, headers=member)
    ).json()
    assert body["content"]["minus"] == 0


async def test_cannot_give_aura_to_yourself(client: AsyncClient, sign_up: SignUp) -> None:
    creator = await sign_up("createur")
    content_id = await _publish(client, creator)
    response = await client.post(
        f"/v1/contents/{content_id}/aura", json={"points": 1, "watched_ratio": 1}, headers=creator
    )
    assert response.status_code == 403
    assert response.json()["code"] == "regle_aura"


async def test_five_points_per_work_in_one_direction(client: AsyncClient, sign_up: SignUp) -> None:
    creator, member = await sign_up("createur"), await sign_up("membre")
    content_id = await _publish(client, creator)

    async def give(points: int) -> tuple[int, str]:
        r = await client.post(
            f"/v1/contents/{content_id}/aura", json={"points": points, "watched_ratio": 1}, headers=member
        )
        return r.status_code, r.json().get("message", "") if r.status_code != 200 else ""

    assert (await give(3))[0] == 200
    assert await give(3) == (403, "Il te reste 2 points à donner à cette œuvre.")
    assert (await give(2))[0] == 200
    assert await give(1) == (403, "Tu as déjà donné 5 points à cette œuvre, le maximum.")
    assert (await give(-1))[0] == 403  # jamais les deux sens sur une même œuvre
    # Reprendre libère la place, à tout moment ; on peut alors redonner, même dans l'autre sens.
    assert (await client.delete(f"/v1/contents/{content_id}/aura", headers=member)).json() == {"withdrawn": 5}
    assert (await give(-2))[0] == 200


async def test_no_limit_on_the_number_of_works(client: AsyncClient, sign_up: SignUp) -> None:
    member = await sign_up("membre")
    for i in range(6):
        cid = await _publish(client, await sign_up(f"createur{i}"))
        r = await client.post(f"/v1/contents/{cid}/aura", json={"points": 5, "watched_ratio": 1}, headers=member)
        assert r.status_code == 200


async def test_giving_a_lot_never_refuses_it_only_weighs_less(client: AsyncClient, sign_up: SignUp) -> None:
    creator, member = await sign_up("createur"), await sign_up("membre")
    works = [await _publish(client, creator, f"Œuvre {i}") for i in range(6)]
    plus = []
    for cid in works:
        r = await client.post(f"/v1/contents/{cid}/aura", json={"points": 5, "watched_ratio": 1}, headers=member)
        assert r.status_code == 200
        plus.append(r.json()["content"]["plus"])
    # Au-delà de 15 points en 7 jours, la dilution ; au-delà de 25 chez le même artiste, la rafale.
    assert plus == [5, 5, 5, 4, 3, 2]


async def test_partial_viewing_weighs_less(client: AsyncClient, sign_up: SignUp) -> None:
    creator, member = await sign_up("createur"), await sign_up("membre")
    content_id = await _publish(client, creator)
    body = (
        await client.post(f"/v1/contents/{content_id}/aura", json={"points": 3, "watched_ratio": 0.2}, headers=member)
    ).json()
    assert body["content"]["plus"] == round(3 * 0.3)


async def test_recent_feed_lists_contents_with_creator_and_aura(client: AsyncClient, sign_up: SignUp) -> None:
    creator, member = await sign_up("createur"), await sign_up("membre")
    first = await _publish(client, creator, "Premier")
    await _publish(client, creator, "Second", domain="musique")
    await client.post(f"/v1/contents/{first}/aura", json={"points": 2, "watched_ratio": 1}, headers=member)
    feed = (await client.get("/v1/feed/recent")).json()
    # Récent : les plus récentes d'abord, mais l'aura publique avance une œuvre (le même ordre pour tous).
    assert [item["content"]["title"] for item in feed] == ["Premier", "Second"]
    assert feed[0]["aura"]["plus"] == 2
    assert feed[0]["creator"]["handle"] == "createur"
    only_cinema = (await client.get("/v1/feed/recent", params={"domain": "cinema"})).json()
    assert [item["content"]["title"] for item in only_cinema] == ["Premier"]


async def _account_id(client: AsyncClient, headers: dict[str, str]) -> str:
    return str((await client.get("/v1/accounts/me", headers=headers)).json()["id"])


async def test_creator_aura_card_per_domain(client: AsyncClient, sign_up: SignUp) -> None:
    creator = await sign_up("createur")
    content_id = await _publish(client, creator)
    for handle in ("membre1", "membre2"):
        member = await sign_up(handle)
        await client.post(f"/v1/contents/{content_id}/aura", json={"points": 3, "watched_ratio": 1}, headers=member)
    card = (await client.get(f"/v1/accounts/{await _account_id(client, creator)}/aura")).json()
    [cinema] = card["domains"]
    assert cinema["domain"] == "cinema"
    assert cinema["score"] == 6
    assert cinema["palier"] == 12  # seul créateur du domaine : il en est le sommet
    assert cinema["public"] == "Élevée" and cinema["peers"] == "Aucune"
    assert cinema["has_trend"] is False  # pas d'historique il y a une semaine


async def test_recognised_creator_gift_weighs_more(client: AsyncClient, sign_up: SignUp) -> None:
    star, member = await sign_up("star"), await sign_up("membre")
    star_work = await _publish(client, star)
    await client.post(f"/v1/contents/{star_work}/aura", json={"points": 3, "watched_ratio": 1}, headers=member)
    newcomer = await sign_up("nouvelle")
    work = await _publish(client, newcomer)
    from_star = (
        await client.post(f"/v1/contents/{work}/aura", json={"points": 1, "watched_ratio": 1}, headers=star)
    ).json()
    assert from_star["content"]["plus"] == 11  # 1 point × (0,1 + aura 1,0) / 0,1
    card = (await client.get(f"/v1/accounts/{await _account_id(client, newcomer)}/aura")).json()
    assert card["domains"][0]["peers"] != "Aucune"


async def test_today_trend_needs_aura_from_before_today(client: AsyncClient, sign_up: SignUp) -> None:
    creator, member = await sign_up("createur"), await sign_up("membre")
    content_id = await _publish(client, creator)
    body = (
        await client.post(f"/v1/contents/{content_id}/aura", json={"points": 3, "watched_ratio": 1}, headers=member)
    ).json()
    # tout est arrivé aujourd'hui : pas de point de comparaison, donc pas de tendance affichée
    assert body["content"]["has_today"] is False and body["content"]["today_percent"] == 0


async def test_set_my_aura_moves_through_zero(client: AsyncClient, sign_up: SignUp) -> None:
    creator, member = await sign_up("createur"), await sign_up("membre")
    content_id = await _publish(client, creator)
    url = f"/v1/contents/{content_id}/aura/mine"

    async def set_to(points: int) -> dict[str, Any]:
        r = await client.put(url, json={"points": points, "watched_ratio": 1}, headers=member)
        assert r.status_code == 200
        return dict(r.json())

    assert (await set_to(3))["mine"] == {"points": 3, "cap": 5, "own": False}
    assert (await set_to(5))["content"]["plus"] == 5  # on ajoute ce qui manque
    lowered = await set_to(2)
    assert lowered["mine"]["points"] == 2 and lowered["content"]["plus"] == 2
    switched = await set_to(-4)  # l'autre sens : repris, puis redonné
    assert switched["mine"]["points"] == -4 and switched["content"]["plus"] == 0
    back = await set_to(0)
    assert back["mine"]["points"] == 0 and back["content"]["minus"] == 0
    refused = await client.put(url, json={"points": 6, "watched_ratio": 1}, headers=member)
    assert refused.status_code == 422


async def test_lowering_my_aura_does_not_notify_again(client: AsyncClient, sign_up: SignUp) -> None:
    creator, member = await sign_up("createur"), await sign_up("membre")
    content_id = await _publish(client, creator)
    url = f"/v1/contents/{content_id}/aura/mine"
    await client.put(url, json={"points": 4, "watched_ratio": 1}, headers=member)
    await client.put(url, json={"points": 1, "watched_ratio": 1}, headers=member)
    lines = (await client.get("/v1/me/notifications", headers=creator)).json()
    assert [(n["kind"], n["points"]) for n in lines] == [("aura_received", 0.4)]  # le don de 4, une seule fois


async def test_my_own_work_says_so_and_refuses(client: AsyncClient, sign_up: SignUp) -> None:
    creator = await sign_up("createur")
    content_id = await _publish(client, creator)
    mine = (await client.get(f"/v1/contents/{content_id}/aura/mine", headers=creator)).json()
    assert mine == {"points": 0, "cap": 5, "own": True}
    refused = await client.put(
        f"/v1/contents/{content_id}/aura/mine", json={"points": 2, "watched_ratio": 1}, headers=creator
    )
    assert refused.status_code == 403

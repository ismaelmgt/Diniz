from httpx import AsyncClient

from app.modules.aura import rules
from tests.conftest import SignUp, upload_image


async def _publish(client: AsyncClient, creator: dict[str, str], title: str, domain: str = "photo") -> str:
    media_id = await upload_image(client, creator)
    response = await client.post(
        "/v1/contents", json={"domain": domain, "title": title, "media_id": media_id}, headers=creator
    )
    assert response.status_code == 201, response.text
    return str(response.json()["id"])


async def _give(client: AsyncClient, giver: dict[str, str], content_id: str, points: int) -> None:
    response = await client.post(
        f"/v1/contents/{content_id}/aura", json={"points": points, "watched_ratio": 1}, headers=giver
    )
    assert response.status_code == 200, response.text


async def test_library_ranks_by_net_aura_and_stays_in_its_salon(client: AsyncClient, sign_up: SignUp) -> None:
    lina, omar = await sign_up("lina"), await sign_up("omar")
    members = [await sign_up(f"membre{i}") for i in range(3)]
    calme = await _publish(client, lina, "Calme")
    eclat = await _publish(client, omar, "Éclat")
    await _publish(client, omar, "Ailleurs", domain="cinema")
    recent = await _publish(client, lina, "Dernière")
    for m in members:
        await _give(client, m, eclat, 3)
    await _give(client, members[0], calme, 1)

    by_aura = (await client.get("/v1/salons/photo/library")).json()
    assert [i["content"]["id"] for i in by_aura] == [eclat, calme, recent]

    by_date = (await client.get("/v1/salons/photo/library", params={"sort": "recent"})).json()
    assert [i["content"]["title"] for i in by_date] == ["Dernière", "Éclat", "Calme"]


async def test_library_waits_for_battle_entries_to_be_revealed(client: AsyncClient, sign_up: SignUp) -> None:
    nadia, karim = await sign_up("nadia"), await sign_up("karim")
    battle = (
        await client.post(
            "/v1/battles",
            json={"domain": "photo", "theme": "Nuit", "duration_hours": 24, "invitees": ["karim"]},
            headers=nadia,
        )
    ).json()
    await client.post(f"/v1/battles/{battle['id']}/respond", json={"accept": True}, headers=karim)
    media_id = await upload_image(client, karim)
    await client.post(f"/v1/battles/{battle['id']}/entry", json={"title": "Néon", "media_id": media_id}, headers=karim)
    await _publish(client, nadia, "Hors battle")

    titles = [i["content"]["title"] for i in (await client.get("/v1/salons/photo/library")).json()]
    assert titles == ["Hors battle"]

    in_salon = (await client.get("/v1/battles", params={"scope": "active", "domain": "photo"})).json()
    elsewhere = (await client.get("/v1/battles", params={"scope": "active", "domain": "cinema"})).json()
    assert [b["theme"] for b in in_salon] == ["Nuit"] and elsewhere == []


async def test_new_talents_are_recognised_by_peers_more_than_by_the_public(
    client: AsyncClient, sign_up: SignUp
) -> None:
    star, talent, popular = await sign_up("etoile"), await sign_up("talent"), await sign_up("populaire")
    public = [await sign_up(f"public{i}") for i in range(4)]
    star_work = await _publish(client, star, "Référence")
    talent_work = await _publish(client, talent, "Esquisse")
    popular_work = await _publish(client, popular, "Tube")
    for p in public:
        await _give(client, p, star_work, 3)
        await _give(client, p, popular_work, 1)
    await _give(client, star, talent_work, 3)

    talents = (await client.get("/v1/salons/photo/talents")).json()
    assert [t["creator"]["handle"] for t in talents] == ["talent"]
    assert talents[0]["public"] == "Aucune" and talents[0]["peers"] != "Aucune"


def test_new_talent_rule() -> None:
    assert rules.is_new_talent(0.4, 0.1)
    assert rules.is_new_talent(0.4, -0.2)  # contesté par le public, salué par ses pairs
    assert not rules.is_new_talent(0.4, 0.3)  # le public suit déjà
    assert not rules.is_new_talent(0.0, 0.0)


async def test_all_salons_library_mixes_salons_but_not_free_posts(client: AsyncClient, sign_up: SignUp) -> None:
    lina, omar = await sign_up("lina"), await sign_up("omar")
    members = [await sign_up(f"membre{i}") for i in range(3)]
    photo = await _publish(client, lina, "Marée")
    cinema = await _publish(client, omar, "Métro", domain="cinema")
    await _publish(client, omar, "Carnet", domain="")
    for m in members:
        await _give(client, m, cinema, 3)

    by_aura = (await client.get("/v1/salons/library")).json()
    assert [i["content"]["id"] for i in by_aura] == [cinema, photo]
    assert [i["content"]["domain"] for i in by_aura] == ["cinema", "photo"]


async def test_all_salons_talents_say_their_salon(client: AsyncClient, sign_up: SignUp) -> None:
    star, talent = await sign_up("etoile"), await sign_up("talent")
    public = [await sign_up(f"public{i}") for i in range(4)]
    star_work = await _publish(client, star, "Référence")
    talent_work = await _publish(client, talent, "Esquisse")
    for p in public:
        await _give(client, p, star_work, 3)
    await _give(client, star, talent_work, 3)

    talents = (await client.get("/v1/salons/talents")).json()
    assert [(t["creator"]["handle"], t["domain"]) for t in talents] == [("talent", "photo")]


async def test_library_tells_the_reader_whom_they_follow(client: AsyncClient, sign_up: SignUp) -> None:
    """Depuis un salon, on suit un artiste comme dans le fil : la bibliothèque dit au lecteur qui il suit déjà."""
    lina, omar, reader = await sign_up("lina"), await sign_up("omar"), await sign_up("lecteur")
    await _publish(client, lina, "Calme")
    await _publish(client, omar, "Éclat")
    assert (await client.put("/v1/creators/lina/following", headers=reader)).status_code in (200, 204)
    for url in ("/v1/salons/photo/library", "/v1/salons/library"):
        followed = {i["creator"]["handle"]: i["is_following"] for i in (await client.get(url, headers=reader)).json()}
        assert followed == {"lina": True, "omar": False}
        anonymous = (await client.get(url)).json()
        assert not any(i["is_following"] for i in anonymous)

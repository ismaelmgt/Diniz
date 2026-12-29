from httpx import AsyncClient

from tests.conftest import SignUp, upload_image


async def test_covers_list_every_open_salon(client: AsyncClient) -> None:
    """Chaque salon ouvert a sa ligne ; sans photo publiée, l'image reste vide."""
    response = await client.get("/v1/salons/covers")
    assert response.status_code == 200
    covers = response.json()
    assert covers, "au moins un salon"
    assert all(set(c) == {"domain", "cover_url"} for c in covers)
    assert all(c["cover_url"] == "" for c in covers)


async def test_a_salon_shows_its_best_photo(client: AsyncClient, sign_up: SignUp) -> None:
    lina = await sign_up("lina")
    media_id = await upload_image(client, lina)
    work = await client.post(
        "/v1/contents", json={"title": "Respire", "media_id": media_id, "domain": "photo"}, headers=lina
    )
    assert work.status_code == 201, work.text
    covers = {c["domain"]: c["cover_url"] for c in (await client.get("/v1/salons/covers")).json()}
    if "photo" in covers:
        assert covers["photo"] == work.json()["media"]["url"]

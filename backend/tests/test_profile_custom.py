"""Personnaliser son profil : photo, nom, présentation, pronoms, liens et œuvres épinglées."""

from httpx import AsyncClient

from tests.conftest import SignUp, upload_image


async def _publish(client: AsyncClient, creator: dict[str, str], title: str) -> str:
    response = await client.post(
        "/v1/contents", json={"title": title, "media_id": await upload_image(client, creator)}, headers=creator
    )
    assert response.status_code == 201
    return str(response.json()["id"])


async def test_profile_can_be_personalized(client: AsyncClient, sign_up: SignUp) -> None:
    nora, lina = await sign_up("nora"), await sign_up("lina")
    photo = await upload_image(client, nora)
    response = await client.put(
        "/v1/me/profile",
        json={
            "display_name": "Nora Priv",
            "bio": "Photographe de bord de mer.",
            "pronouns": "elle",
            "links": ["nora.photo", "https://vimeo.com/norapriv", "  "],
            "avatar_media_id": photo,
        },
        headers=nora,
    )
    assert response.status_code == 200
    me = response.json()
    assert me["display_name"] == "Nora Priv" and me["pronouns"] == "elle"
    # https:// est ajouté s'il manque ; les lignes vides sont ignorées.
    assert me["links"] == ["https://nora.photo", "https://vimeo.com/norapriv"]
    assert me["avatar_url"].endswith(".avatar.webp")
    assert (await client.get(me["avatar_url"])).status_code == 200

    # Le profil public et l'auteur des œuvres portent la photo et le texte.
    await _publish(client, nora, "Rivage")
    profile = (await client.get("/v1/creators/nora", headers=lina)).json()
    assert profile["bio"] == "Photographe de bord de mer." and profile["links"] == me["links"]
    assert profile["creator"]["avatar_url"] == me["avatar_url"]
    assert profile["works"][0]["creator"]["avatar_url"] == me["avatar_url"]

    # Retirer la photo ramène les initiales ; ne pas l'envoyer la garde.
    kept = await client.put("/v1/me/profile", json={"display_name": "Nora"}, headers=nora)
    assert kept.json()["avatar_url"] == me["avatar_url"] and kept.json()["bio"] == ""
    removed = await client.put("/v1/me/profile", json={"display_name": "Nora", "remove_avatar": True}, headers=nora)
    assert removed.json()["avatar_url"] == ""


async def test_profile_rules(client: AsyncClient, sign_up: SignUp) -> None:
    nora, lina = await sign_up("nora"), await sign_up("lina")
    too_many = {"display_name": "Nora", "links": ["a.fr", "b.fr", "c.fr", "d.fr"]}
    assert (await client.put("/v1/me/profile", json=too_many, headers=nora)).status_code == 422
    assert (
        await client.put("/v1/me/profile", json={"display_name": "Nora", "bio": "x" * 151}, headers=nora)
    ).status_code == 422
    bad_link = await client.put("/v1/me/profile", json={"display_name": "Nora", "links": ["pas un lien"]}, headers=nora)
    assert bad_link.status_code == 403  # règle du métier, pas une erreur de format
    blank = await client.put("/v1/me/profile", json={"display_name": "   "}, headers=nora)
    assert blank.status_code == 403
    # La photo d'un autre ne peut pas devenir la mienne.
    hers = await upload_image(client, lina)
    stolen = await client.put("/v1/me/profile", json={"display_name": "Nora", "avatar_media_id": hers}, headers=nora)
    assert stolen.status_code == 404


async def test_pinned_works_open_the_atelier(client: AsyncClient, sign_up: SignUp) -> None:
    nora, lina = await sign_up("nora"), await sign_up("lina")
    first, second, third = [await _publish(client, nora, t) for t in ("Un", "Deux", "Trois")]
    theirs = await _publish(client, lina, "Ailleurs")

    pinned = await client.put("/v1/me/pins", json={"work_ids": [first, second]}, headers=nora)
    assert pinned.status_code == 200 and pinned.json()["pinned"] == [first, second]
    profile = (await client.get("/v1/creators/nora")).json()
    assert profile["pinned"] == [first, second]
    # Les épinglées d'abord, dans l'ordre choisi ; puis les plus récentes, sans doublon.
    assert [w["content"]["title"] for w in profile["works"]] == ["Un", "Deux", "Trois"]
    assert third

    assert (await client.put("/v1/me/pins", json={"work_ids": [theirs]}, headers=nora)).status_code == 403
    four = [first, second, third, first]
    assert (await client.put("/v1/me/pins", json={"work_ids": four}, headers=nora)).status_code == 422
    # Une œuvre supprimée quitte les épingles.
    assert (await client.delete(f"/v1/contents/{first}", headers=nora)).status_code == 204
    assert (await client.get("/v1/creators/nora")).json()["pinned"] == [second]

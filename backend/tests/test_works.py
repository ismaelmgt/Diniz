"""Œuvre : texte long, carrousel, crédits, modification, suppression, retrait de don, donateurs publics."""

from typing import Any

from httpx import AsyncClient

from tests.conftest import SignUp, upload_image


async def _publish(client: AsyncClient, who: dict[str, str], text: str, extra: int = 0) -> dict[str, Any]:
    first = await upload_image(client, who)
    others = [await upload_image(client, who, (10 * i, 20, 30)) for i in range(extra)]
    response = await client.post(
        "/v1/contents",
        json={"domain": "cinema", "title": text, "media_id": first, "extra_media_ids": others},
        headers=who,
    )
    assert response.status_code == 201, response.text
    return dict(response.json())


async def test_long_text_carousel_and_credits(client: AsyncClient, sign_up: SignUp) -> None:
    lina, sami = await sign_up("lina"), await sign_up("sami")
    work = await _publish(client, lina, "x" * 2200, extra=2)
    assert len(work["gallery"]) == 3 and work["credits"] == [] and work["imported_from"] == ""
    too_long = await client.post(
        "/v1/contents",
        json={"domain": "cinema", "title": "x" * 2201, "media_id": await upload_image(client, lina)},
        headers=lina,
    )
    assert too_long.status_code == 422

    edited = await client.patch(
        f"/v1/contents/{work['id']}",
        json={"title": "Rivage, version longue", "credits": [{"handle": "@sami", "role": "au son"}]},
        headers=lina,
    )
    assert edited.status_code == 200
    assert edited.json()["title"] == "Rivage, version longue"
    assert edited.json()["credits"] == [
        {"handle": "sami", "display_name": "Sami", "avatar_url": "", "role": "au son", "confirmed": False}
    ]
    stolen = await client.patch(f"/v1/contents/{work['id']}", json={"title": "Volé", "credits": []}, headers=sami)
    assert stolen.status_code == 404


async def test_withdraw_frees_the_work(client: AsyncClient, sign_up: SignUp) -> None:
    lina, fan, critic = await sign_up("lina"), await sign_up("fan"), await sign_up("critic")
    work = await _publish(client, lina, "Rivage")
    await client.post(f"/v1/contents/{work['id']}/aura", json={"points": 3, "watched_ratio": 1}, headers=fan)
    await client.post(f"/v1/contents/{work['id']}/aura", json={"points": -1, "watched_ratio": 1}, headers=critic)

    donors = (await client.get(f"/v1/contents/{work['id']}/donors", headers=fan)).json()
    assert [d["handle"] for d in donors["gave"]] == ["fan"] and [d["handle"] for d in donors["took"]] == ["critic"]
    assert donors["my_points"] == 3

    out = (await client.delete(f"/v1/contents/{work['id']}/aura", headers=fan)).json()
    assert out == {"withdrawn": 3}
    assert (await client.get(f"/v1/contents/{work['id']}/aura/mine", headers=fan)).json()["points"] == 0
    assert (await client.get(f"/v1/contents/{work['id']}/donors")).json()["gave"] == []
    assert (await client.delete(f"/v1/contents/{work['id']}/aura", headers=fan)).status_code == 403


async def test_delete_work_and_battle_lock(client: AsyncClient, sign_up: SignUp) -> None:
    lina, lou, fan = await sign_up("lina"), await sign_up("lou"), await sign_up("fan")
    work = await _publish(client, lina, "Rivage")
    await client.post(f"/v1/contents/{work['id']}/aura", json={"points": 2, "watched_ratio": 1}, headers=fan)
    assert (await client.delete(f"/v1/contents/{work['id']}", headers=fan)).status_code == 404
    assert (await client.delete(f"/v1/contents/{work['id']}", headers=lina)).status_code == 204
    assert (await client.get(f"/v1/contents/{work['id']}")).status_code == 404

    battle = (
        await client.post(
            "/v1/battles",
            json={"domain": "cinema", "theme": "Nuit", "duration_hours": 24, "invitees": ["lina"]},
            headers=lou,
        )
    ).json()
    await client.post(f"/v1/battles/{battle['id']}/respond", json={"accept": True}, headers=lina)
    media = await upload_image(client, lina)
    entry = await client.post(
        f"/v1/battles/{battle['id']}/entry", json={"title": "Ma nuit", "media_id": media}, headers=lina
    )
    assert entry.status_code == 200, entry.text
    mine = next(e for e in entry.json()["entries"] if e["content"]["creator_id"])
    locked = await client.delete(f"/v1/contents/{mine['content']['id']}", headers=lina)
    assert locked.status_code == 409


async def test_free_publication_and_creatif(client: AsyncClient, sign_up: SignUp) -> None:
    """Une publication est libre par défaut ; la proposer au Créatif est un choix, réversible."""
    lina, fan = await sign_up("lina"), await sign_up("fan")
    media = await upload_image(client, lina)
    free = await client.post("/v1/contents", json={"title": "Un poème", "media_id": media}, headers=lina)
    assert free.status_code == 201 and free.json()["domain"] == ""
    work = free.json()["id"]
    unknown = await client.post(
        "/v1/contents",
        json={"domain": "jardin", "title": "x", "media_id": await upload_image(client, lina)},
        headers=lina,
    )
    assert unknown.status_code == 422

    # L'aura d'une publication libre ne compte pour aucun salon.
    await client.post(f"/v1/contents/{work}/aura", json={"points": 3, "watched_ratio": 1}, headers=fan)
    creator = free.json()["creator_id"]
    assert (await client.get(f"/v1/accounts/{creator}/aura")).json()["domains"] == []
    assert len((await client.get("/v1/feed/recent")).json()) == 1
    assert (await client.get("/v1/feed/recent", params={"domain": "photo"})).json() == []

    proposed = await client.put(f"/v1/contents/{work}/salon", json={"domain": "photo"}, headers=lina)
    assert proposed.status_code == 200 and proposed.json()["domain"] == "photo"
    assert len((await client.get("/v1/feed/recent", params={"domain": "photo"})).json()) == 1
    stolen = await client.put(f"/v1/contents/{work}/salon", json={"domain": ""}, headers=fan)
    assert stolen.status_code == 404
    back = await client.put(f"/v1/contents/{work}/salon", json={"domain": ""}, headers=lina)
    assert back.json()["domain"] == ""


async def test_sound_on_a_carousel(client: AsyncClient, sign_up: SignUp) -> None:
    """Un son se pose sur la publication entière ; il n'entre pas dans le carrousel."""
    lina = await sign_up("lina")
    sound = await client.post(
        "/v1/media", files={"file": ("son.m4a", b"\x00\x00\x00\x18ftypM4A " + b"\x00" * 52, "audio/mp4")}, headers=lina
    )
    assert sound.status_code == 201 and sound.json()["kind"] == "audio"
    photos = [await upload_image(client, lina), await upload_image(client, lina, (90, 20, 30))]
    work = await client.post(
        "/v1/contents",
        json={
            "title": "Été",
            "media_id": photos[0],
            "extra_media_ids": photos[1:],
            "sound_media_id": sound.json()["id"],
        },
        headers=lina,
    )
    assert work.status_code == 201 and work.json()["sound_url"].endswith(".m4a")
    plain = await client.post(
        "/v1/contents", json={"title": "Sans son", "media_id": await upload_image(client, lina)}, headers=lina
    )
    assert plain.json()["sound_url"] == ""
    in_gallery = await client.post("/v1/contents", json={"title": "x", "media_id": sound.json()["id"]}, headers=lina)
    assert in_gallery.status_code == 403


async def test_credits_at_publication(client: AsyncClient, sign_up: SignUp) -> None:
    lina, _ = await sign_up("lina"), await sign_up("sami")
    work = await client.post(
        "/v1/contents",
        json={
            "title": "Duo",
            "media_id": await upload_image(client, lina),
            "credits": [{"handle": "@sami", "role": "au son"}],
        },
        headers=lina,
    )
    assert work.status_code == 201
    assert work.json()["credits"] == [
        {"handle": "sami", "display_name": "Sami", "avatar_url": "", "role": "au son", "confirmed": False}
    ]
    unknown = await client.post(
        "/v1/contents",
        json={
            "title": "x",
            "media_id": await upload_image(client, lina),
            "credits": [{"handle": "personne", "role": "r"}],
        },
        headers=lina,
    )
    assert unknown.status_code == 404


async def test_alt_text_is_kept_for_screen_readers(client: AsyncClient, sign_up: SignUp) -> None:
    lina = await sign_up("lina")
    work = await client.post(
        "/v1/contents",
        json={
            "title": "Rivage",
            "media_id": await upload_image(client, lina),
            "alt_text": "  Vagues sur des rochers  ",
        },
        headers=lina,
    )
    assert work.json()["alt_text"] == "Vagues sur des rochers"


async def test_a_file_must_be_in_its_announced_format(client: AsyncClient, sign_up: SignUp) -> None:
    # Une liste de lecture HLS envoyée comme vidéo : FFmpeg la suivrait vers d'autres fichiers ; elle est refusée.
    lina = await sign_up("lina")
    playlist = b"#EXTM3U\n#EXT-X-TARGETDURATION:1\n#EXTINF:1,\nfile:///etc/passwd\n"
    refused = await client.post("/v1/media", files={"file": ("clip.mp4", playlist, "video/mp4")}, headers=lina)
    assert refused.status_code == 415

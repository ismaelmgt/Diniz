"""Enregistrements privés : la collection générale, des collections comme des playlists."""

from httpx import AsyncClient

from tests.conftest import SignUp, upload_image


async def _publish(client: AsyncClient, creator: dict[str, str], title: str) -> str:
    response = await client.post(
        "/v1/contents", json={"title": title, "media_id": await upload_image(client, creator)}, headers=creator
    )
    assert response.status_code == 201
    return str(response.json()["id"])


async def test_save_collect_and_unsave(client: AsyncClient, sign_up: SignUp) -> None:
    lina, nora = await sign_up("lina"), await sign_up("nora")
    rivage, ombres = await _publish(client, lina, "Rivage"), await _publish(client, lina, "Ombres")

    assert (await client.put(f"/v1/me/saves/{rivage}", headers=nora)).status_code == 204
    assert (await client.get("/v1/me/saves/ids", headers=nora)).json() == [rivage]
    assert (await client.get("/v1/me/saves/ids", headers=lina)).json() == []  # privé : chacun les siens

    night = (await client.post("/v1/me/collections", json={"name": "Lumière de nuit"}, headers=nora)).json()
    # Ranger une œuvre l'enregistre aussi dans « Tous mes enregistrements ».
    assert (await client.put(f"/v1/me/collections/{night['id']}/works/{ombres}", headers=nora)).status_code == 204
    overview = (await client.get("/v1/me/saves/overview", headers=nora)).json()
    assert overview["total"] == 2 and len(overview["cover_urls"]) == 2
    assert [(c["name"], c["works_count"]) for c in overview["collections"]] == [("Lumière de nuit", 1)]
    works = (await client.get(f"/v1/me/collections/{night['id']}/works", headers=nora)).json()
    assert [w["content"]["title"] for w in works] == ["Ombres"]
    state = (await client.get(f"/v1/me/saves/{ombres}", headers=nora)).json()
    assert state == {"saved": True, "collection_ids": [night["id"]]}

    # Les collections des autres sont introuvables.
    assert (await client.get(f"/v1/me/collections/{night['id']}/works", headers=lina)).status_code == 404

    # Retirer l'œuvre des enregistrements la retire aussi de ses collections.
    assert (await client.delete(f"/v1/me/saves/{ombres}", headers=nora)).status_code == 204
    assert (await client.get(f"/v1/me/collections/{night['id']}/works", headers=nora)).json() == []
    renamed = await client.patch(f"/v1/me/collections/{night['id']}", json={"name": "Nuits"}, headers=nora)
    assert renamed.json()["name"] == "Nuits"
    assert (await client.delete(f"/v1/me/collections/{night['id']}", headers=nora)).status_code == 204
    assert (await client.get("/v1/me/saves/overview", headers=nora)).json()["collections"] == []
    assert [w["content"]["title"] for w in (await client.get("/v1/me/saves", headers=nora)).json()] == ["Rivage"]

"""Le remix : on reprend l'œuvre d'un autre (ouverte au remix) comme une prise à soi, dans un brouillon à soi ; publié,
le remix porte « Remix de @artiste » pour toujours, l'artiste le voit dans ses Mentions et sous son œuvre."""

from datetime import UTC, datetime

from httpx import AsyncClient

from app.core.config import Settings
from app.core.db import Database
from app.modules.drafts.service import DraftService
from tests.conftest import SignUp, upload_image


async def _work(client: AsyncClient, who: dict[str, str], title: str, **extra: object) -> str:
    media_id = await upload_image(client, who)
    response = await client.post(
        "/v1/contents", json={"domain": "streetart", "title": title, "media_id": media_id, **extra}, headers=who
    )
    assert response.status_code == 201, response.text
    return str(response.json()["id"])


async def _tick(database: Database, settings: Settings) -> None:
    async for session in database.session():
        await DraftService.for_session(session, settings).tick(datetime.now(UTC))


async def test_remix_a_work_publish_it_and_the_artist_sees_it(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings
) -> None:
    maya, yanis = await sign_up("maya"), await sign_up("yanis")
    mur = await _work(client, maya, "Mur de la Butte", remix_open=True)

    # On ne remixe pas sa propre œuvre ; une œuvre fermée au remix non plus.
    assert (await client.post("/v1/me/remixes", json={"content_id": mur}, headers=maya)).status_code == 403
    closed = await _work(client, maya, "Fermée")
    assert (await client.post("/v1/me/remixes", json={"content_id": closed}, headers=yanis)).status_code == 403

    # Un brouillon à moi, garni de l'œuvre (copiée chez moi), qui annonce son crédit.
    started = await client.post("/v1/me/remixes", json={"content_id": mur}, headers=yanis)
    assert started.status_code == 201, started.text
    draft = started.json()
    assert draft["remix_open"] is True  # un remix est ouvert au remix, comme toute nouvelle publication
    assert draft["remix_of"]["handle"] == "maya" and draft["remix_of"]["title"] == "Mur de la Butte"
    assert draft["salon"] == "streetart" and [m["ready"] for m in draft["media"]] == [True]
    body = {"version": draft["version"], "text": "Réponse au mur", "salon": "streetart", "media": draft["media"]}
    saved = await client.put(f"/v1/drafts/{draft['id']}", json=body, headers=yanis)
    assert saved.status_code == 200 and saved.json()["remix_of"]["handle"] == "maya"

    # Publié : c'est l'œuvre de Yanis, avec « Remix de @maya » qui ne se retire pas.
    await client.post(f"/v1/drafts/{draft['id']}/publish", json={"key": "remix-du-mur"}, headers=yanis)
    await _tick(database, settings)
    final = (await client.get(f"/v1/drafts/{draft['id']}", headers=yanis)).json()
    assert final["state"] == "publie", final["failure"]
    remix = (await client.get(f"/v1/contents/{final['content_id']}")).json()
    assert remix["remix_of"]["handle"] == "maya" and remix["remix_of"]["content_id"].replace("-", "") == mur.replace(
        "-", ""
    )

    # L'artiste : « Remixée par » sous son œuvre, et le remix dans ses Mentions (son crédit ne se retire pas).
    by = (await client.get(f"/v1/contents/{mur}/remixes")).json()
    assert [(r["content_id"], r["handle"]) for r in by] == [(final["content_id"], "yanis")]
    mentions = (await client.get("/v1/mentions", headers=maya)).json()
    remixes = [m for m in mentions["items"] if m["kind"] == "remix"]
    assert len(remixes) == 1 and remixes[0]["by_handle"] == "yanis" and remixes[0]["detail"] == "Mur de la Butte"
    detach = await client.post(
        "/v1/mentions/detach", json={"kind": "remix", "content_id": final["content_id"]}, headers=maya
    )
    assert detach.status_code == 403

    # Elle ferme son œuvre au remix : plus de nouveau remix, celui de Yanis reste.
    shut = await client.put(f"/v1/contents/{mur}/remix-open", json={"open": False}, headers=maya)
    assert shut.status_code == 200 and shut.json()["remix_open"] is False
    assert (await client.post("/v1/me/remixes", json={"content_id": mur}, headers=yanis)).status_code == 403
    assert (await client.get(f"/v1/contents/{final['content_id']}")).json()["remix_of"]["handle"] == "maya"

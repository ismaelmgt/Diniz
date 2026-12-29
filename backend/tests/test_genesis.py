"""La Genèse : des fragments vus 24 h par ceux qui suivent l'artiste, puis attachés pour toujours à l'œuvre publiée."""

import uuid
from datetime import UTC, datetime, timedelta
from typing import Any

import pytest
from httpx import AsyncClient

from app.core.config import Settings
from app.core.db import Database
from app.modules.genesis import service as genesis_service
from app.modules.genesis.service import GenesisService
from app.modules.music.models import MusicTrack
from tests.conftest import SignUp, upload_image


async def _genesis(client: AsyncClient, who: dict[str, str], title: str = "Respire") -> str:
    r = await client.post("/v1/me/geneses", json={"title": title}, headers=who)
    assert r.status_code == 201, r.text
    return str(r.json()["id"])


async def _fragment(client: AsyncClient, who: dict[str, str], genesis_id: str, note: str = "") -> dict[str, Any]:
    media = await upload_image(client, who)
    r = await client.post(f"/v1/me/geneses/{genesis_id}/fragments", json={"media_id": media, "note": note}, headers=who)
    assert r.status_code == 201, r.text
    return dict(r.json())


async def test_followers_see_the_fragments_for_a_day(client: AsyncClient, sign_up: SignUp) -> None:
    yanis, maya, sami = await sign_up("yanis"), await sign_up("maya"), await sign_up("sami")
    await client.put("/v1/creators/yanis/following", headers=maya)
    gid = await _genesis(client, yanis)
    first = await _fragment(client, yanis, gid, "Premier essai du final.")
    second = await _fragment(client, yanis, gid)
    assert (first["index"], first["day"], second["index"], second["total"]) == (1, 1, 2, 2)
    assert first["note"] == "Premier essai du final."

    rail = (await client.get("/v1/geneses/rail", headers=maya)).json()
    assert [(e["creator"]["handle"], e["fragments"], e["unseen"]) for e in rail] == [("yanis", 2, 2)]
    # Pas abonné : rien dans la rangée, et le lecteur refuse.
    assert (await client.get("/v1/geneses/rail", headers=sami)).json() == []
    assert (await client.get("/v1/geneses/creators/yanis", headers=sami)).status_code == 404

    seen = await client.post(f"/v1/geneses/fragments/{first['id']}/seen", headers=maya)
    assert seen.status_code == 204
    shown = (await client.get("/v1/geneses/creators/yanis", headers=maya)).json()
    assert [f["seen"] for f in shown] == [True, False]
    assert (await client.get("/v1/geneses/rail", headers=maya)).json()[0]["unseen"] == 1
    # L'artiste voit sa propre Genèse en tête de la rangée.
    assert (await client.get("/v1/geneses/rail", headers=yanis)).json()[0]["is_me"] is True


async def test_after_a_day_the_fragments_leave_the_rail(
    client: AsyncClient, sign_up: SignUp, monkeypatch: pytest.MonkeyPatch
) -> None:
    yanis, maya = await sign_up("yanis"), await sign_up("maya")
    await client.put("/v1/creators/yanis/following", headers=maya)
    gid = await _genesis(client, yanis)
    fragment = await _fragment(client, yanis, gid)
    monkeypatch.setattr(genesis_service, "VISIBLE_FOR", timedelta(seconds=-1))
    assert (await client.get("/v1/geneses/rail", headers=maya)).json() == []
    assert (await client.post(f"/v1/geneses/fragments/{fragment['id']}/seen", headers=maya)).status_code == 404
    # L'artiste, lui, les garde dans sa Genèse.
    mine = (await client.get("/v1/me/geneses", headers=yanis)).json()
    assert [(g["title"], g["fragments"]) for g in mine] == [("Respire", 1)]


async def test_the_genesis_joins_the_published_work_for_good(client: AsyncClient, sign_up: SignUp) -> None:
    yanis, maya, sami = await sign_up("yanis"), await sign_up("maya"), await sign_up("sami")
    await client.put("/v1/creators/yanis/following", headers=maya)
    gid = await _genesis(client, yanis)
    fragment = await _fragment(client, yanis, gid)
    await _fragment(client, yanis, gid)

    work = (
        await client.post(
            "/v1/contents", json={"title": "Respire", "media_id": await upload_image(client, yanis)}, headers=yanis
        )
    ).json()
    # On n'attache pas la Genèse d'un autre à son œuvre.
    assert (
        await client.put(f"/v1/me/geneses/{gid}/work", json={"content_id": work["id"]}, headers=sami)
    ).status_code == 404
    attached = await client.put(f"/v1/me/geneses/{gid}/work", json={"content_id": work["id"]}, headers=yanis)
    assert attached.status_code == 200 and attached.json()["content_id"] == work["id"].replace("-", "")

    # Sous l'œuvre, pour tous ceux qui la voient : toute la naissance, dans l'ordre.
    birth = (await client.get(f"/v1/contents/{work['id']}/genesis", headers=sami)).json()
    assert (birth["title"], len(birth["fragments"])) == ("Respire", 2)
    assert (await client.get(f"/v1/contents/{work['id']}/genesis")).status_code == 200
    # Dans le fil, l'œuvre annonce sa Genèse.
    feed = (await client.get("/v1/feed/recent", headers=sami)).json()
    item = next(i for i in feed if i["content"]["title"] == "Respire")
    assert item["genesis_fragments"] == 2 and "genesis_witnesses" not in item
    # Elle quitte la rangée et ne bouge plus.
    assert (await client.get("/v1/geneses/rail", headers=maya)).json() == []
    assert (await client.delete(f"/v1/me/geneses/fragments/{fragment['id']}", headers=yanis)).status_code == 409
    assert (await client.delete(f"/v1/me/geneses/{gid}", headers=yanis)).status_code == 409


async def test_a_blocked_person_sees_nothing(client: AsyncClient, sign_up: SignUp) -> None:
    yanis, maya = await sign_up("yanis"), await sign_up("maya")
    await client.put("/v1/creators/yanis/following", headers=maya)
    gid = await _genesis(client, yanis)
    await _fragment(client, yanis, gid)
    await client.put("/v1/creators/maya/block", headers=yanis)
    assert (await client.get("/v1/geneses/rail", headers=maya)).json() == []
    assert (await client.get("/v1/geneses/creators/yanis", headers=maya)).status_code == 404


async def test_a_genesis_in_progress_can_be_removed(client: AsyncClient, sign_up: SignUp) -> None:
    yanis = await sign_up("yanis")
    gid = await _genesis(client, yanis)
    await _fragment(client, yanis, gid)
    assert (await client.delete(f"/v1/me/geneses/{gid}", headers=yanis)).status_code == 204
    assert (await client.get("/v1/me/geneses", headers=yanis)).json() == []


async def test_a_simple_story_tells_no_work_and_is_gone_after_a_day(
    client: AsyncClient, sign_up: SignUp, monkeypatch: pytest.MonkeyPatch
) -> None:
    yanis, maya = await sign_up("yanis"), await sign_up("maya")
    await client.put("/v1/creators/yanis/following", headers=maya)

    async def simple() -> dict[str, Any]:
        media_id = await upload_image(client, yanis)
        response = await client.post("/v1/me/stories", json={"media_id": media_id}, headers=yanis)
        assert response.status_code == 201, response.text
        return dict(response.json())

    first = await simple()
    assert first["genesis_title"] == "" and not first["sealed"]
    # Ses abonnés la voient, comme toute story ; elle n'est jamais une œuvre en cours.
    assert [f["id"] for f in (await client.get("/v1/geneses/creators/yanis", headers=maya)).json()] == [first["id"]]
    assert (await client.get("/v1/me/geneses", headers=yanis)).json() == []
    work = (
        await client.post(
            "/v1/contents", json={"title": "Respire", "media_id": await upload_image(client, yanis)}, headers=yanis
        )
    ).json()
    attach = await client.put(
        f"/v1/me/geneses/{first['genesis_id']}/work", json={"content_id": work["id"]}, headers=yanis
    )
    assert attach.status_code == 403

    # Une journée plus tard, la suivante efface les anciennes.
    monkeypatch.setattr(genesis_service, "VISIBLE_FOR", timedelta(seconds=-1))
    second = await simple()
    assert second["genesis_id"] == first["genesis_id"] and second["total"] == 1


async def test_a_story_plays_a_free_library_track_with_its_credit(
    client: AsyncClient, sign_up: SignUp, database: Database
) -> None:
    yanis, maya = await sign_up("yanis"), await sign_up("maya")
    await client.put("/v1/creators/yanis/following", headers=maya)
    async for session in database.session():
        track = MusicTrack(
            id=uuid.uuid4(),
            provider="openverse",
            provider_id="essai-aube",
            title="Aube",
            artist="Lea Martin",
            license="cc-by-4.0",
            source_url="https://exemple.org/aube",
            audio_url="https://exemple.org/aube.mp3",
        )
        session.add(track)
        await session.commit()
        track_id = str(track.id)

    unknown = await client.post(
        "/v1/me/stories",
        json={"media_id": await upload_image(client, yanis), "sound_track_id": str(uuid.uuid4())},
        headers=yanis,
    )
    assert unknown.status_code == 403
    sent = await client.post(
        "/v1/me/stories",
        json={"media_id": await upload_image(client, yanis), "sound_track_id": track_id, "sound_start": 12.5},
        headers=yanis,
    )
    assert sent.status_code == 201, sent.text
    seen = (await client.get("/v1/geneses/creators/yanis", headers=maya)).json()[0]
    assert seen["sound"]["url"] == "https://exemple.org/aube.mp3" and seen["sound"]["start"] == 12.5
    assert "Lea Martin" in seen["sound"]["credit"]


async def test_expired_simple_stories_leave_without_waiting_for_the_next(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings
) -> None:

    lina, sami = await sign_up("lina"), await sign_up("sami")
    await client.put("/v1/creators/lina/following", headers=sami)
    story = await client.post("/v1/me/stories", json={"media_id": await upload_image(client, lina)}, headers=lina)
    assert story.status_code == 201, story.text
    # Le ménage de chaque heure : rien avant 24 h, tout après, sans nouvelle story de Lina.
    async for session in database.session():
        assert await GenesisService.for_session(session, settings).expire_simple(datetime.now(UTC)) == 0
    async for session in database.session():
        later = datetime.now(UTC) + timedelta(hours=25)
        assert await GenesisService.for_session(session, settings).expire_simple(later) == 1
    assert (await client.get("/v1/geneses/creators/lina", headers=sami)).json() == []

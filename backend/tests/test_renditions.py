"""Versions légères des médias : photo et vidéo plus petites, flux adaptatif HLS, rattrapage des anciens médias."""

import subprocess
import uuid
from io import BytesIO
from pathlib import Path

import imageio_ffmpeg  # type: ignore[import-untyped]
from httpx import AsyncClient
from PIL import Image

from app.core.config import Settings
from app.core.db import Database
from app.modules.media.render import VideoFacts
from app.modules.media.renditions import rung_size, video_rungs
from app.modules.media.schemas import MediaOut
from app.modules.media.service import MediaService
from tests.conftest import SignUp, png_bytes
from tests.test_drafts import _send


async def _make(database: Database, settings: Settings, limit: int = 10) -> int:
    async for session in database.session():
        return await MediaService.for_session(session, settings).make_renditions(limit)
    return 0


async def _get(database: Database, settings: Settings, media_id: str) -> MediaOut:
    async for session in database.session():
        return await MediaService.for_session(session, settings).get(uuid.UUID(media_id))
    raise AssertionError


def _clip(path: Path, size: str, seconds: int = 3) -> bytes:
    subprocess.run(
        [
            imageio_ffmpeg.get_ffmpeg_exe(),
            "-hide_banner",
            "-loglevel",
            "error",
            "-y",
            "-f",
            "lavfi",
            "-i",
            f"testsrc=duration={seconds}:size={size}:rate=15",
            "-f",
            "lavfi",
            "-i",
            f"sine=frequency=440:duration={seconds}",
            "-shortest",
            "-pix_fmt",
            "yuv420p",
            str(path),
        ],
        check=True,
    )
    return path.read_bytes()


async def test_a_photo_gets_an_economy_and_a_standard_version(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings
) -> None:
    ana = await sign_up("ana")
    sent = (
        await client.post(
            "/v1/media", files={"file": ("x.png", png_bytes(size=(2400, 1800)), "image/png")}, headers=ana
        )
    ).json()
    assert sent["eco_url"] == sent["standard_url"] == sent["stream_url"] == ""
    assert await _make(database, settings) == 1
    media = await _get(database, settings, sent["id"])
    sizes = {}
    for url in (media.eco_url, media.standard_url):
        served = await client.get(url)
        assert served.status_code == 200
        sizes[url] = Image.open(BytesIO(served.content)).size
    assert sizes[media.eco_url] == (720, 540)
    assert sizes[media.standard_url] == (1080, 810)
    assert media.stream_url == ""
    # Déjà faites : on ne les refait pas.
    assert await _make(database, settings) == 0


async def test_a_small_photo_gets_only_the_economy_version(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings
) -> None:
    ana = await sign_up("ana")
    sent = (await client.post("/v1/media", files={"file": ("x.png", png_bytes(), "image/png")}, headers=ana)).json()
    await _make(database, settings)
    media = await _get(database, settings, sent["id"])
    assert media.eco_url and media.standard_url == ""


async def test_a_video_gets_light_mp4s_and_an_adaptive_stream(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings, tmp_path: Path
) -> None:
    ana = await sign_up("ana")
    data = _clip(tmp_path / "clip.mp4", "480x854")
    sent = (await client.post("/v1/media", files={"file": ("clip.mp4", data, "video/mp4")}, headers=ana)).json()
    assert await _make(database, settings) == 1
    media = await _get(database, settings, sent["id"])
    # 854 px de grand côté : le palier économie (640 px) et le palier standard à la taille de la vidéo.
    assert media.eco_url.endswith(".eco.mp4") and media.standard_url.endswith(".standard.mp4")
    master = (await client.get(media.stream_url)).text
    assert master.startswith("#EXTM3U")
    assert master.count("#EXT-X-STREAM-INF") == 2
    assert "RESOLUTION=480x854" in master and "RESOLUTION=360x640" in master
    # Le palier du milieu d'abord : le lecteur commence par lui.
    assert master.index(".standard.m3u8") < master.index(".eco.m3u8")
    base = media.stream_url.rsplit("/", 1)[0]
    variant = (await client.get(f"{base}/{sent['id'].replace('-', '')}.eco.m3u8")).text
    # Le palier du flux découpe le MP4 économie par plages d'octets : un seul fichier pour les deux usages.
    assert "#EXT-X-BYTERANGE" in variant and media.eco_url.rsplit("/", 1)[1] in variant
    partial = await client.get(media.eco_url, headers={"Range": "bytes=0-99"})
    assert partial.status_code == 206 and len(partial.content) == 100


async def test_raw_uploads_of_a_draft_get_no_versions(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings
) -> None:
    """Les fichiers bruts d'un brouillon ne sont pas montrés : c'est le rendu publié qui aura ses versions."""
    ana = await sign_up("ana")
    upload = await _send(client, ana, png_bytes(size=(1600, 1200)), "image/png")
    assert upload["state"] == "pret"
    assert await _make(database, settings) == 0


async def test_an_unreadable_video_is_marked_and_not_retried(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings
) -> None:
    ana = await sign_up("ana")
    sent = (
        await client.post(
            "/v1/media",
            files={"file": ("clip.mp4", b"\x00\x00\x00\x18ftypmp42" + b"\x00" * 64, "video/mp4")},
            headers=ana,
        )
    ).json()
    assert await _make(database, settings) == 1
    media = await _get(database, settings, sent["id"])
    assert media.eco_url == media.stream_url == ""
    assert await _make(database, settings) == 0


async def test_discarding_a_media_removes_its_lighter_files(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings, tmp_path: Path
) -> None:
    ana = await sign_up("ana")
    data = _clip(tmp_path / "clip.mp4", "320x240", seconds=2)
    sent = (await client.post("/v1/media", files={"file": ("clip.mp4", data, "video/mp4")}, headers=ana)).json()
    await _make(database, settings)
    folder = Path(settings.media_dir)
    stem = sent["id"].replace("-", "")
    assert sorted(p.name for p in folder.glob(f"{stem}.*")) != []
    async for session in database.session():
        await MediaService.for_session(session, settings).discard(uuid.UUID(sent["id"]))
    assert list(folder.glob(f"{stem}*")) == []


def test_the_ladder_follows_the_size_of_the_video() -> None:
    def names(width: int, height: int) -> list[str]:
        return [rung.name for rung in video_rungs(VideoFacts(width, height, 10, True))]

    # Une vidéo publiée (1 080 px au plus) : les trois paliers, le dernier à sa taille.
    assert names(608, 1080) == ["eco", "standard", "full"]
    assert rung_size(VideoFacts(608, 1080, 10, True), 1080) == (608, 1080)
    assert rung_size(VideoFacts(608, 1080, 10, True), 640) == (360, 640)
    # Une 4K importée : trois paliers, le plus haut ramené à 1 080 px.
    assert names(3840, 2160) == ["eco", "standard", "full"]
    assert rung_size(VideoFacts(3840, 2160, 10, True), 1080) == (1080, 608)
    # Une petite vidéo : un seul palier, plus léger, à sa taille.
    assert names(400, 300) == ["eco"]
    assert rung_size(VideoFacts(400, 300, 10, True), 640) == (400, 300)


async def test_a_file_shown_as_it_is_gets_its_versions_on_request(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings
) -> None:
    """Un fichier envoyé par morceaux et montré tel quel (une story) : ses versions sont faites sur demande."""
    ana = await sign_up("ana")
    upload = await _send(client, ana, png_bytes(size=(1600, 1200)), "image/png")
    assert await _make(database, settings) == 0
    async for session in database.session():
        await MediaService.for_session(session, settings).request_renditions(uuid.UUID(upload["media_id"]))
    assert await _make(database, settings) == 1
    assert (await _get(database, settings, upload["media_id"])).eco_url


async def test_a_photo_sent_in_a_message_gets_its_versions(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings
) -> None:
    from tests.test_messages import _follow, _open, _thread
    from tests.test_messages import _send as send_message

    lina, nora = await sign_up("lina"), await sign_up("nora")
    await _follow(client, nora, "lina")
    chat = await _open(client, lina, "nora")
    # Envoyée par morceaux, comme le fait l'app : sans le message, elle n'aurait pas de versions.
    photo = (await _send(client, lina, png_bytes(size=(2400, 1800)), "image/png"))["media_id"]
    await send_message(client, lina, chat["id"], "Repérage", media_ids=[photo])
    assert await _make(database, settings) == 1
    shown = (await _thread(client, nora, chat["id"]))[0]["media"][0]
    assert shown["eco_url"] and shown["standard_url"] and shown["stream_url"] == ""

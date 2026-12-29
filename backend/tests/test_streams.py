"""Les directs : l'artiste lance (ses abonnés sont prévenus et le voient), ses abonnés seulement le regardent, il le
termine. La vidéo passe par LiveKit : le serveur ne donne que les jetons, signés avec la clé du serveur LiveKit."""

import base64
import hashlib
import hmac
import io
import json
import subprocess
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any

import imageio_ffmpeg  # type: ignore[import-untyped]
import pytest
from httpx import AsyncClient
from PIL import Image
from pydantic import SecretStr

from app.core.config import Settings
from app.core.db import Database
from app.modules.streams.livekit import LiveKitRooms
from app.modules.streams.service import StreamService
from tests.conftest import SignUp

SECRET = "secret-de-test-pour-livekit"


def _claims(token: str) -> dict[str, Any]:
    head, body, signature = token.split(".")
    expected = hmac.new(SECRET.encode(), f"{head}.{body}".encode(), hashlib.sha256).digest()
    assert base64.urlsafe_b64decode(signature + "==") == expected
    return dict(json.loads(base64.urlsafe_b64decode(body + "==")))


@dataclass
class FakeLiveKit:
    """Le serveur LiveKit des essais : il note les actions demandées, et dit qui est dans chaque salle."""

    calls: list[tuple[str, dict[str, str]]] = field(default_factory=list)
    inside: dict[str, list[str]] = field(default_factory=dict)

    async def call(self, method: str, body: dict[str, str], room: str, *, create: bool = False) -> Any:
        self.calls.append((method, body))
        if method == "ListParticipants":
            return {"participants": [{"identity": who} for who in self.inside.get(room, [])]}
        return {}


@pytest.fixture
def livekit(monkeypatch: pytest.MonkeyPatch) -> FakeLiveKit:
    fake = FakeLiveKit()
    monkeypatch.setattr(LiveKitRooms, "_call", fake.call)
    return fake


@pytest.fixture
def opened(settings: Settings, livekit: FakeLiveKit) -> Settings:
    settings.livekit_url = "ws://livekit.test:7880"
    settings.livekit_api_key = "cle-de-test"
    settings.livekit_api_secret = SecretStr(SECRET)
    return settings


async def test_streams_stay_closed_without_livekit(client: AsyncClient, sign_up: SignUp, settings: Settings) -> None:
    settings.livekit_url = ""
    tom = await sign_up("tom")
    assert (await client.post("/v1/me/streams", json={}, headers=tom)).status_code == 403


async def test_a_stream_is_for_followers_and_ends(client: AsyncClient, sign_up: SignUp, opened: Settings) -> None:
    tom, maya, sami = await sign_up("tom"), await sign_up("maya"), await sign_up("sami")
    await client.put("/v1/creators/tom/following", headers=maya)

    started = await client.post("/v1/me/streams", json={"new_title": "Atelier d'hiver"}, headers=tom)
    assert started.status_code == 201, started.text
    access = started.json()
    stream_id = access["stream"]["id"]
    assert access["url"] == "ws://livekit.test:7880" and access["stream"]["title"] == "Atelier d'hiver"
    claims = _claims(access["token"])
    assert claims["iss"] == "cle-de-test" and claims["video"]["canPublish"] is True
    room = claims["video"]["room"]
    # L'œuvre nouvelle est une œuvre en cours, comme pour une story.
    assert [g["title"] for g in (await client.get("/v1/me/geneses", headers=tom)).json()] == ["Atelier d'hiver"]

    # Ses abonnés le voient et le regardent sans publier ; les autres, non.
    listed = (await client.get("/v1/streams", headers=maya)).json()
    assert [(s["id"], s["creator"]["handle"], s["is_mine"]) for s in listed] == [(stream_id, "tom", False)]
    assert (await client.get("/v1/streams", headers=sami)).json() == []
    joined = await client.post(f"/v1/streams/{stream_id}/join", headers=maya)
    assert joined.status_code == 200, joined.text
    viewer = _claims(joined.json()["token"])
    assert viewer["video"]["room"] == room and viewer["video"]["canPublish"] is False
    assert (await client.post(f"/v1/streams/{stream_id}/join", headers=sami)).status_code == 404

    # Seul l'artiste le termine ; ensuite on n'y entre plus.
    assert (await client.post(f"/v1/me/streams/{stream_id}/end", headers=maya)).status_code == 404
    assert (await client.post(f"/v1/me/streams/{stream_id}/end", headers=tom)).status_code == 204
    assert (await client.get("/v1/streams", headers=maya)).json() == []
    assert (await client.post(f"/v1/streams/{stream_id}/join", headers=maya)).status_code == 404


async def test_a_new_stream_replaces_the_old_one(client: AsyncClient, sign_up: SignUp, opened: Settings) -> None:
    tom = await sign_up("tom")
    first = (await client.post("/v1/me/streams", json={}, headers=tom)).json()["stream"]["id"]
    second = (await client.post("/v1/me/streams", json={}, headers=tom)).json()["stream"]["id"]
    assert [s["id"] for s in (await client.get("/v1/streams", headers=tom)).json()] == [second] != [first]


async def test_the_replay_becomes_a_story_longer_than_a_minute(
    client: AsyncClient, sign_up: SignUp, opened: Settings, tmp_path: Path
) -> None:
    tom, maya = await sign_up("tom"), await sign_up("maya")
    await client.put("/v1/creators/tom/following", headers=maya)
    started = await client.post("/v1/me/streams", json={"new_title": "Atelier d'hiver"}, headers=tom)
    stream_id = started.json()["stream"]["id"]
    await client.post(f"/v1/me/streams/{stream_id}/end", headers=tom)

    # Deux minutes filmées par l'iPhone de l'artiste : trop long pour une story ordinaire, pas pour une rediffusion.
    clip = tmp_path / "direct.mp4"
    subprocess.run(
        [
            imageio_ffmpeg.get_ffmpeg_exe(),
            "-hide_banner",
            "-loglevel",
            "error",
            "-f",
            "lavfi",
            "-i",
            "testsrc=duration=120:size=64x112:rate=2",
            "-pix_fmt",
            "yuv420p",
            str(clip),
        ],
        check=True,
    )
    sent = await client.post("/v1/media", files={"file": ("direct.mp4", clip.read_bytes(), "video/mp4")}, headers=tom)
    assert sent.status_code == 201, sent.text
    media_id = sent.json()["id"]
    plain = await client.post("/v1/me/stories", json={"media_id": media_id}, headers=tom)
    assert plain.status_code == 403  # une story ordinaire dure une minute au plus

    # Seul l'artiste rediffuse son direct ; la rediffusion rejoint l'œuvre dont il parlait.
    assert (
        await client.post(f"/v1/me/streams/{stream_id}/replay", json={"media_id": media_id}, headers=maya)
    ).status_code == 404
    replay = await client.post(f"/v1/me/streams/{stream_id}/replay", json={"media_id": media_id}, headers=tom)
    assert replay.status_code == 201, replay.text
    assert replay.json()["genesis_title"] == "Atelier d'hiver"
    again = await client.post(f"/v1/me/streams/{stream_id}/replay", json={"media_id": media_id}, headers=tom)
    assert again.json()["id"] == replay.json()["id"]  # renvoyée deux fois : une seule story
    seen = (await client.get("/v1/geneses/creators/tom", headers=maya)).json()
    assert [s["id"] for s in seen] == [replay.json()["id"]]


async def test_the_live_card_shows_a_fresh_picture(client: AsyncClient, sign_up: SignUp, opened: Settings) -> None:
    tom, maya = await sign_up("tom"), await sign_up("maya")
    await client.put("/v1/creators/tom/following", headers=maya)
    stream_id = (await client.post("/v1/me/streams", json={}, headers=tom)).json()["stream"]["id"]
    assert (await client.get("/v1/streams", headers=maya)).json()[0]["snapshot_url"] == ""

    picture = io.BytesIO()
    Image.new("RGB", (90, 160), (200, 80, 40)).save(picture, "JPEG")
    sent = await client.put(
        f"/v1/me/streams/{stream_id}/snapshot",
        content=picture.getvalue(),
        headers={**tom, "Content-Type": "image/jpeg"},
    )
    assert sent.status_code == 204, sent.text
    url = (await client.get("/v1/streams", headers=maya)).json()[0]["snapshot_url"]
    assert url.startswith(f"/media/live-{stream_id.replace('-', '')}.jpg?v=")
    assert (await client.get(url)).status_code == 200
    # Seul l'artiste l'envoie, et seulement une image.
    other = await client.put(f"/v1/me/streams/{stream_id}/snapshot", content=picture.getvalue(), headers=maya)
    assert other.status_code == 404
    bad = await client.put(f"/v1/me/streams/{stream_id}/snapshot", content=b"pas une image", headers=tom)
    assert bad.status_code == 403
    # Le direct fini, l'image s'en va.
    await client.post(f"/v1/me/streams/{stream_id}/end", headers=tom)
    assert (await client.get(url.split("?")[0])).status_code == 404


async def test_an_encrypted_stream_hands_its_signing_key_to_followers(
    client: AsyncClient, sign_up: SignUp, opened: Settings
) -> None:
    tom, maya = await sign_up("tom"), await sign_up("maya")
    await client.put("/v1/creators/tom/following", headers=maya)
    bad = await client.post("/v1/me/streams", json={"signing_key": "cGFzIHVuZSBjbGU="}, headers=tom)
    assert bad.status_code == 403
    key = base64.b64encode(bytes(range(256)) * 7 + bytes(160)).decode()  # 1952 octets
    started = await client.post("/v1/me/streams", json={"signing_key": key}, headers=tom)
    assert started.status_code == 201, started.text
    stream_id = started.json()["stream"]["id"]
    # Le serveur ne fait que la transmettre : ceux qui regardent vérifient avec elle la clé que l'artiste leur remet.
    assert (await client.get("/v1/streams", headers=maya)).json()[0]["signing_key"] == key
    assert (await client.post(f"/v1/streams/{stream_id}/join", headers=maya)).json()["stream"]["signing_key"] == key


async def _id(client: AsyncClient, headers: dict[str, str]) -> str:
    return str((await client.get("/v1/accounts/me", headers=headers)).json()["id"]).replace("-", "")


async def test_who_may_no_longer_watch_leaves_the_room(
    client: AsyncClient, sign_up: SignUp, opened: Settings, livekit: FakeLiveKit, database: Database
) -> None:
    tom, maya, sami = await sign_up("tom"), await sign_up("maya"), await sign_up("sami")
    for viewer in (maya, sami):
        await client.put("/v1/creators/tom/following", headers=viewer)
    access = (await client.post("/v1/me/streams", json={}, headers=tom)).json()
    stream_id, room = access["stream"]["id"], _claims(access["token"])["video"]["room"]
    # Un jeton ne sert qu'à entrer : dix minutes, LiveKit renouvelle celui de qui est dans la salle.
    claims = _claims((await client.post(f"/v1/streams/{stream_id}/join", headers=maya)).json()["token"])
    assert claims["exp"] - claims["nbf"] <= 11 * 60
    livekit.inside[room] = [await _id(client, tom), await _id(client, maya), await _id(client, sami)]

    # Tom bloque Maya pendant le direct : au ménage suivant, elle sort de la salle ; Sami reste.
    assert (await client.put("/v1/creators/maya/block", headers=tom)).status_code in (200, 204)
    async for session in database.session():
        assert await StreamService.for_session(session, opened).sweep() == 1
    removed = [body["identity"] for method, body in livekit.calls if method == "RemoveParticipant"]
    assert removed == [await _id(client, maya)]
    assert (await client.post(f"/v1/streams/{stream_id}/join", headers=maya)).status_code == 404

    # Terminé : la salle est fermée, tout le monde en sort.
    await client.post(f"/v1/me/streams/{stream_id}/end", headers=tom)
    assert ("DeleteRoom", {"room": room}) in livekit.calls


async def test_the_stream_of_a_leaving_account_closes(
    client: AsyncClient, sign_up: SignUp, opened: Settings, livekit: FakeLiveKit, database: Database
) -> None:
    tom, maya = await sign_up("tom"), await sign_up("maya")
    await client.put("/v1/creators/tom/following", headers=maya)
    access = (await client.post("/v1/me/streams", json={}, headers=tom)).json()
    stream_id, room = access["stream"]["id"], _claims(access["token"])["video"]["room"]
    # Tom demande la suppression de son compte : son direct ne s'ouvre plus, et se ferme au ménage suivant.
    assert (await client.post("/v1/me/deletion", json={"handle": "tom"}, headers=tom)).status_code in (200, 202, 204)
    assert (await client.post(f"/v1/streams/{stream_id}/join", headers=maya)).status_code == 404
    async for session in database.session():
        await StreamService.for_session(session, opened).sweep()
    assert ("DeleteRoom", {"room": room}) in livekit.calls

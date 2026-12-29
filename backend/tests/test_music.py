"""La bibliothèque libre : la recherche passe par Openverse et Internet Archive (ici, un serveur local qui répond
comme eux) ; seuls le domaine public, le CC0 et le CC BY passent ; rien n'est stocké, sauf le passage posé sur une
photo ; une œuvre qui pose un morceau affiche son crédit."""

import json
import subprocess
import threading
import uuid
from collections.abc import Iterator
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qs, urlparse

import imageio_ffmpeg  # type: ignore[import-untyped]
import pytest
from httpx import AsyncClient
from pydantic import SecretStr

from app.core.config import Settings
from app.core.db import Database
from app.modules.media.render import probe_duration
from app.modules.music import service as music_service
from app.modules.music.providers import license_code
from tests.conftest import SignUp
from tests.test_drafts import _jpeg, _save, _send, _tick


def _tune(destination: Path, frequency: int, seconds: int = 8) -> bytes:
    subprocess.run(
        [
            imageio_ffmpeg.get_ffmpeg_exe(),
            "-hide_banner",
            "-loglevel",
            "error",
            "-f",
            "lavfi",
            "-i",
            f"sine=frequency={frequency}:duration={seconds}",
            str(destination),
        ],
        check=True,
    )
    return destination.read_bytes()


# Ce que chaque faux serveur a reçu comme autorisation sur la recherche Openverse.
AUTHORIZATIONS: dict[str, list[str]] = {}
# Ce que le faux Epidemic Sound a reçu : (chemin, autorisation, identifiant de l'utilisateur).
EPIDEMIC_CALLS: list[tuple[str, str, str]] = []


def seen_auth(base: str) -> list[str]:
    return AUTHORIZATIONS.get(base, [])


@pytest.fixture
def music_server(tmp_path: Path) -> Iterator[str]:
    """Répond comme Openverse (/v1/audio/) et Internet Archive (/advancedsearch.php, /metadata, /download)."""
    tunes = {"aube": _tune(tmp_path / "aube.mp3", 440), "valse": _tune(tmp_path / "valse.mp3", 330)}

    class Handler(BaseHTTPRequestHandler):
        def log_message(self, *args: object) -> None:
            return

        def _json(self, body: object) -> None:
            data = json.dumps(body).encode()
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)

        def do_POST(self) -> None:
            # Le jeton d'application d'Openverse, contre la clé.
            length = int(self.headers.get("Content-Length") or 0)
            form = parse_qs(self.rfile.read(length).decode())
            ok = form.get("client_id") == ["cle-diniz"] and form.get("client_secret") == ["secret-diniz"]
            self._json({"access_token": "jeton-1", "expires_in": 36000, "token_type": "Bearer"} if ok else {})

        def do_GET(self) -> None:
            url = urlparse(self.path)
            base = f"http://127.0.0.1:{self.connection.getsockname()[1]}"
            if url.path.startswith("/v0/"):
                EPIDEMIC_CALLS.append(
                    (url.path, self.headers.get("Authorization") or "", self.headers.get("x-partner-user-id") or "")
                )
                if self.headers.get("Authorization") != "Bearer cle-epidemic":
                    self.send_response(401)
                    self.end_headers()
                    return
                song = {
                    "id": "545ad2f4-1bf2-4c88-b32f-d96dcf099be7",
                    "title": "LUB",
                    "mainArtists": ["Amaroo"],
                    "featuredArtists": [],
                    "length": 183,
                    "genres": [{"id": "afrobeats", "name": "Afrobeats"}],
                }
                if url.path == "/v0/tracks/search":
                    self._json({"tracks": [song]})
                elif url.path == "/v0/collections":
                    self._json({"collections": [{"id": "tendances", "name": "Now Trending"}]})
                elif url.path == "/v0/collections/tendances":
                    self._json({"tracks": [{**song, "title": "Tendance"}]})
                elif url.path.endswith("/stream"):
                    self._json({"url": f"{base}/hls/lub.m3u8", "expires": "2026-11-29T18:56:09Z"})
                elif url.path.endswith("/download"):
                    self._json({"url": f"{base}/files/aube.mp3?Signature=x", "expires": "2026-11-29T18:56:09Z"})
                else:
                    self.send_response(404)
                    self.end_headers()
            elif url.path == "/v1/audio/":
                assert parse_qs(url.query)["license"] == ["cc0,pdm,by"]
                AUTHORIZATIONS.setdefault(base, []).append(self.headers.get("Authorization") or "sans jeton")
                self._json(
                    {
                        "results": [
                            {
                                "id": "33d74b38-3baf-41b4-bfa8-27a292d26b0b",
                                "title": "Aube",
                                "creator": "Lea Martin",
                                "license": "by",
                                "license_version": "4.0",
                                "foreign_landing_url": "https://www.jamendo.com/track/1",
                                "url": f"{base}/files/aube.mp3",
                                "duration": 8000,
                                "genres": ["ambient"],
                            },
                            # Même si la source en renvoyait un, un morceau « NC » ne passe pas.
                            {
                                "id": "5d7a84a5-f700-4aeb-93db-b039673e7acc",
                                "title": "Pas commercial",
                                "creator": "X",
                                "license": "by-nc",
                                "license_version": "3.0",
                                "url": f"{base}/files/aube.mp3",
                                "duration": 8000,
                            },
                        ]
                    }
                )
            elif url.path == "/advancedsearch.php":
                self._json(
                    {
                        "response": {
                            "docs": [
                                {
                                    "identifier": "valse-1910",
                                    "title": "Valse",
                                    "creator": "Orchestre 1910",
                                    "licenseurl": "http://creativecommons.org/publicdomain/mark/1.0/",
                                },
                                {
                                    "identifier": "partage",
                                    "title": "Partage",
                                    "licenseurl": "https://creativecommons.org/licenses/by-sa/4.0/",
                                },
                            ]
                        }
                    }
                )
            elif url.path == "/metadata/valse-1910":
                self._json(
                    {
                        "files": [
                            {"name": "valse.flac", "format": "Flac", "length": "48.0"},
                            {"name": "valse.mp3", "format": "VBR MP3", "length": "0:48", "title": "Valse lente"},
                        ]
                    }
                )
            elif url.path in ("/files/aube.mp3", "/download/valse-1910/valse.mp3"):
                data = tunes["aube" if "aube" in url.path else "valse"]
                self.send_response(200)
                self.send_header("Content-Type", "audio/mpeg")
                self.send_header("Content-Length", str(len(data)))
                self.end_headers()
                self.wfile.write(data)
            else:
                self.send_response(404)
                self.end_headers()

    server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
    thread = threading.Thread(target=server.serve_forever, daemon=True)
    thread.start()
    music_service._CACHE.clear()
    EPIDEMIC_CALLS.clear()
    yield f"http://127.0.0.1:{server.server_address[1]}"
    server.shutdown()
    music_service._CACHE.clear()


@pytest.fixture
def settings(tmp_path: Path, music_server: str) -> Settings:
    return Settings(
        environment="test",
        accounts_verified_by_default=True,
        signup_requires_email=False,
        media_dir=str(tmp_path / "media"),
        openverse_url=music_server,
        archive_url=music_server,
        epidemic_url=music_server,
        epidemic_api_key=SecretStr("cle-epidemic"),
    )


def test_only_free_licenses_pass() -> None:
    assert license_code("by", "4.0") == "cc-by-4.0"
    assert license_code("cc0") == "cc0" and license_code("pdm") == "domaine-public"
    assert license_code("http://creativecommons.org/publicdomain/zero/1.0/") == "cc0"
    assert license_code("https://creativecommons.org/licenses/by/2.5/") == "cc-by-2.5"
    for refused in ("by-nc", "by-sa", "https://creativecommons.org/licenses/by-nd/4.0/", "", "by-nc-sa"):
        assert license_code(refused, "4.0") is None


async def test_both_sources_are_searched_and_nothing_is_stored(
    client: AsyncClient, sign_up: SignUp, settings: Settings
) -> None:
    assert (await client.get("/v1/music/tracks")).status_code == 401
    ana = await sign_up("ana")
    found = (await client.get("/v1/music/tracks", params={"q": "aube", "mood": "Calme"}, headers=ana)).json()
    assert [(t["title"], t["source"], t["license_label"]) for t in found] == [
        ("Aube", "Openverse", "CC BY 4.0"),
        ("Valse lente", "Internet Archive", "Domaine public"),
    ]
    assert found[0]["credit"] == "« Aube » — Lea Martin · CC BY 4.0"
    assert found[1]["url"].endswith("/download/valse-1910/valse.mp3") and found[1]["duration"] == 48
    assert "Calme" in (await client.get("/v1/music/moods", headers=ana)).json()
    # La musique reste chez ses sources : rien n'est écrit dans le dossier des médias.
    assert not list(Path(settings.media_dir).glob("*.mp3"))


async def test_a_montage_with_a_library_track_credits_it(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings
) -> None:
    ana = await sign_up("ana")
    track = (await client.get("/v1/music/tracks", params={"q": "aube"}, headers=ana)).json()[0]
    photo = await _send(client, ana, _jpeg((300, 400)), "image/jpeg")
    draft_id = str(uuid.uuid4())
    montage = {
        "clips": [{"upload_id": photo["id"], "photo_duration": 4}],
        # Le morceau coupé aux ciseaux : deux passages du même fichier.
        "sounds": [
            {"track_id": track["id"], "start": 0, "length": 1.5},
            {"track_id": track["id"], "start": 2, "offset": 3, "length": 2},
        ],
    }
    await _save(client, ana, draft_id, media=[{"upload_id": photo["id"]}], montage=montage)
    await client.post(f"/v1/drafts/{draft_id}/publish", json={"key": "cle-musique-1"}, headers=ana)
    await _tick(database, settings)
    final = (await client.get(f"/v1/drafts/{draft_id}", headers=ana)).json()
    assert final["state"] == "publie", final["failure"]
    work = (await client.get(f"/v1/contents/{final['content_id']}", headers=ana)).json()
    assert work["media"]["kind"] == "video"
    assert [c["credit"] for c in work["music_credits"]] == ["« Aube » — Lea Martin · CC BY 4.0"]
    # Le morceau n'a servi qu'au rendu : pas de copie gardée.
    assert not list(Path(settings.media_dir).glob("*.m4a"))


async def test_a_photo_keeps_only_its_passage_and_credits_it(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings
) -> None:
    ana = await sign_up("ana")
    track = (await client.get("/v1/music/tracks", params={"q": "valse"}, headers=ana)).json()[1]
    photo = await _send(client, ana, _jpeg(), "image/jpeg")
    draft_id = str(uuid.uuid4())
    saved = await _save(
        client, ana, draft_id, media=[{"upload_id": photo["id"]}], sound_track_id=track["id"], sound_start=2
    )
    assert saved["sound_track_id"] == track["id"] and saved["sound_start"] == 2
    await client.post(f"/v1/drafts/{draft_id}/publish", json={"key": "cle-musique-2"}, headers=ana)
    await _tick(database, settings)
    final = (await client.get(f"/v1/drafts/{draft_id}", headers=ana)).json()
    assert final["state"] == "publie", final["failure"]
    work = (await client.get(f"/v1/contents/{final['content_id']}", headers=ana)).json()
    assert work["sound_url"].endswith(".m4a")
    assert work["music_credits"][0]["license_label"] == "Domaine public"
    kept = list(Path(settings.media_dir).glob("*.m4a"))
    assert len(kept) == 1  # le passage, à partir de 2 s


async def test_a_montage_sound_comes_from_one_known_source(client: AsyncClient, sign_up: SignUp) -> None:
    ana = await sign_up("ana")
    photo = await _send(client, ana, _jpeg(), "image/jpeg")
    both = {"upload_id": str(uuid.uuid4()), "track_id": str(uuid.uuid4())}
    response = await client.put(
        f"/v1/drafts/{uuid.uuid4()}",
        json={
            "version": 0,
            "text": "",
            "salon": "photo",
            "media": [{"upload_id": photo["id"]}],
            "montage": {"clips": [{"upload_id": photo["id"]}], "sounds": [both]},
        },
        headers=ana,
    )
    assert response.status_code == 422
    draft_id = str(uuid.uuid4())
    await _save(
        client,
        ana,
        draft_id,
        media=[{"upload_id": photo["id"]}],
        montage={"clips": [{"upload_id": photo["id"]}], "sounds": [{"track_id": str(uuid.uuid4())}]},
    )
    refused = await client.post(f"/v1/drafts/{draft_id}/publish", json={"key": "cle-musique-3"}, headers=ana)
    assert refused.status_code == 404, refused.text


async def test_an_uploaded_sound_on_photos_keeps_only_its_passage(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings, tmp_path: Path
) -> None:
    ana = await sign_up("ana")
    long_tune = _tune(tmp_path / "long.m4a", 500, seconds=75)
    sound = await _send(client, ana, long_tune, "audio/mp4")
    photo = await _send(client, ana, _jpeg(), "image/jpeg")
    draft_id = str(uuid.uuid4())
    saved = await _save(
        client,
        ana,
        draft_id,
        media=[{"upload_id": photo["id"]}],
        sound_upload_id=sound["id"],
        sound_start=10,
        sound_length=30,
    )
    assert saved["sound_length"] == 30
    await client.post(f"/v1/drafts/{draft_id}/publish", json={"key": "cle-musique-4"}, headers=ana)
    await _tick(database, settings)
    final = (await client.get(f"/v1/drafts/{draft_id}", headers=ana)).json()
    assert final["state"] == "publie", final["failure"]
    work = (await client.get(f"/v1/contents/{final['content_id']}", headers=ana)).json()
    kept = Path(settings.media_dir) / work["sound_url"].rsplit("/", 1)[-1]
    assert 29 < await probe_duration(kept) < 31.5  # trente secondes, à partir de 10 s
    assert work["music_credits"] == []  # un fichier à moi : rien à créditer


async def test_the_openverse_key_is_used_when_configured(tmp_path: Path, music_server: str) -> None:
    from app.modules.music.providers import _TOKEN, MusicProviders

    _TOKEN.clear()
    without = MusicProviders(music_server, music_server, 5.0)
    keyed = MusicProviders(music_server, music_server, 5.0, "cle-diniz", "secret-diniz")
    assert len(await without._from_openverse("aube", 5)) == 1
    assert len(await keyed._from_openverse("aube", 5)) == 1
    assert len(await keyed._from_openverse("aube", 5)) == 1  # le jeton est gardé, pas redemandé
    assert _TOKEN["cle-diniz"][0] == "jeton-1"
    # Sans clé, aucune demande de jeton ; avec, chaque recherche porte le jeton.
    assert seen_auth(music_server) == ["sans jeton", "Bearer jeton-1", "Bearer jeton-1"]
    _TOKEN.clear()


async def test_sound_tracks_on_photos_are_mixed_to_the_exact_length(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings, tmp_path: Path
) -> None:
    ana = await sign_up("ana")
    voice = await _send(client, ana, _tune(tmp_path / "voix.m4a", 300, seconds=10), "audio/mp4")
    guitar = await _send(client, ana, _tune(tmp_path / "guitare.m4a", 700, seconds=10), "audio/mp4")
    photo = await _send(client, ana, _jpeg(), "image/jpeg")
    draft_id = str(uuid.uuid4())
    sounds = [
        {"upload_id": voice["id"], "start": 0, "offset": 2, "length": 6},
        {"upload_id": guitar["id"], "start": 4, "length": 8, "volume": 60, "fade_out": 1},
    ]
    saved = await _save(
        client, ana, draft_id, media=[{"upload_id": photo["id"]}], montage={"sounds": sounds}, sound_length=11.5
    )
    assert saved["sound_length"] == 11.5
    await client.post(f"/v1/drafts/{draft_id}/publish", json={"key": "cle-pistes-1"}, headers=ana)
    await _tick(database, settings)
    final = (await client.get(f"/v1/drafts/{draft_id}", headers=ana)).json()
    assert final["state"] == "publie", final["failure"]
    work = (await client.get(f"/v1/contents/{final['content_id']}", headers=ana)).json()
    assert work["media"]["kind"] == "image"  # des photos, pas une vidéo
    mixed = Path(settings.media_dir) / work["sound_url"].rsplit("/", 1)[-1]
    assert 11 < await probe_duration(mixed) < 12.2  # la durée choisie, à la seconde près


async def test_a_track_published_alone_can_be_mixed_from_sound_tracks(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings, tmp_path: Path
) -> None:
    ana = await sign_up("ana")
    voice = await _send(client, ana, _tune(tmp_path / "voix.m4a", 300, seconds=10), "audio/mp4")
    beat = await _send(client, ana, _tune(tmp_path / "rythme.m4a", 900, seconds=10), "audio/mp4")
    draft_id = str(uuid.uuid4())
    sounds = [
        {"upload_id": beat["id"], "start": 0, "length": 10},
        {"upload_id": beat["id"], "start": 10, "length": 10},
        {"upload_id": voice["id"], "start": 3, "length": 9},
    ]
    await _save(
        client, ana, draft_id, text="Deux temps", habillage="platine", montage={"sounds": sounds}, sound_length=75
    )
    await client.post(f"/v1/drafts/{draft_id}/publish", json={"key": "cle-pistes-2"}, headers=ana)
    await _tick(database, settings)
    final = (await client.get(f"/v1/drafts/{draft_id}", headers=ana)).json()
    assert final["state"] == "publie", final["failure"]
    work = (await client.get(f"/v1/contents/{final['content_id']}", headers=ana)).json()
    assert work["habillage"] == "platine"
    mixed = Path(settings.media_dir) / work["sound_url"].rsplit("/", 1)[-1]
    assert 74 < await probe_duration(mixed) < 76  # plus d'une minute : un morceau n'est pas une boucle


async def test_sound_tracks_cannot_carry_texts(client: AsyncClient, sign_up: SignUp, tmp_path: Path) -> None:
    ana = await sign_up("ana")
    voice = await _send(client, ana, _tune(tmp_path / "voix.m4a", 300, seconds=4), "audio/mp4")
    photo = await _send(client, ana, _jpeg(), "image/jpeg")
    draft_id = str(uuid.uuid4())
    montage = {"sounds": [{"upload_id": voice["id"], "start": 0, "length": 4}], "texts": [{"text": "Bonjour"}]}
    await _save(client, ana, draft_id, media=[{"upload_id": photo["id"]}], montage=montage)
    refused = await client.post(f"/v1/drafts/{draft_id}/publish", json={"key": "cle-pistes-3"}, headers=ana)
    assert refused.status_code == 422, refused.text


def test_the_free_epidemic_key_never_opens_the_catalogue_in_production() -> None:
    key = SecretStr("cle-epidemic")
    assert Settings(environment="development", epidemic_api_key=key).epidemic_enabled
    assert not Settings(environment="production", epidemic_api_key=key).epidemic_enabled
    assert Settings(environment="production", epidemic_api_key=key, epidemic_licensed=True).epidemic_enabled
    assert not Settings(environment="development").epidemic_enabled


async def test_the_epidemic_catalogue_is_searched_and_listened_to(client: AsyncClient, sign_up: SignUp) -> None:
    ana = await sign_up("ana")
    assert (await client.get("/v1/music/sources", headers=ana)).json() == [{"id": "epidemic", "name": "Epidemic Sound"}]
    found = (await client.get("/v1/music/tracks", params={"q": "afro", "source": "epidemic"}, headers=ana)).json()
    assert [(t["title"], t["artist"], t["source"], t["genre"]) for t in found] == [
        ("LUB", "Amaroo", "Epidemic Sound", "Afrobeats")
    ]
    assert found[0]["credit"] == "« LUB » — Amaroo · Epidemic Sound" and found[0]["url"] == ""
    # Sans mot : les morceaux du moment.
    trending = (await client.get("/v1/music/tracks", params={"source": "epidemic"}, headers=ana)).json()
    assert [t["title"] for t in trending] == ["Tendance"]
    listen = (await client.get(f"/v1/music/tracks/{found[0]['id']}/listen", headers=ana)).json()
    assert listen["url"].endswith("/hls/lub.m3u8")
    # La clé reste sur le serveur ; Epidemic ne reçoit qu'un identifiant anonyme, jamais celui du compte.
    me = (await client.get("/v1/accounts/me", headers=ana)).json()
    assert all(auth == "Bearer cle-epidemic" for _, auth, _ in EPIDEMIC_CALLS)
    assert all(user and me["id"] not in user and "ana" not in user for _, _, user in EPIDEMIC_CALLS)
    assert not any(path.endswith("/download") for path, _, _ in EPIDEMIC_CALLS)  # écouter ne coûte rien
    unknown = await client.get("/v1/music/tracks", params={"source": "ailleurs"}, headers=ana)
    assert unknown.status_code == 404


async def test_a_photo_with_an_epidemic_track_downloads_it_once_and_credits_it(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings
) -> None:
    ana = await sign_up("ana")
    track = (await client.get("/v1/music/tracks", params={"q": "afro", "source": "epidemic"}, headers=ana)).json()[0]
    photo = await _send(client, ana, _jpeg(), "image/jpeg")
    draft_id = str(uuid.uuid4())
    await _save(client, ana, draft_id, media=[{"upload_id": photo["id"]}], sound_track_id=track["id"], sound_length=5)
    await client.post(f"/v1/drafts/{draft_id}/publish", json={"key": "cle-musique-epidemic"}, headers=ana)
    await _tick(database, settings)
    final = (await client.get(f"/v1/drafts/{draft_id}", headers=ana)).json()
    assert final["state"] == "publie", final["failure"]
    work = (await client.get(f"/v1/contents/{final['content_id']}", headers=ana)).json()
    assert [c["credit"] for c in work["music_credits"]] == ["« LUB » — Amaroo · Epidemic Sound"]
    assert [path for path, _, _ in EPIDEMIC_CALLS if path.endswith("/download")] == [
        "/v0/tracks/545ad2f4-1bf2-4c88-b32f-d96dcf099be7/download"
    ]

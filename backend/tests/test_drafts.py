"""Créer une publication : envoi par morceaux, brouillons sur le serveur, rendu, publication sûre, programmation."""

import hashlib
import io
import subprocess
import uuid
from datetime import UTC, datetime, timedelta
from pathlib import Path
from typing import Any

import imageio_ffmpeg  # type: ignore[import-untyped]
from httpx import AsyncClient
from PIL import Image

from app.core.config import Settings
from app.core.db import Database
from app.modules.drafts.service import DraftService
from tests.conftest import SignUp, pixel


def _jpeg(size: tuple[int, int] = (400, 300), color: tuple[int, int, int] = (200, 90, 40)) -> bytes:
    buffer = io.BytesIO()
    Image.new("RGB", size, color).save(buffer, format="JPEG", quality=95)
    return buffer.getvalue()


async def _send(
    client: AsyncClient, who: dict[str, str], data: bytes, mime: str, finish: bool = True
) -> dict[str, Any]:
    """Envoie un fichier par morceaux de 1 000 octets ; le termine si demandé."""
    started = await client.post(
        "/v1/uploads", json={"mime": mime, "size": len(data), "sha256": hashlib.sha256(data).hexdigest()}, headers=who
    )
    assert started.status_code == 201, started.text
    upload = started.json()
    if upload["state"] == "pret":
        return dict(upload)
    for offset in range(0, len(data), 1000):
        response = await client.put(
            f"/v1/uploads/{upload['id']}/chunk",
            params={"offset": offset},
            content=data[offset : offset + 1000],
            headers={**who, "Content-Type": "application/octet-stream"},
        )
        assert response.status_code == 200, response.text
    if finish:
        response = await client.post(f"/v1/uploads/{upload['id']}/complete", headers=who)
        assert response.status_code == 200, response.text
        return dict(response.json())
    return dict(upload)


async def _save(client: AsyncClient, who: dict[str, str], draft_id: str, **fields: object) -> dict[str, Any]:
    body = {"version": 0, "text": "Trois soirs sur la côte", "salon": "photo", "media": [], **fields}
    response = await client.put(f"/v1/drafts/{draft_id}", json=body, headers=who)
    assert response.status_code == 200, response.text
    return dict(response.json())


async def _tick(database: Database, settings: Settings, now: datetime | None = None) -> None:
    async for session in database.session():
        await DraftService.for_session(session, settings).tick(now or datetime.now(UTC))


async def test_chunked_upload_resumes_and_checks_the_fingerprint(client: AsyncClient, sign_up: SignUp) -> None:
    ana = await sign_up("ana")
    data = _jpeg()
    upload = await _send(client, ana, data, "image/jpeg", finish=False)
    status = (await client.get(f"/v1/uploads/{upload['id']}", headers=ana)).json()
    assert status["received"] == len(data) and status["state"] == "en_envoi"

    # Un morceau qui ne suit pas ce qui est reçu est refusé : on demande où reprendre.
    wrong = await client.put(f"/v1/uploads/{upload['id']}/chunk", params={"offset": 0}, content=b"x", headers=ana)
    assert wrong.status_code == 409

    done = (await client.post(f"/v1/uploads/{upload['id']}/complete", headers=ana)).json()
    assert done["state"] == "pret" and done["media_id"]

    # Le même fichier, renvoyé par la même personne, n'est stocké qu'une fois.
    again = await _send(client, ana, data, "image/jpeg")
    assert again["id"] == done["id"] and again["media_id"] == done["media_id"]


async def test_a_damaged_file_fails(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings
) -> None:
    ana = await sign_up("ana")
    data = _jpeg()
    started = await client.post(
        "/v1/uploads", json={"mime": "image/jpeg", "size": len(data), "sha256": "0" * 64}, headers=ana
    )
    upload_id = started.json()["id"]
    await client.put(f"/v1/uploads/{upload_id}/chunk", params={"offset": 0}, content=data, headers=ana)
    failed = (await client.post(f"/v1/uploads/{upload_id}/complete", headers=ana)).json()
    assert failed["state"] == "echec" and "abîmé" in failed["failure"]
    # La publication qui l'emporte échoue ; la relancer telle quelle échouerait encore : il faut remplacer le média.
    draft_id = str(uuid.uuid4())
    await _save(client, ana, draft_id, media=[{"upload_id": upload_id, "edit": {}}])
    await client.post(f"/v1/drafts/{draft_id}/publish", json={"key": "cle-abimee-1"}, headers=ana)
    await _tick(database, settings)
    assert (await client.get(f"/v1/drafts/{draft_id}", headers=ana)).json()["state"] == "echec"
    retried = await client.post(f"/v1/drafts/{draft_id}/retry", headers=ana)
    assert retried.status_code == 422 and "remplace-le" in retried.json()["message"]


async def test_draft_versions_protect_against_another_device(client: AsyncClient, sign_up: SignUp) -> None:
    ana = await sign_up("ana")
    draft_id = str(uuid.uuid4())
    first = await _save(client, ana, draft_id)
    assert first["version"] == 1 and first["state"] == "brouillon"
    second = await _save(client, ana, draft_id, version=1, text="Autre texte")
    assert second["version"] == 2
    stale = await client.put(
        f"/v1/drafts/{draft_id}", json={"version": 1, "text": "Plus ancien", "salon": "", "media": []}, headers=ana
    )
    assert stale.status_code == 409
    assert [d["id"] for d in (await client.get("/v1/me/drafts", headers=ana)).json()] == [draft_id]
    # Personne d'autre ne le voit.
    nora = await sign_up("nora")
    assert (await client.get(f"/v1/drafts/{draft_id}", headers=nora)).status_code == 404


async def test_publication_waits_for_its_media_then_renders_once(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings
) -> None:
    ana = await sign_up("ana")
    first = _jpeg((400, 300), (200, 90, 40))
    second = _jpeg((300, 300), (30, 60, 200))
    done = await _send(client, ana, first, "image/jpeg")
    pending = await _send(client, ana, second, "image/jpeg", finish=False)
    draft_id = str(uuid.uuid4())

    empty = await _save(client, ana, draft_id, text="  ")
    refused = await client.post(f"/v1/drafts/{draft_id}/publish", json={"key": "cle-unique-1"}, headers=ana)
    assert refused.status_code == 422 and "médias" in refused.json()["message"]

    media = [
        {"upload_id": done["id"], "edit": {"filter": "Fusain", "intensity": 100}},
        {"upload_id": pending["id"], "edit": {"adjust": {"warmth": 40}}},
    ]
    draft = await _save(client, ana, draft_id, version=empty["version"], aspect="4:5", media=media)
    assert [m["ready"] for m in draft["media"]] == [True, False]

    published = await client.post(f"/v1/drafts/{draft_id}/publish", json={"key": "cle-unique-1"}, headers=ana)
    assert published.json()["state"] == "en_publication"  # le second média arrive encore : elle l'attend
    again = await client.post(f"/v1/drafts/{draft_id}/publish", json={"key": "cle-unique-1"}, headers=ana)
    assert again.json()["state"] == "en_publication"
    assert (
        await client.put(f"/v1/drafts/{draft_id}", json={"version": 2, "salon": ""}, headers=ana)
    ).status_code == 409

    await client.post(f"/v1/uploads/{pending['id']}/complete", headers=ana)
    await _tick(database, settings)
    final = (await client.get(f"/v1/drafts/{draft_id}", headers=ana)).json()
    assert final["state"] == "publie" and final["content_id"]

    work = (await client.get(f"/v1/contents/{final['content_id']}", headers=ana)).json()
    assert work["title"] == "Trois soirs sur la côte" and len(work["gallery"]) == 2
    # Le format 4:5 vaut pour tout le carrousel ; le filtre Fusain met la photo en noir et blanc.
    assert [(m["width"], m["height"]) for m in work["gallery"]] == [(240, 300), (240, 300)]
    path = Path(settings.media_dir) / work["gallery"][0]["url"].rsplit("/", 1)[1]
    with Image.open(path) as rendered:
        red, green, blue = pixel(rendered.convert("RGB"), (120, 150))
    assert red == green == blue
    # L'original reste intact, et publier encore ne crée rien de plus.
    repeat = await client.post(f"/v1/drafts/{draft_id}/publish", json={"key": "autre-cle-2"}, headers=ana)
    assert repeat.json()["content_id"] == final["content_id"]
    feed = (await client.get("/v1/feed/recent", headers=ana)).json()
    assert len(feed) == 1
    assert (await client.get("/v1/me/drafts", headers=ana)).json() == []


async def test_scheduling(client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings) -> None:
    ana = await sign_up("ana")
    upload = await _send(client, ana, _jpeg(), "image/jpeg")
    draft_id = str(uuid.uuid4())
    await _save(client, ana, draft_id, media=[{"upload_id": upload["id"]}])
    now = datetime.now(UTC)
    soon = await client.post(
        f"/v1/drafts/{draft_id}/schedule", json={"at": (now + timedelta(minutes=2)).isoformat()}, headers=ana
    )
    assert soon.status_code == 422
    at = now + timedelta(hours=3)
    scheduled = (await client.post(f"/v1/drafts/{draft_id}/schedule", json={"at": at.isoformat()}, headers=ana)).json()
    assert scheduled["state"] == "programme" and scheduled["scheduled_at"]
    assert (await client.delete(f"/v1/drafts/{draft_id}/schedule", headers=ana)).json()["state"] == "brouillon"
    await client.post(f"/v1/drafts/{draft_id}/schedule", json={"at": at.isoformat()}, headers=ana)

    await _tick(database, settings, now + timedelta(hours=1))  # pas encore l'heure
    assert (await client.get(f"/v1/drafts/{draft_id}", headers=ana)).json()["state"] == "programme"
    await _tick(database, settings, now + timedelta(hours=3, seconds=1))
    assert (await client.get(f"/v1/drafts/{draft_id}", headers=ana)).json()["state"] == "publie"


async def test_a_track_alone_gets_its_turntable_and_a_label(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings
) -> None:
    ana = await sign_up("ana")
    sound = await _send(client, ana, b"\x00\x00\x00\x18ftypM4A " + bytes(2000), "audio/mp4")
    draft_id = str(uuid.uuid4())
    await _save(
        client, ana, draft_id, text="Lumière basse", salon="musique", habillage="platine", sound_upload_id=sound["id"]
    )
    published = await client.post(f"/v1/drafts/{draft_id}/publish", json={"key": "cle-morceau"}, headers=ana)
    assert published.json()["state"] in ("en_publication", "publie")
    await _tick(database, settings)
    final = (await client.get(f"/v1/drafts/{draft_id}", headers=ana)).json()
    assert final["state"] == "publie", final["failure"]
    work = (await client.get(f"/v1/contents/{final['content_id']}", headers=ana)).json()
    # Sans photo, l'étiquette porte le titre ; le son est celui de l'œuvre ; l'app dessine le tourne-disque.
    assert work["habillage"] == "platine" and work["sound_url"] and work["media"]["kind"] == "image"
    assert (work["media"]["width"], work["media"]["height"]) == (1080, 1080)


async def test_a_video_is_cut_sped_up_and_gets_its_cover(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings, tmp_path: Path
) -> None:
    ana = await sign_up("ana")
    clip = tmp_path / "clip.mp4"
    subprocess.run(
        [
            imageio_ffmpeg.get_ffmpeg_exe(),
            "-hide_banner",
            "-loglevel",
            "error",
            "-f",
            "lavfi",
            "-i",
            "testsrc=duration=4:size=320x240:rate=15",
            "-f",
            "lavfi",
            "-i",
            "sine=frequency=440:duration=4",
            "-shortest",
            "-pix_fmt",
            "yuv420p",
            str(clip),
        ],
        check=True,
    )
    upload = await _send(client, ana, clip.read_bytes(), "video/mp4")
    draft_id = str(uuid.uuid4())
    edit = {"trim_start": 1, "trim_end": 3, "speed": 2, "volume": 50, "cover_time": 0.5, "filter": "Nuit"}
    await _save(client, ana, draft_id, aspect="1:1", media=[{"upload_id": upload["id"], "edit": edit}])
    await client.post(f"/v1/drafts/{draft_id}/publish", json={"key": "cle-video-1"}, headers=ana)
    await _tick(database, settings)
    final = (await client.get(f"/v1/drafts/{draft_id}", headers=ana)).json()
    assert final["state"] == "publie", final["failure"]
    video = (await client.get(f"/v1/contents/{final['content_id']}", headers=ana)).json()["media"]
    assert video["kind"] == "video" and video["poster_url"]
    assert video["width"] == video["height"] == 240
    assert 0.8 < video["duration"] < 1.3  # deux secondes gardées, jouées deux fois plus vite


async def test_deleting_a_draft_and_the_cleanup(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings
) -> None:
    ana = await sign_up("ana")
    upload = await _send(client, ana, _jpeg(), "image/jpeg")
    kept = str(uuid.uuid4())
    await _save(client, ana, kept, media=[{"upload_id": upload["id"]}])
    assert (await client.delete(f"/v1/drafts/{kept}", headers=ana)).status_code == 204
    assert (await client.get("/v1/me/drafts", headers=ana)).json() == []

    old = str(uuid.uuid4())
    await _save(client, ana, old)
    async for session in database.session():
        await DraftService.for_session(session, settings).cleanup(datetime.now(UTC) + timedelta(days=31))
    assert (await client.get(f"/v1/drafts/{old}", headers=ana)).status_code == 404


async def test_a_continuation_goes_through_the_same_path(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings
) -> None:
    ana, nora = await sign_up("ana"), await sign_up("nora")
    mother_upload = await _send(client, ana, _jpeg(color=(30, 90, 160)), "image/jpeg")
    mother_draft = str(uuid.uuid4())
    await _save(client, ana, mother_draft, media=[{"upload_id": mother_upload["id"]}])
    await client.post(f"/v1/drafts/{mother_draft}/publish", json={"key": "cle-mere-01"}, headers=ana)
    await _tick(database, settings)
    seuil = (await client.get(f"/v1/drafts/{mother_draft}", headers=ana)).json()["content_id"]

    # Une suite : pas de texte, un art au choix, mes retouches ; seule l'autrice continue son œuvre.
    upload = await _send(client, ana, _jpeg(color=(200, 40, 60)), "image/jpeg")
    suite_draft = str(uuid.uuid4())
    saved = await _save(
        client,
        ana,
        suite_draft,
        text="",
        salon="danse",
        reply_to=seuil,
        media=[{"upload_id": upload["id"], "edit": {"filter": "Encre"}}],
    )
    assert saved["reply_to"] == seuil
    published = await client.post(f"/v1/drafts/{suite_draft}/publish", json={"key": "cle-suite-1"}, headers=ana)
    assert published.status_code == 200, published.text
    await _tick(database, settings)
    final = (await client.get(f"/v1/drafts/{suite_draft}", headers=ana)).json()
    assert final["state"] == "publie", final["failure"]
    view = (await client.get(f"/v1/echo/{seuil}", headers=nora)).json()
    assert [(r["id"], r["domain"]) for r in view["replies"]] == [(final["content_id"], "danse")]

    # Quelqu'un d'autre ne peut pas continuer l'œuvre d'Ana : refusé dès « Publier ».
    other = await _send(client, nora, _jpeg(color=(5, 5, 5)), "image/jpeg")
    nora_draft = str(uuid.uuid4())
    await _save(client, nora, nora_draft, text="", reply_to=seuil, media=[{"upload_id": other["id"]}])
    refused = await client.post(f"/v1/drafts/{nora_draft}/publish", json={"key": "cle-nora-1"}, headers=nora)
    assert refused.status_code == 422 and "auteur" in refused.json()["message"]


async def test_the_text_is_optional(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings
) -> None:
    ana = await sign_up("ana")
    photo = await _send(client, ana, _jpeg(), "image/jpeg")
    draft_id = str(uuid.uuid4())
    await _save(client, ana, draft_id, text="", media=[{"upload_id": photo["id"], "edit": {}}])
    published = await client.post(f"/v1/drafts/{draft_id}/publish", json={"key": "sans-texte"}, headers=ana)
    assert published.status_code == 200, published.text
    await _tick(database, settings)
    final = (await client.get(f"/v1/drafts/{draft_id}", headers=ana)).json()
    assert final["state"] == "publie"
    assert (await client.get(f"/v1/contents/{final['content_id']}", headers=ana)).json()["title"] == ""

    # Seul un morceau sans photo a besoin d'un titre : il devient l'étiquette du disque.
    sound = await _send(client, ana, b"\x00\x00\x00\x18ftypM4A " + bytes(2000), "audio/mp4")
    track_id = str(uuid.uuid4())
    await _save(client, ana, track_id, text="", salon="musique", habillage="platine", sound_upload_id=sound["id"])
    refused = await client.post(f"/v1/drafts/{track_id}/publish", json={"key": "morceau-seul"}, headers=ana)
    assert refused.status_code == 422, refused.text
    assert "titre" in refused.json().get("message", ""), refused.text


async def test_the_work_of_a_project_credits_its_team(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings
) -> None:
    lina, nora = await sign_up("lina"), await sign_up("nora")
    for who in (lina, nora):
        assert (await client.put("/v1/pro/status", json={"enabled": True}, headers=who)).status_code == 200
    project = (
        await client.post(
            "/v1/projects",
            json={"title": "Les nuits", "my_role": "Réalisation", "roles": [{"name": "Montage"}]},
            headers=lina,
        )
    ).json()
    montage = next(r["id"] for r in project["roles"] if r["name"] == "Montage")
    await client.post(f"/v1/projects/{project['id']}/roles/{montage}/apply", json={}, headers=nora)
    pending = (await client.get(f"/v1/projects/{project['id']}/applications", headers=lina)).json()
    assert (await client.post(f"/v1/projects/applications/{pending[0]['id']}/accept", headers=lina)).status_code == 200

    # Seul le porteur publie l'œuvre de son projet.
    photo = await _send(client, nora, _jpeg(), "image/jpeg")
    foreign = str(uuid.uuid4())
    await _save(client, nora, foreign, project_id=project["id"], media=[{"upload_id": photo["id"], "edit": {}}])
    refused = await client.post(f"/v1/drafts/{foreign}/publish", json={"key": "pas-le-porteur"}, headers=nora)
    assert refused.status_code == 403 and "porteur" in refused.json()["message"]

    photo = await _send(client, lina, _jpeg(), "image/jpeg")
    draft_id = str(uuid.uuid4())
    saved = await _save(
        client,
        lina,
        draft_id,
        project_id=project["id"],
        media=[{"upload_id": photo["id"], "edit": {}}],
        credits=[{"handle": "nora", "role": "au montage"}],
    )
    assert saved["project_id"] == project["id"]
    await client.post(f"/v1/drafts/{draft_id}/publish", json={"key": "oeuvre-du-projet"}, headers=lina)
    await _tick(database, settings)
    content_id = (await client.get(f"/v1/drafts/{draft_id}", headers=lina)).json()["content_id"]

    # L'œuvre est rattachée au projet ; Nora, membre de l'équipe, n'a rien à confirmer : elle est sur son profil pro.
    assert (await client.get(f"/v1/projects/{project['id']}", headers=lina)).json()["work_id"] == content_id
    assert (await client.get("/v1/credits/pending", headers=nora)).json() == []
    collaborations = (await client.get("/v1/pro/nora", headers=lina)).json()["collaborations"]
    assert [(c["content_id"], c["role"]) for c in collaborations] == [(content_id, "au montage")]
    messages = (await client.get(f"/v1/projects/{project['id']}/messages", headers=nora)).json()
    assert messages[-1]["text"] == "L'œuvre du projet est publiée"


async def test_the_work_of_a_solo_project_is_on_its_pro_profile(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings
) -> None:
    lina = await sign_up("lina")
    assert (await client.put("/v1/pro/status", json={"enabled": True}, headers=lina)).status_code == 200
    project = (
        await client.post(
            "/v1/projects",
            json={"title": "Seule", "my_role": "Réalisation", "roles": [{"name": "Montage"}]},
            headers=lina,
        )
    ).json()
    photo = await _send(client, lina, _jpeg(), "image/jpeg")
    draft_id = str(uuid.uuid4())
    await _save(
        client, lina, draft_id, text="", project_id=project["id"], media=[{"upload_id": photo["id"], "edit": {}}]
    )
    await client.post(f"/v1/drafts/{draft_id}/publish", json={"key": "projet-seule"}, headers=lina)
    await _tick(database, settings)
    content_id = (await client.get(f"/v1/drafts/{draft_id}", headers=lina)).json()["content_id"]

    # Personne d'autre dans l'équipe : l'œuvre du projet est quand même sur son profil pro, à son rôle.
    collaborations = (await client.get("/v1/pro/lina", headers=lina)).json()["collaborations"]
    assert [(c["content_id"], c["role"], c["title"]) for c in collaborations] == [(content_id, "réalisation", "Seule")]


async def test_a_montage_is_published_as_one_vertical_video(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings, tmp_path: Path
) -> None:
    ana = await sign_up("ana")
    clip = tmp_path / "clip.mp4"
    tune = tmp_path / "son.m4a"
    ffmpeg = imageio_ffmpeg.get_ffmpeg_exe()
    subprocess.run(
        [
            ffmpeg,
            "-hide_banner",
            "-loglevel",
            "error",
            "-f",
            "lavfi",
            "-i",
            "testsrc=duration=3:size=320x240:rate=15",
            "-pix_fmt",
            "yuv420p",
            str(clip),
        ],
        check=True,
    )
    subprocess.run(
        [ffmpeg, "-hide_banner", "-loglevel", "error", "-f", "lavfi", "-i", "sine=frequency=440:duration=6", str(tune)],
        check=True,
    )
    video = await _send(client, ana, clip.read_bytes(), "video/mp4")
    photo = await _send(client, ana, _jpeg((300, 400)), "image/jpeg")
    sound = await _send(client, ana, tune.read_bytes(), "audio/mp4")
    draft_id = str(uuid.uuid4())
    montage = {
        "clips": [
            {"upload_id": video["id"], "edit": {"trim_start": 0.5, "trim_end": 2.5}},
            {"upload_id": photo["id"], "photo_duration": 3},
        ],
        "texts": [{"text": "Premier jour", "start": 0.5, "end": 3}],
        "sound_start": 1,
    }
    saved = await _save(
        client,
        ana,
        draft_id,
        media=[{"upload_id": video["id"]}, {"upload_id": photo["id"]}],
        sound_upload_id=sound["id"],
        montage=montage,
    )
    assert saved["montage"]["clips"][1]["photo_duration"] == 3
    await client.post(f"/v1/drafts/{draft_id}/publish", json={"key": "cle-montage-1"}, headers=ana)
    await _tick(database, settings)
    final = (await client.get(f"/v1/drafts/{draft_id}", headers=ana)).json()
    assert final["state"] == "publie", final["failure"]
    work = (await client.get(f"/v1/contents/{final['content_id']}", headers=ana)).json()
    # Une seule vidéo verticale ; le son posé y est mêlé, il ne joue pas en plus.
    assert work["media"]["kind"] == "video" and (work["media"]["width"], work["media"]["height"]) == (1080, 1920)
    assert 4.6 < work["media"]["duration"] < 5.5
    assert not work.get("sound_url") and len(work.get("gallery") or [work["media"]]) == 1


async def test_a_montage_only_uses_the_drafts_media(client: AsyncClient, sign_up: SignUp) -> None:
    ana = await sign_up("ana")
    photo = await _send(client, ana, _jpeg(), "image/jpeg")
    other = await _send(client, ana, _jpeg(color=(10, 10, 10)), "image/jpeg")
    draft_id = str(uuid.uuid4())
    await _save(
        client, ana, draft_id, media=[{"upload_id": photo["id"]}], montage={"clips": [{"upload_id": other["id"]}]}
    )
    refused = await client.post(f"/v1/drafts/{draft_id}/publish", json={"key": "cle-montage-2"}, headers=ana)
    assert refused.status_code in (403, 422), refused.text


async def test_a_photos_timed_text_is_given_to_the_apps(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings
) -> None:
    ana = await sign_up("ana")
    photo = await _send(client, ana, _jpeg(), "image/jpeg")
    draft_id = str(uuid.uuid4())
    texts = [{"text": "Toujours"}, {"text": "Un instant", "start": 1, "end": 3}]
    await _save(client, ana, draft_id, media=[{"upload_id": photo["id"], "edit": {"texts": texts}}])
    await client.post(f"/v1/drafts/{draft_id}/publish", json={"key": "cle-texte-1"}, headers=ana)
    await _tick(database, settings)
    final = (await client.get(f"/v1/drafts/{draft_id}", headers=ana)).json()
    assert final["state"] == "publie", final["failure"]
    media = (await client.get(f"/v1/contents/{final['content_id']}", headers=ana)).json()["media"]
    # Le texte de tout du long est dans l'image ; celui qui n'apparaît qu'un temps revient à l'app, qui le dessine.
    assert [t["text"] for t in media["texts"]] == ["Un instant"]
    assert (media["texts"][0]["start"], media["texts"][0]["end"]) == (1, 3)


async def test_a_montage_mixes_its_sound_tracks(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings, tmp_path: Path
) -> None:
    ana = await sign_up("ana")
    ffmpeg = imageio_ffmpeg.get_ffmpeg_exe()
    tunes = []
    for k, frequency in enumerate((330, 550)):
        tune = tmp_path / f"son{k}.m4a"
        subprocess.run(
            [
                ffmpeg,
                "-hide_banner",
                "-loglevel",
                "error",
                "-f",
                "lavfi",
                "-i",
                f"sine=frequency={frequency}:duration=5",
                str(tune),
            ],
            check=True,
        )
        tunes.append(await _send(client, ana, tune.read_bytes(), "audio/mp4"))
    photo = await _send(client, ana, _jpeg((300, 400)), "image/jpeg")
    draft_id = str(uuid.uuid4())
    # Deux pistes Son, sans le son du brouillon : la première coupée aux ciseaux en deux morceaux.
    montage = {
        "clips": [{"upload_id": photo["id"], "photo_duration": 4}],
        "sounds": [
            {"upload_id": tunes[0]["id"], "start": 0, "offset": 0, "length": 1.5},
            {"upload_id": tunes[0]["id"], "start": 2.5, "offset": 3, "length": 1.5, "fade_out": 0.5},
            {"upload_id": tunes[1]["id"], "start": 1, "volume": 50},
        ],
        "layers": [],
    }
    saved = await _save(client, ana, draft_id, media=[{"upload_id": photo["id"]}], montage=montage)
    assert len(saved["montage"]["sounds"]) == 3
    await client.post(f"/v1/drafts/{draft_id}/publish", json={"key": "cle-montage-sons"}, headers=ana)
    await _tick(database, settings)
    final = (await client.get(f"/v1/drafts/{draft_id}", headers=ana)).json()
    assert final["state"] == "publie", final["failure"]
    work = (await client.get(f"/v1/contents/{final['content_id']}", headers=ana)).json()
    assert work["media"]["kind"] == "video" and 3.6 < work["media"]["duration"] < 4.5


async def test_a_montage_refuses_someone_elses_sound(client: AsyncClient, sign_up: SignUp, tmp_path: Path) -> None:
    ana = await sign_up("ana")
    bob = await sign_up("bob")
    theirs = await _send(client, bob, b"\x00\x00\x00\x18ftypM4A " + bytes(2000), "audio/mp4")
    photo = await _send(client, ana, _jpeg(), "image/jpeg")
    draft_id = str(uuid.uuid4())
    await _save(
        client,
        ana,
        draft_id,
        media=[{"upload_id": photo["id"]}],
        montage={"clips": [{"upload_id": photo["id"]}], "sounds": [{"upload_id": theirs["id"]}]},
    )
    refused = await client.post(f"/v1/drafts/{draft_id}/publish", json={"key": "cle-montage-3"}, headers=ana)
    assert refused.status_code in (403, 404, 422), refused.text


async def test_a_sound_still_uploading_does_not_lock_the_drafts(client: AsyncClient, sign_up: SignUp) -> None:
    """Un son de montage dont l'envoi n'est pas fini : le brouillon et la liste s'ouvrent quand même, sans lui."""
    ana = await sign_up("ana")
    photo = await _send(client, ana, _jpeg(), "image/jpeg")
    tune = await _send(client, ana, b"\x00\x00\x00\x18ftypM4A " + bytes(2000), "audio/mp4", finish=False)
    draft_id = str(uuid.uuid4())
    saved = await _save(
        client,
        ana,
        draft_id,
        media=[{"upload_id": photo["id"]}],
        montage={"clips": [{"upload_id": photo["id"]}], "sounds": [{"upload_id": tune["id"]}]},
    )
    assert len(saved["montage"]["sounds"]) == 1 and saved["sound_files"] == []
    listed = await client.get("/v1/me/drafts", headers=ana)
    assert listed.status_code == 200 and [d["id"] for d in listed.json()] == [draft_id]

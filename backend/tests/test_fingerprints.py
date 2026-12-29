"""Reconnaître une œuvre transformée (son, image) : le moteur seul, puis la comparaison d'un fichier suspect au fil des
versions d'un projet. Tout est de synthèse : des notes et des formes générées ici, jamais un vrai son ni une vraie
photo."""

import hashlib
import io
import subprocess
import wave
from pathlib import Path

import cv2
import imageio_ffmpeg  # type: ignore[import-untyped]
import numpy as np
from httpx import AsyncClient

from app.modules.fingerprints import engine
from tests.conftest import SignUp
from tests.test_atelier import _team, _upload, sign_up  # noqa: F401 (la fixture : comptes au profil pro activé)

RATE = 22050


def _music(seconds: float, seed: int) -> np.ndarray:
    """Une musique de synthèse : des accords qui changent toutes les 0,4 s, avec harmoniques et frappes."""
    rng = np.random.default_rng(seed)
    out = np.zeros(int(seconds * RATE), np.float32)
    step = int(0.4 * RATE)
    t = np.arange(step) / RATE
    envelope = np.exp(-3 * t)
    for start in range(0, len(out) - step, step):
        chord = np.zeros(step, np.float32)
        for base in rng.choice(np.arange(48, 84), size=3, replace=False):
            freq = 440 * 2 ** ((base - 69) / 12)
            for harmonic, gain in ((1, 1.0), (2, 0.5), (3, 0.25)):
                chord += gain * np.sin(2 * np.pi * freq * harmonic * t)
        click = rng.normal(0, 1, step) * np.exp(-60 * t)
        out[start : start + step] += (0.15 * chord * envelope + 0.2 * click).astype(np.float32)
    return out / max(1e-6, float(np.abs(out).max())) * 0.8


def _wav(samples: np.ndarray) -> bytes:
    buffer = io.BytesIO()
    with wave.open(buffer, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(RATE)
        w.writeframes((samples * 32767).astype(np.int16).tobytes())
    return buffer.getvalue()


def _ffmpeg(source: Path, target: Path, *args: str) -> Path:
    subprocess.run(
        [imageio_ffmpeg.get_ffmpeg_exe(), "-loglevel", "error", "-y", "-i", str(source), *args, str(target)], check=True
    )
    return target


def _picture(seed: int) -> np.ndarray:
    """Une image de synthèse : des formes, des traits et du texte, assez riche en détails."""
    rng = np.random.default_rng(seed)
    image = np.full((720, 960, 3), 235, np.uint8)
    for _ in range(60):
        color = tuple(int(c) for c in rng.integers(0, 255, 3))
        x, y = (int(v) for v in rng.integers(0, 900, 2))
        kind = rng.integers(0, 3)
        if kind == 0:
            cv2.circle(image, (x, y % 700), int(rng.integers(8, 60)), color, -1)
        elif kind == 1:
            cv2.rectangle(
                image, (x, y % 700), (x + int(rng.integers(10, 120)), y % 700 + int(rng.integers(10, 90))), color, 3
            )
        else:
            # Pas de texte : deux images qui portent le même mot (un logo, une signature) se ressemblent vraiment.
            points = rng.integers(0, 900, (5, 2)).astype(np.int32) % np.array([900, 700], np.int32)
            cv2.polylines(image, [points], True, color, 2)
    return image


def test_sound_found_in_an_excerpt_a_tempo_change_and_a_mix(tmp_path: Path) -> None:
    original = tmp_path / "original.wav"
    original.write_bytes(_wav(_music(40, seed=1)))
    table = engine.SoundTable()
    table.add("v1", *engine.landmarks(engine.decode(original)))

    excerpt = _ffmpeg(original, tmp_path / "extrait.mp3", "-ss", "12", "-t", "8", "-b:a", "96k")
    hit = engine.search_sound(table, excerpt)
    assert hit is not None and hit.found and hit.ref == "v1" and hit.variant == ""
    assert abs(hit.work_at - 12) < 1.0  # le passage repris commence à 12 s dans l'œuvre

    faster = _ffmpeg(original, tmp_path / "accelere.mp3", "-ss", "5", "-t", "15", "-af", "atempo=1.06")
    hit = engine.search_sound(table, faster)
    assert hit is not None and hit.found and hit.variant == "tempo"

    other = tmp_path / "autre.wav"
    other.write_bytes(_wav(_music(20, seed=2)))
    mixed = tmp_path / "mix.mp3"
    subprocess.run(
        [
            imageio_ffmpeg.get_ffmpeg_exe(),
            "-loglevel",
            "error",
            "-y",
            "-ss",
            "20",
            "-t",
            "12",
            "-i",
            str(original),
            "-i",
            str(other),
            "-filter_complex",
            "[0:a]volume=0.7[a];[a][1:a]amix=inputs=2:normalize=0",
            "-t",
            "12",
            str(mixed),
        ],
        check=True,
    )
    hit = engine.search_sound(table, mixed)
    assert hit is not None and hit.found and hit.ref == "v1"

    stranger = tmp_path / "etranger.wav"
    stranger.write_bytes(_wav(_music(20, seed=3)))
    hit = engine.search_sound(table, stranger)
    assert hit is None or not hit.found


def _described(picture: np.ndarray, at: float = 0.0) -> engine.ImageRef:
    found = engine.describe("v1", picture, at=at)
    assert found is not None
    return found


def _hit(table: engine.ImageTable, picture: np.ndarray) -> engine.ImageHit:
    hit = table.search(picture)
    assert hit is not None
    return hit


def test_image_found_cropped_mirrored_and_in_a_collage() -> None:
    original = _picture(1)
    table = engine.ImageTable([_described(original)])

    cropped = cv2.resize(original[100:600, 150:800], None, fx=0.6, fy=0.6)
    assert _hit(table, cropped).found

    mirrored = _hit(table, cv2.flip(original, 1))
    assert mirrored.found and mirrored.mirrored

    board = np.full((1200, 1200, 3), 250, np.uint8)
    board[40:400, 40:520] = cv2.resize(original, (480, 360))
    board[640:1000, 640:1120] = cv2.resize(_picture(7), (480, 360))
    assert _hit(table, board).found

    hit = table.search(_picture(9))
    assert hit is None or not hit.found


def test_packing_keeps_the_fingerprint() -> None:
    refs = [_described(_picture(1)), _described(_picture(2), at=2.0)]
    back = engine.unpack_images("v1", engine.pack_images(refs))
    assert [r.at for r in back] == [0.0, 2.0]
    assert all(np.array_equal(a.descriptors, b.descriptors) for a, b in zip(refs, back, strict=True))


async def _upload_bytes(client: AsyncClient, who: dict[str, str], data: bytes, mime: str) -> str:
    started = await client.post(
        "/v1/uploads", json={"mime": mime, "size": len(data), "sha256": hashlib.sha256(data).hexdigest()}, headers=who
    )
    assert started.status_code == 201, started.text
    upload = started.json()
    await client.put(
        f"/v1/uploads/{upload['id']}/chunk",
        params={"offset": 0},
        content=data,
        headers={**who, "Content-Type": "application/octet-stream"},
    )
    done = await client.post(f"/v1/uploads/{upload['id']}/complete", headers=who)
    assert done.json()["state"] == "pret", done.text
    return str(upload["id"])


async def test_compare_a_suspect_file_with_the_versions(
    client: AsyncClient,
    sign_up: SignUp,  # noqa: F811 (la fixture de test_atelier : profil pro activé)
    tmp_path: Path,
) -> None:
    lina, nora, sami = await sign_up("lina"), await sign_up("nora"), await sign_up("sami")
    project = await _team(client, lina, nora, "nora")
    versions = f"/v1/projects/{project}/versions"
    compare = f"/v1/projects/{project}/protection/compare"

    song = _wav(_music(30, seed=4))
    deposited = await client.post(
        versions, json={"upload_id": await _upload(client, nora, song), "label": "Prod"}, headers=nora
    )
    assert deposited.status_code == 201, deposited.text

    # Le même fichier : reconnu à l'octet près.
    same = await client.post(compare, json={"upload_id": await _upload(client, lina, song)}, headers=lina)
    assert same.json()["how"] == "exact" and same.json()["version_number"] == 1

    # Un extrait réencodé : reconnu par son son, au bon endroit.
    source = tmp_path / "song.wav"
    source.write_bytes(song)
    excerpt = _ffmpeg(source, tmp_path / "extrait.wav", "-ss", "9", "-t", "7", "-af", "volume=-6dB")
    found = (
        await client.post(compare, json={"upload_id": await _upload(client, lina, excerpt.read_bytes())}, headers=lina)
    ).json()
    assert found["how"] == "sound" and found["version_number"] == 1 and found["label"] == "Prod"
    assert abs(found["version_at"] - 9) < 1.0 and found["variant"] == "none"

    # Autre chose : rien.
    stranger = await client.post(
        compare, json={"upload_id": await _upload(client, lina, _wav(_music(15, seed=5)))}, headers=lina
    )
    assert stranger.json()["how"] == "none" and stranger.json()["version_number"] == 0

    # Une version image, puis une capture recadrée de cette image.
    picture = cv2.imencode(".jpg", _picture(3), [cv2.IMWRITE_JPEG_QUALITY, 92])[1].tobytes()
    image_upload = await _upload_bytes(client, nora, picture, "image/jpeg")
    assert (
        await client.post(versions, json={"upload_id": image_upload, "label": "Pochette"}, headers=nora)
    ).status_code == 201
    shot = cv2.imencode(".jpg", cv2.resize(_picture(3)[80:640, 100:880], None, fx=0.5, fy=0.5))[1].tobytes()
    seen = (
        await client.post(
            compare, json={"upload_id": await _upload_bytes(client, lina, shot, "image/jpeg")}, headers=lina
        )
    ).json()
    assert seen["how"] == "image" and seen["label"] == "Pochette"

    # Hors de l'équipe, l'atelier n'existe pas.
    outsider = await _upload(client, sami, song)
    assert (await client.post(compare, json={"upload_id": outsider}, headers=sami)).status_code == 404

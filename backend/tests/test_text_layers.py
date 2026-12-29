"""Les textes écrits par-dessus une photo ou une vidéo : incrustés au rendu, comme les retouches."""

import subprocess
from pathlib import Path

import imageio_ffmpeg  # type: ignore[import-untyped]
import pytest
from PIL import Image
from pydantic import ValidationError

from app.modules.media.render import probe_video, render_image, render_video, text_overlay
from app.modules.media.schemas import MediaEdit, TextLayer
from tests.conftest import pixel


def _photo(path: Path, color: tuple[int, int, int] = (30, 60, 90)) -> Path:
    Image.new("RGB", (800, 1000), color).save(path, "JPEG")
    return path


def test_overlay_puts_the_text_where_it_was_placed() -> None:
    layer = text_overlay(400, 500, [TextLayer(text="Premier jour", x=0.5, y=0.2, size=0.1)])
    alpha = layer.getchannel("A")
    box = alpha.getbbox()
    assert box is not None
    left, top, right, bottom = box
    assert top < 150 and bottom < 200  # en haut, là où il a été posé
    assert left > 20 and right < 380


def test_banner_draws_its_background_and_readable_ink() -> None:
    layer = text_overlay(400, 400, [TextLayer(text="Ouvert", style="bandeau", color="#FFFFFF", size=0.1)])
    colors = {c for _, c in layer.getcolors(400 * 400) or [] if isinstance(c, tuple)}
    assert (255, 255, 255, 255) in colors  # le fond du bandeau
    assert any(c[3] == 255 and c[0] < 60 for c in colors)  # l'encre noire, lisible sur le blanc


def test_photo_is_published_with_its_text(tmp_path: Path) -> None:
    source = _photo(tmp_path / "photo.jpg")
    plain, written = tmp_path / "plain.webp", tmp_path / "written.webp"
    render_image(source, plain, MediaEdit(), "original")
    render_image(source, written, MediaEdit(texts=[TextLayer(text="Bonjour", color="#F2E8DC")]), "original")
    with Image.open(plain) as a, Image.open(written) as b:
        assert a.size == b.size
        assert a.convert("RGB").tobytes() != b.convert("RGB").tobytes()


async def test_video_is_published_with_its_text(tmp_path: Path) -> None:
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
            "color=c=black:duration=2:size=320x240:rate=15",
            "-pix_fmt",
            "yuv420p",
            str(clip),
        ],
        check=True,
    )
    out = tmp_path / "out.mp4"
    edit = MediaEdit(texts=[TextLayer(text="Nuit", style="bandeau", color="#FFFFFF", size=0.2)])
    facts = await render_video(clip, out, edit, "original")
    assert (facts.width, facts.height) == (320, 240)
    frame = tmp_path / "frame.png"
    subprocess.run(
        [
            imageio_ffmpeg.get_ffmpeg_exe(),
            "-hide_banner",
            "-loglevel",
            "error",
            "-i",
            str(out),
            "-frames:v",
            "1",
            str(frame),
        ],
        check=True,
    )
    with Image.open(frame) as image:
        assert pixel(image.convert("RGB"), (160, 120))[0] > 200  # le bandeau blanc, au centre d'une vidéo noire
    assert not list(tmp_path.glob("out.texte*.png"))  # les calques provisoires sont effacés


def test_a_text_must_say_something_and_use_a_real_color() -> None:
    with pytest.raises(ValidationError):
        TextLayer(text="")
    with pytest.raises(ValidationError):
        TextLayer(text="Salut", color="blanc")


async def test_probe_still_reads_a_published_video(tmp_path: Path) -> None:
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
            "color=c=gray:duration=1:size=160x120:rate=10",
            "-pix_fmt",
            "yuv420p",
            str(clip),
        ],
        check=True,
    )
    out = tmp_path / "out.mp4"
    await render_video(clip, out, MediaEdit(texts=[TextLayer(text="Un")]), "original")
    assert (await probe_video(out)).duration > 0.5


async def test_a_text_on_a_video_can_last_only_a_while(tmp_path: Path) -> None:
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
            "color=c=black:duration=3:size=320x240:rate=15",
            "-pix_fmt",
            "yuv420p",
            str(clip),
        ],
        check=True,
    )
    out = tmp_path / "out.mp4"
    edit = MediaEdit(texts=[TextLayer(text="Bref", style="bandeau", color="#FFFFFF", size=0.2, start=1, end=2)])
    await render_video(clip, out, edit, "original")

    def centre(at: float) -> int:
        frame = tmp_path / f"f{at}.png"
        subprocess.run(
            [
                imageio_ffmpeg.get_ffmpeg_exe(),
                "-hide_banner",
                "-loglevel",
                "error",
                "-ss",
                str(at),
                "-i",
                str(out),
                "-frames:v",
                "1",
                str(frame),
            ],
            check=True,
        )
        with Image.open(frame) as image:
            return int(pixel(image.convert("RGB"), (160, 120))[0])

    assert centre(0.5) < 60 and centre(1.5) > 200 and centre(2.5) < 60


def test_a_photo_keeps_only_its_lasting_texts_in_the_image(tmp_path: Path) -> None:
    source = _photo(tmp_path / "photo.jpg")
    plain, timed = tmp_path / "plain.webp", tmp_path / "timed.webp"
    render_image(source, plain, MediaEdit(), "original")
    render_image(source, timed, MediaEdit(texts=[TextLayer(text="Plus tard", start=2, end=4)]), "original")
    with Image.open(plain) as a, Image.open(timed) as b:
        assert a.convert("RGB").tobytes() == b.convert("RGB").tobytes()  # l'app le dessinera, au bon moment

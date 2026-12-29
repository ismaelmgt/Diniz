"""Le montage : plusieurs prises en une seule vidéo verticale, avec ce qui passe par-dessus, les textes et un son."""

import subprocess
from pathlib import Path

import imageio_ffmpeg  # type: ignore[import-untyped]
import pytest
from PIL import Image
from pydantic import ValidationError

from app.modules.media.montage import ClipSource, LayerSource, SoundSource, render_montage
from app.modules.media.schemas import MediaEdit, MediaKind, Montage, MontageClip, MontageLayer, MontageText
from tests.conftest import pixel

FFMPEG = imageio_ffmpeg.get_ffmpeg_exe()


def _lavfi(destination: Path, video: str, audio: str | None = None) -> Path:
    args = [FFMPEG, "-hide_banner", "-loglevel", "error", "-f", "lavfi", "-i", video]
    if audio:
        args += ["-f", "lavfi", "-i", audio, "-shortest"]
    subprocess.run([*args, "-pix_fmt", "yuv420p", str(destination)], check=True)
    return destination


def _frame(video: Path, at: float, destination: Path) -> Image.Image:
    subprocess.run(
        [
            FFMPEG,
            "-hide_banner",
            "-loglevel",
            "error",
            "-ss",
            f"{at}",
            "-i",
            str(video),
            "-frames:v",
            "1",
            str(destination),
        ],
        check=True,
    )
    return Image.open(destination).convert("RGB")


async def test_clips_are_put_end_to_end_in_a_vertical_video(tmp_path: Path) -> None:
    wide = _lavfi(
        tmp_path / "large.mp4", "color=c=red:duration=3:size=320x180:rate=25", "sine=frequency=440:duration=3"
    )
    photo = tmp_path / "photo.jpg"
    Image.new("RGB", (600, 800), (0, 0, 200)).save(photo, "JPEG")
    out = tmp_path / "montage.mp4"
    facts = await render_montage(
        [
            ClipSource(wide, MediaKind.VIDEO, MediaEdit(trim_start=0.5, trim_end=2.5, fade_in=0.5, fade_out=0.5), 3),
            ClipSource(photo, MediaKind.IMAGE, MediaEdit(), 2),
        ],
        [],
        [],
        [],
        out,
    )
    assert (facts.width, facts.height) == (1080, 1920)
    assert 3.7 < facts.duration < 4.4  # deux secondes de vidéo, puis deux de photo
    assert facts.has_audio
    first = _frame(out, 0.5, tmp_path / "a.png")
    assert pixel(first, (540, 960))[0] > 180  # la vidéo rouge, entière au milieu
    assert pixel(first, (540, 40))[0] > 150  # sur sa couleur dominante, pas sur du noir
    second = _frame(out, 3.2, tmp_path / "b.png")
    assert pixel(second, (540, 960))[2] > 150  # puis la photo bleue
    assert not (tmp_path / "montage.montage").exists()  # le dossier de travail est effacé


async def test_layers_texts_and_sound_appear_at_their_moment(tmp_path: Path) -> None:
    clip = _lavfi(tmp_path / "noir.mp4", "color=c=black:duration=4:size=360x640:rate=25")
    sticker = tmp_path / "dessus.png"
    Image.new("RGB", (200, 200), (0, 255, 0)).save(sticker)
    sound = tmp_path / "son.m4a"
    subprocess.run(
        [
            FFMPEG,
            "-hide_banner",
            "-loglevel",
            "error",
            "-f",
            "lavfi",
            "-i",
            "sine=frequency=330:duration=5",
            str(sound),
        ],
        check=True,
    )
    out = tmp_path / "montage.mp4"
    layer = MontageLayer(upload_id="00000000-0000-0000-0000-000000000001", start=1, end=2.5, x=0.5, y=0.25, width=0.5)
    text = MontageText(text="Bandeau", style="bandeau", color="#FFFFFF", x=0.5, y=0.75, size=0.1, start=2, end=3.5)
    # Un second texte, plus tôt et ailleurs : plusieurs éléments à des moments différents ne bloquent pas l'assemblage.
    early = MontageText(text="Titre", color="#FF0000", x=0.5, y=0.1, size=0.08, start=0.2, end=1.2)
    facts = await render_montage(
        [ClipSource(clip, MediaKind.VIDEO, MediaEdit(), 3)],
        [LayerSource(sticker, MediaKind.IMAGE, layer)],
        [text, early],
        [SoundSource(sound, 0.5, volume=80, fade_in=1.0, fade_out=1.5)],
        out,
    )
    assert (facts.width, facts.height) == (1080, 1920) and facts.has_audio
    before = _frame(out, 0.5, tmp_path / "t0.png")
    assert pixel(before, (540, 480))[1] < 60  # rien encore par-dessus
    during = _frame(out, 1.5, tmp_path / "t1.png")
    assert pixel(during, (540, 480))[1] > 200  # l'élément vert, en haut
    assert pixel(during, (540, 1440))[0] < 60  # le texte n'est pas encore là
    later = _frame(out, 3.0, tmp_path / "t2.png")
    assert pixel(later, (540, 480))[1] < 60  # l'élément est parti
    assert pixel(later, (400, 1440))[0] > 200  # le bandeau blanc, en bas


def test_a_montage_needs_a_clip_and_coherent_moments() -> None:
    assert Montage().clips == []  # sans prise : pas de montage
    with pytest.raises(ValidationError):
        MontageText(text="Trop court", start=2, end=2.1)
    montage = Montage(clips=[MontageClip(upload_id="00000000-0000-0000-0000-000000000002")])
    assert len(montage.upload_ids()) == 1


async def test_sound_pieces_cut_from_one_file_and_a_turned_layer(tmp_path: Path) -> None:
    clip = _lavfi(tmp_path / "noir.mp4", "color=c=black:duration=4:size=360x640:rate=25")
    sound = tmp_path / "son.m4a"
    subprocess.run(
        [
            FFMPEG,
            "-hide_banner",
            "-loglevel",
            "error",
            "-f",
            "lavfi",
            "-i",
            "sine=frequency=330:duration=6",
            str(sound),
        ],
        check=True,
    )
    sticker = tmp_path / "dessus.png"
    Image.new("RGB", (400, 100), (0, 255, 0)).save(sticker)
    # Tourné d'un quart de tour : la bande verte, couchée, devient debout.
    layer = MontageLayer(
        upload_id="00000000-0000-0000-0000-000000000001", start=0, end=3, x=0.5, y=0.5, width=0.5, rotation=90
    )
    out = tmp_path / "montage.mp4"
    # Un son coupé aux ciseaux : deux morceaux du même fichier, avec un trou entre eux, et une seconde piste.
    facts = await render_montage(
        [ClipSource(clip, MediaKind.VIDEO, MediaEdit(), 3)],
        [LayerSource(sticker, MediaKind.IMAGE, layer)],
        [],
        [
            SoundSource(sound, 0, offset=0, length=1),
            SoundSource(sound, 2, offset=3, length=1.5, volume=60, fade_out=0.5),
            SoundSource(sound, 1, offset=1, volume=40),
        ],
        out,
    )
    assert facts.has_audio and 3.7 < facts.duration < 4.4
    frame = _frame(out, 1.0, tmp_path / "r.png")
    assert pixel(frame, (540, 960 - 200))[1] > 200  # debout : du vert au-dessus du centre
    assert pixel(frame, (540 - 200, 960))[1] < 60  # et plus rien sur le côté


def test_text_fonts_and_alignment_are_drawn() -> None:
    from app.modules.media.render import TEXT_FONTS, text_overlay
    from app.modules.media.schemas import TextLayer

    for key in TEXT_FONTS:
        layer = text_overlay(400, 400, [TextLayer(text="Aa\nBonjour", font=key, align="left", size=0.1)])
        assert layer.getbbox() is not None  # chaque police dessine quelque chose
    assert TextLayer(text="x", style="titre").font_key == "titre"
    assert TextLayer(text="x", style="bandeau").font_key == "simple"
    assert TextLayer(text="x", style="bandeau", font="affiche").font_key == "affiche"
    montage = Montage(
        clips=[MontageClip(upload_id="00000000-0000-0000-0000-000000000002")],
        sounds=[{"upload_id": "00000000-0000-0000-0000-000000000003", "start": 1, "offset": 2, "length": 3}],
    )
    assert len(montage.sound_upload_ids()) == 1 and montage.upload_ids().isdisjoint(montage.sound_upload_ids())


async def test_a_video_laid_over_shorter_than_the_montage(tmp_path: Path) -> None:
    clip = _lavfi(
        tmp_path / "noir.mp4", "color=c=black:duration=5:size=360x640:rate=25", "sine=frequency=220:duration=5"
    )
    # Une vidéo large, avec son son, posée de 1 s à 2,5 s : l'assemblage continue après elle (il se figeait).
    over = _lavfi(
        tmp_path / "dessus.mp4", "color=c=0x00FF00:duration=4:size=1280x720:rate=30", "sine=frequency=880:duration=4"
    )
    layer = MontageLayer(
        upload_id="00000000-0000-0000-0000-000000000001",
        start=1,
        end=2.5,
        x=0.5,
        y=0.3,
        width=0.6,
        edit=MediaEdit(trim_start=0.5),
    )
    out = tmp_path / "montage.mp4"
    facts = await render_montage(
        [ClipSource(clip, MediaKind.VIDEO, MediaEdit(), 3)], [LayerSource(over, MediaKind.VIDEO, layer)], [], [], out
    )
    assert 4.6 < facts.duration < 5.4
    assert pixel(_frame(out, 1.8, tmp_path / "pendant.png"), (540, 576))[1] > 150  # la vidéo verte, en haut
    assert pixel(_frame(out, 4.0, tmp_path / "apres.png"), (540, 576))[1] < 60  # partie, le montage continue

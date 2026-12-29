"""Le mixeur des pistes Son : le volume et le muet d'une piste, et la musique qui baisse sous la voix."""

import re
import subprocess
from pathlib import Path

import imageio_ffmpeg  # type: ignore[import-untyped]
import pytest
from pydantic import ValidationError

from app.modules.media.montage import SoundSource, _mix, _place_sounds, render_sound_mix
from app.modules.media.schemas import SOUND_LANES, Montage, MontageSound, SoundLane

FFMPEG = imageio_ffmpeg.get_ffmpeg_exe()


def _tone(destination: Path, frequency: int, seconds: float) -> Path:
    subprocess.run(
        [
            FFMPEG,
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
    return destination


def _level(path: Path, start: float, end: float, frequency: int) -> float:
    """Le niveau (dB) d'une seule fréquence entre deux instants : la musique, sans la voix."""
    report = subprocess.run(
        [
            FFMPEG,
            "-hide_banner",
            "-i",
            str(path),
            "-af",
            f"atrim={start}:{end},bandpass=f={frequency}:width_type=h:w=40,astats=metadata=0",
            "-f",
            "null",
            "-",
        ],
        capture_output=True,
        text=True,
        check=True,
    ).stderr
    levels = [float(v) for v in re.findall(r"RMS level dB: (-?[\d.]+)", report)]
    return max(levels)


async def test_the_music_lowers_under_the_voice(tmp_path: Path) -> None:
    music = _tone(tmp_path / "musique.wav", 440, 6)
    voice = _tone(tmp_path / "voix.wav", 1200, 2)
    out = tmp_path / "melange.m4a"
    # La voix parle de 2 à 4 s ; la musique, sur une piste qui baisse sous les autres, joue tout du long.
    await render_sound_mix([SoundSource(music, 0, ducked=True), SoundSource(voice, 2)], 6, out)
    alone, under = _level(out, 0.6, 1.6, 440), _level(out, 2.6, 3.6, 440)
    assert alone - under > 6, (alone, under)

    # Sans « baisse sous la voix », la musique garde son niveau.
    flat = tmp_path / "plat.m4a"
    await render_sound_mix([SoundSource(music, 0), SoundSource(voice, 2)], 6, flat)
    assert abs(_level(flat, 0.6, 1.6, 440) - _level(flat, 2.6, 3.6, 440)) < 1.5


async def test_the_video_sound_can_lower_under_the_tracks(tmp_path: Path) -> None:
    """« Baisse » sur le son de la vidéo : il s'efface quand une piste Son joue, et la sortie dure toute la vidéo."""
    video = _tone(tmp_path / "prises.wav", 440, 6)
    voice = _tone(tmp_path / "voix.wav", 1200, 2)
    out = tmp_path / "film.m4a"
    args = ["-y", "-i", str(video)]
    graph: list[str] = []
    mixed = await _place_sounds([SoundSource(voice, 2)], 6, 1, args, graph)
    _mix("[0:a]", mixed, graph, "[a]", base_ducked=True)
    command = [FFMPEG, "-hide_banner", "-loglevel", "error", *args, "-filter_complex", ";".join(graph)]
    subprocess.run([*command, "-map", "[a]", str(out)], check=True)
    alone, under = _level(out, 0.6, 1.6, 440), _level(out, 2.6, 3.6, 440)
    assert alone - under > 6, (alone, under)
    assert _level(out, 5, 5.8, 440) > alone - 3  # elle revient après la voix, jusqu'au bout


def test_the_video_sound_has_its_mixer_line() -> None:
    assert Montage().clip_lane == SoundLane()
    assert Montage(clip_lane=SoundLane(volume=30, ducked=True)).clip_lane.volume == 30


def test_lanes_have_defaults_and_bounds() -> None:
    piece = {"upload_id": "0b9e8a52-2a83-4a4f-9a1c-6f1b0f0f6c11", "start": 0, "length": 3}
    montage = Montage(sounds=[MontageSound(**piece, lane=2)], lanes=[SoundLane(), SoundLane(volume=40, muted=True)])
    # Une piste que le mixeur n'a pas réglée : 100 %, entendue, ne baisse pas.
    assert montage.lane(2) == SoundLane() and montage.lane(1).volume == 40 and montage.lane(1).muted
    with pytest.raises(ValidationError):
        MontageSound(**piece, lane=SOUND_LANES)
    with pytest.raises(ValidationError):
        Montage(lanes=[SoundLane()] * (SOUND_LANES + 1))
    with pytest.raises(ValidationError):
        SoundLane(volume=120)

"""Les versions plus légères d'un média publié, pour les réseaux lents ou chers (Paramètres, Lecture et données).

Photo : « eco » (720 px) et « standard » (1 080 px), à côté de la version d'affichage (1 600 px, « haute »).
Vidéo : « eco » (640 px de grand côté) et « standard » (854 px), en MP4 lisibles seuls, plus un flux HLS adaptatif
qui réunit ces deux paliers et un troisième à la taille publiée (1 080 px au plus). Chaque palier HLS tient dans un
seul fichier MP4 fragmenté, que la liste de lecture découpe par plages d'octets : le MP4 « eco » que l'app lit seul
est le même fichier que le palier « eco » du flux, rien n'est stocké deux fois.
"""

import re
from collections.abc import Callable
from dataclasses import dataclass
from pathlib import Path

from PIL import Image, ImageOps

from app.modules.media.render import VideoFacts
from app.modules.media.render import _run as run_ffmpeg

# Le chemin d'un fichier d'après sa clé (celui du stockage des médias).
PathOf = Callable[[str], Path]


class RenditionFailed(RuntimeError):  # noqa: N818 (jamais montrée : pas un message à traduire)
    """Une version légère impossible : notée et journalisée, jamais montrée (l'original reste servi)."""


@dataclass(frozen=True)
class ImageRung:
    name: str
    max_side: int
    quality: int


IMAGE_RUNGS = (ImageRung("eco", 720, 70), ImageRung("standard", 1080, 78))


@dataclass(frozen=True)
class VideoRung:
    """Un palier vidéo : son grand côté, sa qualité visée (CRF) bornée par un débit, et le débit du son."""

    name: str
    long_side: int
    crf: int
    maxrate: str
    bufsize: str
    audio: str


VIDEO_RUNGS = (
    VideoRung("eco", 640, 27, "600k", "1200k", "64k"),
    VideoRung("standard", 854, 25, "1200k", "2400k", "96k"),
    VideoRung("full", 1080, 23, "2500k", "5000k", "128k"),
)
# Le flux commence par le palier du milieu : assez net pour démarrer, assez léger pour démarrer vite.
STREAM_ORDER = ("standard", "eco", "full")
# Une image clé toutes les deux secondes, au même instant dans chaque palier : le lecteur change de palier entre deux.
SEGMENT_SECONDS = 4
KEYFRAME_SECONDS = 2


def make_image_renditions(source: Path, path_of: PathOf, stem: str) -> dict[str, str]:
    """Écrit les photos « eco » et « standard » (plus petites que la source seulement) ; rend leurs clés."""
    keys: dict[str, str] = {}
    with Image.open(source) as original:
        side = max(original.size)
        # Réduite au plus grand palier avant d'être tournée et convertie : jamais décodée en entier.
        largest = max(rung.max_side for rung in IMAGE_RUNGS)
        original.thumbnail((largest, largest), Image.Resampling.LANCZOS)
        upright = ImageOps.exif_transpose(original)
        image = upright.convert("RGBA" if upright.mode in ("RGBA", "LA", "P") else "RGB")
        for rung in IMAGE_RUNGS:
            if side <= rung.max_side and keys:
                break
            copy = image.copy()
            copy.thumbnail((rung.max_side, rung.max_side), Image.Resampling.LANCZOS)
            key = f"{stem}.{rung.name}.webp"
            copy.save(path_of(key), "WEBP", quality=rung.quality, method=4)
            keys[rung.name] = key
    return keys


def rung_size(facts: VideoFacts, long_side: int) -> tuple[int, int]:
    """La taille d'un palier : la vidéo réduite à ce grand côté (jamais agrandie), en nombres pairs."""
    width, height = facts.width, facts.height
    if max(width, height) > long_side:
        if width >= height:
            width, height = long_side, round(height * long_side / width)
        else:
            width, height = round(width * long_side / height), long_side
    return max(width - width % 2, 2), max(height - height % 2, 2)


def video_rungs(facts: VideoFacts) -> list[VideoRung]:
    """Les paliers utiles : ceux plus petits que la vidéo, et toujours le premier (moins lourd, même à sa taille)."""
    longest = max(facts.width, facts.height)
    kept = [rung for rung in VIDEO_RUNGS if rung.long_side < longest * 0.95]
    if not kept:
        kept = [VIDEO_RUNGS[0]]
    elif kept[-1] is not VIDEO_RUNGS[-1]:
        # Le palier du haut du flux : la vidéo à sa taille, pour qu'un bon réseau la voie aussi nette que publiée.
        top = next(rung for rung in VIDEO_RUNGS if rung.long_side >= longest * 0.95)
        kept.append(top)
    return kept


async def make_video_renditions(source: Path, facts: VideoFacts, path_of: PathOf, stem: str) -> dict[str, str]:
    """Écrit chaque palier (MP4 fragmenté et sa liste de lecture), puis la liste maîtresse du flux adaptatif.

    Rend les clés : « eco » et « standard » (MP4 lisibles seuls, s'ils existent), « stream » (liste maîtresse) et
    « files » (tous les fichiers écrits, séparés par des espaces, pour les effacer avec le média)."""
    written: list[str] = []
    variants: dict[str, str] = {}
    try:
        for rung in video_rungs(facts):
            width, height = rung_size(facts, rung.long_side)
            segments, playlist = f"{stem}.{rung.name}.mp4", f"{stem}.{rung.name}.m3u8"
            master = f"{stem}.{rung.name}.master.m3u8"
            args = ["-y", "-i", str(source), "-map", "0:v:0", "-map", "0:a:0?"]
            args += ["-vf", f"scale={width}:{height},setsar=1", "-pix_fmt", "yuv420p"]
            args += ["-c:v", "libx264", "-preset", "veryfast", "-profile:v", "high", "-crf", str(rung.crf)]
            args += ["-maxrate", rung.maxrate, "-bufsize", rung.bufsize]
            args += ["-force_key_frames", f"expr:gte(t,n_forced*{KEYFRAME_SECONDS})", "-sc_threshold", "0"]
            args += ["-c:a", "aac", "-b:a", rung.audio, "-ac", "2"]
            args += ["-f", "hls", "-hls_time", str(SEGMENT_SECONDS), "-hls_playlist_type", "vod"]
            args += ["-hls_segment_type", "fmp4", "-hls_flags", "single_file+independent_segments"]
            args += ["-hls_segment_filename", str(path_of(segments)), "-master_pl_name", master]
            args.append(str(path_of(playlist)))
            written += [segments, playlist, master]
            code, report = await run_ffmpeg(*args)
            if code != 0 or not path_of(segments).exists() or not path_of(master).exists():
                raise RenditionFailed(f"Le palier {rung.name} n'a pas pu être préparé.") from RuntimeError(
                    report[-400:]
                )
            variants[rung.name] = _stream_entry(path_of(master).read_text(), playlist)
            path_of(master).unlink(missing_ok=True)
            written.remove(master)
        stream = f"{stem}.m3u8"
        lines = ["#EXTM3U", "#EXT-X-VERSION:7", "#EXT-X-INDEPENDENT-SEGMENTS"]
        lines += [variants[name] for name in STREAM_ORDER if name in variants]
        path_of(stream).write_text("\n".join(lines) + "\n")
        written.append(stream)
    except BaseException:
        for key in written:
            path_of(key).unlink(missing_ok=True)
        raise
    keys: dict[str, str] = {name: f"{stem}.{name}.mp4" for name in ("eco", "standard") if name in variants}
    keys["stream"] = stream
    keys["files"] = " ".join(written)
    return keys


def _stream_entry(master: str, playlist: str) -> str:
    """La ligne « #EXT-X-STREAM-INF » d'un palier (débit, taille, codecs écrits par FFmpeg), suivie de sa liste."""
    found = re.search(r"^#EXT-X-STREAM-INF:.*$", master, re.MULTILINE)
    if found is None:
        raise RenditionFailed("La liste de lecture d'un palier est illisible.")
    return f"{found.group(0)}\n{playlist}"

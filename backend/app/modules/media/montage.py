"""Le montage : plusieurs prises mises bout à bout en une seule vidéo verticale, avec ce qui passe par-dessus, les
textes et un son posé.

Trois temps, chacun simple à vérifier : chaque prise devient un segment au même format (1080 × 1920, 30 images par
seconde, son stéréo), les segments sont recollés sans être réencodés, puis une dernière passe pose les éléments
par-dessus, les textes et le son. Une prise qui n'est pas verticale est montrée entière, sur sa couleur dominante,
jamais recadrée d'office.
"""

import math
import shutil
from dataclasses import dataclass
from pathlib import Path

from PIL import Image

from app.modules.media.render import (
    RenderError,
    VideoFacts,
    _run,
    audio_fades,
    probe_duration,
    probe_video,
    render_image,
    text_overlay,
    video_filters,
)
from app.modules.media.schemas import MONTAGE_HEIGHT, MONTAGE_WIDTH, MediaEdit, MediaKind, MontageLayer, MontageText

FPS = 30
_SILENCE = ["-f", "lavfi", "-i", "anullsrc=r=44100:cl=stereo"]
_AUDIO_FORMAT = "aresample=44100,aformat=sample_fmts=fltp:channel_layouts=stereo"
_ENCODE = ["-c:v", "libx264", "-preset", "veryfast", "-crf", "21", "-c:a", "aac", "-b:a", "128k", "-ar", "44100"]


@dataclass
class ClipSource:
    """Une prise de la piste Vidéo, avec le fichier de son original."""

    path: Path
    kind: MediaKind
    edit: MediaEdit
    photo_duration: float


@dataclass
class LayerSource:
    """Un élément posé par-dessus, avec le fichier de son original."""

    path: Path
    kind: MediaKind
    layer: MontageLayer


@dataclass
class SoundSource:
    """Un morceau de son posé : le passage d'un fichier (`offset`, `length` ; 0 : jusqu'au bout), à `start`."""

    path: Path
    start: float
    offset: float = 0
    length: float = 0
    volume: int = 100
    fade_in: float = 0
    fade_out: float = 0
    # Il baisse de lui-même quand le reste se fait entendre (la musique sous la voix).
    ducked: bool = False


def _average_color(image: Path) -> str:
    """La couleur dominante d'une image, en 0xRRGGBB pour FFmpeg : le fond d'une prise qui n'est pas verticale."""
    with Image.open(image) as source:
        r, g, b = source.convert("RGB").resize((1, 1), Image.Resampling.BOX).getpixel((0, 0))  # type: ignore[misc]
    return f"0x{r:02X}{g:02X}{b:02X}"


def _fit(color: str) -> str:
    """Ramène une image au format du montage : entière, centrée, sur la couleur donnée."""
    w, h = MONTAGE_WIDTH, MONTAGE_HEIGHT
    return (
        f"scale={w}:{h}:force_original_aspect_ratio=decrease,"
        f"pad={w}:{h}:(ow-iw)/2:(oh-ih)/2:color={color},setsar=1,fps={FPS},format=yuv420p"
    )


async def _frame(video: Path, at: float, destination: Path) -> None:
    code, _ = await _run("-y", "-ss", f"{at:.3f}", "-i", str(video), "-frames:v", "1", str(destination))
    if code != 0 or not destination.exists():
        raise RenderError("Une prise du montage est illisible.")


async def _segment(clip: ClipSource, destination: Path, work: Path) -> float:
    """Une prise au format du montage ; rend sa durée."""
    args = ["-y"]
    if clip.kind is MediaKind.IMAGE:
        still = work / f"{destination.stem}.webp"
        render_image(clip.path, still, clip.edit, "original")
        color = _average_color(still)
        args += ["-loop", "1", "-framerate", str(FPS), "-t", f"{clip.photo_duration:.3f}", "-i", str(still)]
        args += [*_SILENCE, "-filter_complex", f"[0:v]{_fit(color)}[v];[1:a]{_AUDIO_FORMAT}[a]"]
        args += ["-map", "[v]", "-map", "[a]", "-t", f"{clip.photo_duration:.3f}"]
    else:
        facts = await probe_video(clip.path)
        edit = clip.edit
        poster = work / f"{destination.stem}.png"
        await _frame(clip.path, edit.trim_start, poster)
        color = _average_color(poster)
        if edit.trim_start:
            args += ["-ss", f"{edit.trim_start:.3f}"]
        if edit.trim_end:
            args += ["-t", f"{edit.trim_end - edit.trim_start:.3f}"]
        args += ["-i", str(clip.path), *_SILENCE]
        graph = f"[0:v:0]{video_filters(facts, edit, 'original')},{_fit(color)}[v];"
        if facts.has_audio and edit.volume > 0:
            tempo = f",atempo={edit.speed}" if edit.speed != 1 else ""
            kept = ((edit.trim_end or facts.duration) - edit.trim_start) / edit.speed
            fades = audio_fades(edit.fade_in, edit.fade_out, kept)
            graph += f"[0:a:0]volume={edit.volume / 100:.2f}{tempo},{_AUDIO_FORMAT}{fades}[a]"
        else:
            graph += f"[1:a]{_AUDIO_FORMAT}[a]"
        args += ["-filter_complex", graph, "-map", "[v]", "-map", "[a]", "-shortest"]
    args += [*_ENCODE, str(destination)]
    code, report = await _run(*args)
    if code != 0 or not destination.exists():
        raise RenderError("Une prise du montage n'a pas pu être préparée.") from RuntimeError(report[-400:])
    return (await probe_video(destination)).duration


async def render_montage(
    clips: list[ClipSource],
    layers: list[LayerSource],
    texts: list[MontageText],
    sounds: list[SoundSource],
    destination: Path,
    clips_ducked: bool = False,
) -> VideoFacts:
    """Fabrique la vidéo du montage (H.264 et AAC, 1080 × 1920) et rend ce qu'on en sait. `clips_ducked` : le son des
    prises baisse de lui-même quand une piste Son se fait entendre."""
    work = destination.with_suffix(".montage")
    work.mkdir(parents=True, exist_ok=True)
    try:
        segments: list[Path] = []
        total = 0.0
        for index, clip in enumerate(clips):
            segment = work / f"prise{index}.mp4"
            total += await _segment(clip, segment, work)
            segments.append(segment)
        listing = work / "prises.txt"
        # Les prises par leur seul nom : FFmpeg les cherche à côté de la liste, quel que soit le dossier courant.
        listing.write_text("".join(f"file '{s.name}'\n" for s in segments), encoding="utf-8")
        base = work / "bout-a-bout.mp4"
        code, report = await _run("-y", "-f", "concat", "-safe", "0", "-i", str(listing), "-c", "copy", str(base))
        if code != 0 or not base.exists():
            raise RenderError("Les prises du montage n'ont pas pu être recollées.") from RuntimeError(report[-400:])
        if not layers and not texts and not sounds:
            shutil.move(str(base), destination)
        else:
            await _dress(base, total, layers, texts, sounds, destination, work, clips_ducked)
        return await probe_video(destination)
    finally:
        shutil.rmtree(work, ignore_errors=True)


async def _dress(
    base: Path,
    total: float,
    layers: list[LayerSource],
    texts: list[MontageText],
    sounds: list[SoundSource],
    destination: Path,
    work: Path,
    clips_ducked: bool = False,
) -> None:
    """La dernière passe : ce qui passe par-dessus, chacun à son moment, puis les sons posés mêlés aux prises."""
    args = ["-y", "-i", str(base)]
    graph: list[str] = []
    current = "[0:v]"
    index = 1
    for k, source in enumerate(layers):
        layer = source.layer
        span = min(layer.end, total) - layer.start
        if span <= 0:
            continue
        if source.kind is MediaKind.IMAGE:
            # Une image tient toute la durée du montage et n'apparaît qu'à son moment (« enable ») : toutes les
            # entrées avancent ensemble, FFmpeg n'attend jamais l'une pour l'autre.
            still = work / f"dessus{k}.webp"
            render_image(source.path, still, source.layer.edit, "original")
            args += ["-loop", "1", "-framerate", str(FPS), "-t", f"{total:.3f}", "-i", str(still)]
            timing = ""
        else:
            # Une vidéo posée par-dessus est d'abord préparée à part : sa seule image, retouchée, à sa taille. Lue
            # telle quelle (une vidéo de téléphone en 4K avec ses pistes de données), elle figeait l'assemblage.
            facts = await probe_video(source.path)
            edit = layer.edit
            clean = work / f"dessus{k}.mp4"
            kept = (edit.trim_end - edit.trim_start) if edit.trim_end else facts.duration - edit.trim_start
            prepare = ["-y"]
            if edit.trim_start:
                prepare += ["-ss", f"{edit.trim_start:.3f}"]
            prepare += [
                "-t",
                f"{min(kept, span * edit.speed):.3f}",
                "-i",
                str(source.path),
                "-map",
                "0:v:0",
                "-an",
                "-sn",
                "-dn",
            ]
            prepare += [
                "-vf",
                f"{video_filters(facts, edit, 'original')},scale={round(MONTAGE_WIDTH * layer.width) // 2 * 2}:-2",
            ]
            prepare += ["-c:v", "libx264", "-preset", "veryfast", "-crf", "18", "-pix_fmt", "yuv420p", str(clean)]
            code, report = await _run(*prepare)
            if code != 0 or not clean.exists():
                raise RenderError("Une vidéo posée par-dessus est illisible.") from RuntimeError(report[-400:])
            args += ["-i", str(clean)]
            # Une vidéo commence à son moment : des images transparentes la précèdent jusque-là.
            timing = ""
        width = round(MONTAGE_WIDTH * layer.width) // 2 * 2
        cx, cy = round(layer.x * MONTAGE_WIDTH), round(layer.y * MONTAGE_HEIGHT)
        # Tourné autour de son centre, les coins vides restent transparents.
        angle = math.radians(layer.rotation)
        turn = f",rotate={angle:.5f}:c=none:ow=rotw({angle:.5f}):oh=roth({angle:.5f})" if layer.rotation else ""
        if source.kind is MediaKind.IMAGE:
            graph.append(f"[{index}:v]scale={width}:-2,format=yuva420p{turn}[l{k}]")
        else:
            graph.append(
                f"[{index}:v]setpts=PTS-STARTPTS{timing},format=yuva420p{turn},"
                f"tpad=start_duration={layer.start:.3f}:color=black@0[l{k}]"
            )
        graph.append(
            f"{current}[l{k}]overlay=x={cx}-w/2:y={cy}-h/2:"
            f"enable='between(t,{layer.start:.3f},{layer.end:.3f})':eof_action=pass[o{k}]"
        )
        current = f"[o{k}]"
        index += 1
    for k, text in enumerate(texts):
        end = min(text.end or total, total)
        span = end - text.start
        if span <= 0:
            continue
        ink = work / f"texte{k}.png"
        text_overlay(MONTAGE_WIDTH, MONTAGE_HEIGHT, [text]).save(ink)
        args += ["-loop", "1", "-framerate", str(FPS), "-t", f"{total:.3f}", "-i", str(ink)]
        graph.append(f"[{index}:v]format=yuva420p[t{k}]")
        graph.append(f"{current}[t{k}]overlay=0:0:enable='between(t,{text.start:.3f},{end:.3f})':eof_action=pass[x{k}]")
        current = f"[x{k}]"
        index += 1
    graph.append(f"{current}format=yuv420p[v]")
    audio = "0:a"
    mixed = await _place_sounds(sounds, total, index, args, graph)
    if mixed:
        _mix("[0:a]", mixed, graph, "[a]", base_ducked=clips_ducked)
        audio = "[a]"
    args += ["-filter_complex", ";".join(graph), "-map", "[v]", "-map", audio, "-t", f"{total:.3f}"]
    args += [*_ENCODE, "-movflags", "+faststart", str(destination)]
    code, report = await _run(*args)
    if code != 0 or not destination.exists():
        destination.unlink(missing_ok=True)
        raise RenderError("Le montage n'a pas pu être assemblé.") from RuntimeError(report[-400:])


async def _place_sounds(
    sounds: list[SoundSource], total: float, index: int, args: list[str], graph: list[str]
) -> list[tuple[str, bool]]:
    """Ajoute à `args` et `graph` les morceaux de son posés (à partir de l'entrée `index`) ; rend leurs sorties, et
    pour chacune si elle baisse sous le reste."""
    mixed: list[tuple[str, bool]] = []
    for k, sound in enumerate(sounds):
        if sound.volume <= 0 or sound.start >= total:
            continue
        available = (await probe_duration(sound.path) or total) - sound.offset
        # La part qu'on en entend : son passage, qui s'arrête avec le fichier et avec le montage.
        heard = min(sound.length or available, available, total - sound.start)
        if heard <= 0.05:
            continue
        args += ["-i", str(sound.path)]
        delay = round(sound.start * 1000)
        # Un fondu ne dépasse jamais la moitié du morceau (règle du son 7).
        fades = audio_fades(min(sound.fade_in, heard / 2), min(sound.fade_out, heard / 2), heard)
        graph.append(
            f"[{index}:a]{_AUDIO_FORMAT},atrim={sound.offset:.3f}:{sound.offset + heard:.3f},asetpts=PTS-STARTPTS"
            f"{fades},volume={sound.volume / 100:.2f},adelay={delay}|{delay}[s{k}]"
        )
        mixed.append((f"[s{k}]", sound.ducked))
        index += 1
    return mixed


def _mix(base: str, placed: list[tuple[str, bool]], graph: list[str], out: str, base_ducked: bool = False) -> None:
    """Mêle `base` (le son des prises, ou un silence) et les morceaux posés en `out`. Les pistes qui baissent sous les
    autres sont comprimées par tout le reste : elles s'effacent quand il se fait entendre, reviennent dans les
    silences. `base_ducked` : le son des prises baisse lui aussi sous les pistes Son. La sortie dure toujours `base`."""
    plain = [label for label, ducked in placed if not ducked]
    ducked = [label for label, ducked in placed if ducked]
    if base_ducked:
        ducked.insert(0, base)
    else:
        plain.insert(0, base)
    if not ducked or not plain:
        # Rien sous quoi baisser : tout est mêlé tel quel.
        everything = [base] + [label for label, _ in placed]
        graph.append(f"{''.join(everything)}amix=inputs={len(everything)}:duration=first:normalize=0{out}")
        return
    # Le son des prises baissé : les pistes qui le font baisser sont prolongées de silence, sinon la compression
    # s'arrêterait avec elles et couperait la vidéo.
    plain_mix = "duration=longest:normalize=0,apad" if base_ducked else "duration=first:normalize=0"
    graph.append(f"{''.join(plain)}amix=inputs={len(plain)}:{plain_mix},asplit=2[key][keep]")
    if len(ducked) == 1:
        graph.append(f"{ducked[0]}anull[low]")
    else:
        low_length = "first" if base_ducked else "longest"
        graph.append(f"{''.join(ducked)}amix=inputs={len(ducked)}:duration={low_length}:normalize=0[low]")
    graph.append("[low][key]sidechaincompress=threshold=0.03:ratio=8:attack=20:release=350[lowered]")
    # Le premier mêlé donne la durée : celui qui porte `base`.
    pair = "[lowered][keep]" if base_ducked else "[keep][lowered]"
    graph.append(f"{pair}amix=inputs=2:duration=first:normalize=0{out}")


async def render_sound_mix(sounds: list[SoundSource], length: float, destination: Path) -> None:
    """Mêle les pistes Son d'un montage sonore en un seul son de `length` secondes (AAC), silencieux là où rien ne
    joue."""
    args = ["-y", "-f", "lavfi", "-t", f"{length:.3f}", "-i", "anullsrc=r=44100:cl=stereo"]
    graph: list[str] = []
    mixed = await _place_sounds(sounds, length, 1, args, graph)
    if not mixed:
        raise RenderError("Les pistes Son sont vides.")
    _mix("[0:a]", mixed, graph, "[a]")
    args += ["-filter_complex", ";".join(graph), "-map", "[a]", "-t", f"{length:.3f}", "-c:a", "aac", "-b:a", "192k"]
    code, report = await _run(*args, str(destination))
    if code != 0 or not destination.exists():
        destination.unlink(missing_ok=True)
        raise RenderError("Les pistes Son n'ont pas pu être mêlées.") from RuntimeError(report[-400:])

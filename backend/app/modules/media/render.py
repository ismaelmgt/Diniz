"""Le rendu final d'un média à partir de son original et de ses retouches (photo : Pillow ; vidéo : FFmpeg).

L'original ne change jamais. L'ordre est le même partout : sens de la prise de vue, quarts de tour, miroir,
redressement, cadrage, puis les couleurs (filtre et réglages).
"""

import asyncio
import math
import re
import textwrap
from dataclasses import dataclass
from pathlib import Path

import imageio_ffmpeg  # type: ignore[import-untyped]
from PIL import Image, ImageChops, ImageDraw, ImageEnhance, ImageFilter, ImageFont, ImageOps, ImageStat

from app.modules.media.display import DISPLAY_MAX_SIDE, DISPLAY_QUALITY
from app.modules.media.filters import combined, tone
from app.modules.media.schemas import ASPECTS, MediaEdit, TextLayer

VIDEO_MAX_SIDE = 1080
# La police des étiquettes : Instrument Serif italique, celle des titres dans les apps (tous les accents).
LABEL_FONT = Path(__file__).parent / "fonts" / "InstrumentSerif-Italic.ttf"
# Les textes écrits par-dessus : « titre » dans l'italique des œuvres, « simple » et « bandeau » dans la police
# de l'interface.
_FONTS = Path(__file__).parent / "fonts"
# Les polices du texte par-dessus, les mêmes fichiers que dans les apps.
TEXT_FONTS = {
    "titre": LABEL_FONT,
    "simple": _FONTS / "InterTight-SemiBold.ttf",
    "machine": _FONTS / "IBMPlexMono-Medium.ttf",
    "affiche": _FONTS / "Anton-Regular.ttf",
    "manuscrit": _FONTS / "Caveat-Bold.ttf",
    "elegant": _FONTS / "PlayfairDisplay-SemiBold.ttf",
    "arrondi": _FONTS / "Nunito-ExtraBold.ttf",
}


class RenderError(Exception):
    """Le média n'a pas pu être fabriqué (fichier illisible, vidéo corrompue…)."""


# ─── Géométrie commune ───


def _straighten_zoom(width: float, height: float, degrees: float) -> float:
    """Le grossissement qui remplit le cadre une fois l'image tournée de `degrees` (pas de coins vides)."""
    a = math.radians(abs(degrees))
    return max(
        (width * math.cos(a) + height * math.sin(a)) / width, (width * math.sin(a) + height * math.cos(a)) / height
    )


def _crop_box(width: int, height: int, edit: MediaEdit, aspect: str) -> tuple[int, int, int, int]:
    """Le rectangle gardé, en pixels : celui de la retouche, sinon le format du carrousel au centre."""
    c = edit.crop
    if (c.x, c.y, c.w, c.h) != (0, 0, 1, 1):
        left, top = round(c.x * width), round(c.y * height)
        return left, top, max(left + 1, round((c.x + c.w) * width)), max(top + 1, round((c.y + c.h) * height))
    ratio = ASPECTS.get(aspect)
    if ratio is None:
        return 0, 0, width, height
    if width / height > ratio:
        w = round(height * ratio)
        return (width - w) // 2, 0, (width - w) // 2 + w, height
    h = round(width / ratio)
    return 0, (height - h) // 2, width, (height - h) // 2 + h


# ─── Textes écrits par-dessus ───


def _rgb(hex_color: str) -> tuple[int, int, int]:
    value = hex_color.lstrip("#")
    return int(value[0:2], 16), int(value[2:4], 16), int(value[4:6], 16)


def _readable_on(background: tuple[int, int, int]) -> tuple[int, int, int]:
    """Le noir ou le blanc, le plus lisible sur ce fond."""
    r, g, b = background
    return (10, 10, 11) if 0.299 * r + 0.587 * g + 0.114 * b > 150 else (255, 255, 255)


def text_overlay(width: int, height: int, texts: list[TextLayer]) -> Image.Image:
    """Un calque transparent de la taille de l'image, avec chaque texte à sa place, à sa taille et dans son sens.

    Les tailles se comptent en proportion de la largeur : le même texte garde la même allure sur une photo, sur une
    vidéo réduite à 1080 pixels ou dans l'aperçu des apps.
    """
    layer = Image.new("RGBA", (width, height), (0, 0, 0, 0))
    for text in texts:
        font_px = max(8, round(text.size * width))
        font = ImageFont.truetype(str(TEXT_FONTS[text.font_key]), font_px)
        probe = ImageDraw.Draw(Image.new("RGBA", (1, 1)))
        left, top, right, bottom = probe.multiline_textbbox(
            (0, 0), text.text, font=font, align=text.align, spacing=font_px // 5
        )
        pad = round(font_px * (0.45 if text.style == "bandeau" else 0.15))
        tile = Image.new("RGBA", (round(right - left) + 2 * pad, round(bottom - top) + 2 * pad), (0, 0, 0, 0))
        draw = ImageDraw.Draw(tile)
        color = _rgb(text.color)
        if text.style == "bandeau":
            draw.rounded_rectangle(
                (0, 0, tile.width - 1, tile.height - 1), radius=round(font_px * 0.3), fill=(*color, 255)
            )
            ink = _readable_on(color)
        else:
            ink = color
        draw.multiline_text(
            (pad - left, pad - top), text.text, font=font, fill=(*ink, 255), align=text.align, spacing=font_px // 5
        )
        if text.rotation:
            tile = tile.rotate(-text.rotation, resample=Image.Resampling.BICUBIC, expand=True)
        # Posé sur un calque entier puis fondu : un texte qui déborde du cadre est simplement coupé au bord.
        placed = Image.new("RGBA", (width, height), (0, 0, 0, 0))
        placed.paste(tile, (round(text.x * width) - tile.width // 2, round(text.y * height) - tile.height // 2))
        layer = Image.alpha_composite(layer, placed)
    return layer


# ─── Photo ───


def render_image(source: Path, destination: Path, edit: MediaEdit, aspect: str) -> tuple[int, int]:
    """Fabrique la version publiée d'une photo (WebP) et rend sa taille."""
    try:
        with Image.open(source) as original:
            image = ImageOps.exif_transpose(original).convert("RGB")
    except Exception as error:
        raise RenderError("Cette image est illisible.") from error
    # Une œuvre photographiée (une toile, une page) : ramenée à plat d'abord, dans l'image d'origine.
    if edit.corners:
        image = _perspective(image, edit.corners)
    if edit.neutral:
        image = _neutral(image)
    if edit.quarter_turns:
        image = image.rotate(-90 * edit.quarter_turns, expand=True)
    if edit.mirror:
        image = ImageOps.mirror(image)
    if edit.straighten:
        w, h = image.size
        zoom = _straighten_zoom(w, h, edit.straighten)
        image = image.rotate(-edit.straighten, resample=Image.Resampling.BICUBIC, expand=False)
        cw, ch = w / zoom, h / zoom
        image = image.crop((round((w - cw) / 2), round((h - ch) / 2), round((w + cw) / 2), round((h + ch) / 2)))
    image = image.crop(_crop_box(*image.size, edit, aspect))
    image.thumbnail((DISPLAY_MAX_SIDE, DISPLAY_MAX_SIDE), Image.Resampling.LANCZOS)
    image = _colors(image, edit)
    # Une photo ne garde dans l'image que les textes affichés tout du long ; ceux qui n'apparaissent qu'un temps
    # sont dessinés par l'app pendant qu'on la regarde.
    lasting = [t for t in edit.texts if not t.start and not t.end]
    if lasting:
        image = Image.alpha_composite(image.convert("RGBA"), text_overlay(*image.size, lasting)).convert("RGB")
    image.save(destination, "WEBP", quality=DISPLAY_QUALITY, method=4)
    return image.size


def _colors(image: Image.Image, edit: MediaEdit) -> Image.Image:
    a, mono = combined(edit.filter, edit.intensity, edit.adjust)
    lut = [round(255 * tone(v / 255, a, channel)) for channel in range(3) for v in range(256)]
    image = image.point(lut)
    saturation = 1 + a["saturation"] / 100 + a["vibrance"] / 200
    if saturation != 1:
        image = ImageEnhance.Color(image).enhance(max(0.0, saturation))
    if mono:
        image = ImageOps.grayscale(image).convert("RGB")
    if a["sharpness"] > 0:
        image = ImageEnhance.Sharpness(image).enhance(1 + a["sharpness"] / 50)
    elif a["sharpness"] < 0:
        image = image.filter(ImageFilter.GaussianBlur(-a["sharpness"] / 50))
    if a["structure"] > 0:
        # Un rayon à l'échelle de l'image : de la matière, sans halo autour des contrastes forts.
        radius = max(2, round(max(image.size) / 160))
        image = image.filter(ImageFilter.UnsharpMask(radius=radius, percent=round(a["structure"] * 1.2), threshold=3))
    elif a["structure"] < 0:
        image = Image.blend(image, image.filter(ImageFilter.GaussianBlur(4)), -a["structure"] / 100 * 0.6)
    if a["vignette"]:
        mask = Image.radial_gradient("L").resize(image.size, Image.Resampling.BILINEAR)
        mask = mask.point(lambda v: round(v * a["vignette"] / 100 * 0.75))
        image = Image.composite(Image.new("RGB", image.size, (0, 0, 0)), image, mask)
    if a["grain"]:
        noise = Image.effect_noise(image.size, 48).convert("RGB")
        image = Image.blend(image, ImageChops.overlay(image, noise), a["grain"] / 100 * 0.5)
    return image


def render_label(destination: Path, title: str) -> tuple[int, int]:
    """L'étiquette d'un morceau sans photo : son titre, sur un fond sombre et chaud. Carrée, 1 080 px."""
    side = 1080
    image = Image.new("RGB", (side, side), (21, 17, 14))
    glow = Image.radial_gradient("L").resize((side, side)).point(lambda v: 255 - v)
    image = Image.composite(Image.new("RGB", (side, side), (58, 40, 30)), image, glow.point(lambda v: v // 3))
    draw = ImageDraw.Draw(image)
    font = ImageFont.truetype(str(LABEL_FONT), 132)
    lines = textwrap.wrap(title.split("\n")[0].strip(), width=14)[:3] or [" "]
    line_height = 150
    top = (side - line_height * len(lines)) / 2
    for k, line in enumerate(lines):
        width = draw.textlength(line, font=font)
        draw.text(((side - width) / 2, top + k * line_height), line, font=font, fill=(242, 232, 220))
    image.save(destination, "WEBP", quality=DISPLAY_QUALITY, method=4)
    return side, side


def render_page(destination: Path, layout: str, paper: str, heading: str, body: str, signature: str) -> tuple[int, int]:
    """La couverture d'une page (forme « Un texte ») : le texte sur son papier, au format 4:5, 1 080 px de large.

    L'app dessine la page en vrai texte ; cette image ne sert qu'aux vignettes, aux partages et à la modération."""
    width, height, margin = 1080, 1350, 110
    background = _rgb(paper)
    ink = (
        (22, 20, 15) if 0.299 * background[0] + 0.587 * background[1] + 0.114 * background[2] > 150 else (242, 238, 230)
    )
    faded = tuple(round(i * 0.55 + b * 0.45) for i, b in zip(ink, background, strict=True))
    image = Image.new("RGB", (width, height), background)
    draw = ImageDraw.Draw(image)
    serif, sans, hand = TEXT_FONTS["titre"], TEXT_FONTS["simple"], TEXT_FONTS["manuscrit"]
    usable = width - 2 * margin
    bottom = height - margin - 60  # la signature, tout en bas

    def block(text: str, font_path: Path, size: int, top: float, *, centered: bool = False, gap: float = 0.3) -> float:
        """Pose le texte à partir de `top`, coupé à la largeur ; ce qui dépasse le bas finit par « … »."""
        if not text:
            return top
        font = ImageFont.truetype(str(font_path), size)
        lines = _wrap_px(draw, text, font, usable)
        step = size * (1 + gap)
        for index, line in enumerate(lines):
            if top + step > bottom:
                break
            last = index + 1 < len(lines) and top + 2 * step > bottom
            shown = (line.rstrip() + " …") if last else line
            left = margin + (usable - draw.textlength(shown, font=font)) / 2 if centered else margin
            draw.text((left, top), shown, font=font, fill=ink)
            top += step
        return top

    if layout == "citation":
        quote = f"« {body.strip()} »" if body.strip() else heading
        font_size = 74 if len(quote) < 160 else 56
        lines = _wrap_px(draw, quote, ImageFont.truetype(str(serif), font_size), usable)
        top = max(margin, (height - len(lines) * font_size * 1.25) / 2 - 40)
        top = block(quote, serif, font_size, top, centered=True, gap=0.25)
        if body.strip() and heading:
            block(heading, sans, 34, top + 40, centered=True)
    elif layout == "manuscrit":
        top = block(heading, hand, 92, margin, gap=0.15)
        block(body, hand, 58, top + (36 if heading else 0), gap=0.2)
    elif layout == "titre":
        top = block(heading, serif, 150, margin, gap=0.05)
        block(body, sans, 38, top + (40 if heading else 0), gap=0.55)
    else:
        top = block(heading, serif, 92, margin, gap=0.1)
        block(body, sans, 38, top + (44 if heading else 0), gap=0.6)
    if signature:
        small = ImageFont.truetype(str(sans), 28)
        draw.text((margin, height - margin - 28), signature.upper(), font=small, fill=faded)
    image.save(destination, "WEBP", quality=DISPLAY_QUALITY, method=4)
    return width, height


def _wrap_px(draw: ImageDraw.ImageDraw, text: str, font: ImageFont.FreeTypeFont, width: float) -> list[str]:
    """Les lignes du texte, coupées entre les mots pour tenir dans `width` pixels (les retours à la ligne restent)."""
    lines: list[str] = []
    for paragraph in text.split("\n"):
        current = ""
        for word in paragraph.split(" "):
            attempt = f"{current} {word}" if current else word
            if current and draw.textlength(attempt, font=font) > width:
                lines.append(current)
                current = word
            else:
                current = attempt
        lines.append(current)
    return lines


# ─── Redresser une œuvre photographiée ───


def _perspective(image: Image.Image, corners: list[float]) -> Image.Image:
    """L'œuvre ramenée à plat : ses 4 coins (haut-gauche, haut-droit, bas-droit, bas-gauche, en proportion de
    l'image) deviennent les coins d'un rectangle, à la taille de ses plus grands côtés."""
    w, h = image.size
    points = [(corners[i] * w, corners[i + 1] * h) for i in range(0, 8, 2)]
    out_w = max(2, round(max(math.dist(points[0], points[1]), math.dist(points[3], points[2]))))
    out_h = max(2, round(max(math.dist(points[0], points[3]), math.dist(points[1], points[2]))))
    target = [(0, 0), (out_w, 0), (out_w, out_h), (0, out_h)]
    # Les 8 coefficients qui envoient chaque point du rectangle vers le point de la photo (ce qu'attend Pillow).
    rows, values = [], []
    for (u, v), (x, y) in zip(target, points, strict=True):
        rows.append([u, v, 1, 0, 0, 0, -x * u, -x * v])
        values.append(x)
        rows.append([0, 0, 0, u, v, 1, -y * u, -y * v])
        values.append(y)
    coefficients = _solve(rows, values)
    if coefficients is None:
        return image
    return image.transform((out_w, out_h), Image.Transform.PERSPECTIVE, coefficients, Image.Resampling.BICUBIC)


def _solve(rows: list[list[float]], values: list[float]) -> list[float] | None:
    """Résout le système linéaire (élimination de Gauss, pivot partiel) ; `None` s'il n'a pas de solution."""
    n = len(values)
    m = [[*row, value] for row, value in zip(rows, values, strict=True)]
    for col in range(n):
        pivot = max(range(col, n), key=lambda r: abs(m[r][col]))
        if abs(m[pivot][col]) < 1e-9:
            return None
        m[col], m[pivot] = m[pivot], m[col]
        for r in range(n):
            if r != col:
                factor = m[r][col] / m[col][col]
                m[r] = [a - factor * b for a, b in zip(m[r], m[col], strict=True)]
    return [m[r][n] / m[r][r] for r in range(n)]


def _neutral(image: Image.Image) -> Image.Image:
    """Neutraliser le reflet jaune d'un éclairage de salle : les trois couleurs ramenées au même gris moyen, sans
    forcer (chaque couleur bouge de 40 % au plus)."""
    means = ImageStat.Stat(image).mean[:3]
    gray = sum(means) / 3
    gains = [min(1.4, max(0.6, gray / m)) if m else 1.0 for m in means]
    channels = [
        band.point(lambda v, g=gain: min(255, round(v * g))) for band, gain in zip(image.split(), gains, strict=True)
    ]
    return Image.merge("RGB", channels)


# ─── Vidéo ───


@dataclass(frozen=True)
class VideoFacts:
    width: int
    height: int
    duration: float
    has_audio: bool


def _ffmpeg() -> str:
    return str(imageio_ffmpeg.get_ffmpeg_exe())


# Au-delà, FFmpeg est arrêté : un rendu figé échoue au lieu de laisser une publication attendre sans fin.
FFMPEG_TIMEOUT = 600.0


async def _run(*args: str, timeout: float = FFMPEG_TIMEOUT) -> tuple[int, str]:
    process = await asyncio.create_subprocess_exec(
        _ffmpeg(),
        "-hide_banner",
        "-nostdin",
        *args,
        stdin=asyncio.subprocess.DEVNULL,
        stdout=asyncio.subprocess.DEVNULL,
        stderr=asyncio.subprocess.PIPE,
    )
    try:
        _, err = await asyncio.wait_for(process.communicate(), timeout)
    except TimeoutError:
        process.kill()
        await process.wait()
        return 1, f"FFmpeg arrêté après {timeout:.0f} s sans avoir fini."
    return process.returncode or 0, err.decode("utf-8", "replace")


async def probe_video(path: Path) -> VideoFacts:
    """Taille (dans le bon sens), durée et présence d'un son, lues par FFmpeg."""
    _, report = await _run("-i", str(path))
    size = re.search(r"Video: .*?(\d{2,5})x(\d{2,5})", report)
    if size is None:
        raise RenderError("Cette vidéo est illisible.")
    width, height = int(size.group(1)), int(size.group(2))
    rotation = re.search(r"rotation of (-?\d+(?:\.\d+)?) degrees", report) or re.search(r"rotate\s*:\s*(-?\d+)", report)
    if rotation and round(abs(float(rotation.group(1)))) % 180 == 90:
        width, height = height, width
    duration = re.search(r"Duration: (\d+):(\d+):(\d+(?:\.\d+)?)", report)
    seconds = (
        int(duration.group(1)) * 3600 + int(duration.group(2)) * 60 + float(duration.group(3)) if duration else 0.0
    )
    return VideoFacts(width, height, seconds, "Audio:" in report)


async def probe_duration(path: Path) -> float:
    """La durée d'un fichier son ou vidéo, en secondes (0 si FFmpeg ne la lit pas)."""
    _, report = await _run("-i", str(path))
    found = re.search(r"Duration: (\d+):(\d+):(\d+(?:\.\d+)?)", report)
    return int(found.group(1)) * 3600 + int(found.group(2)) * 60 + float(found.group(3)) if found else 0.0


def audio_fades(fade_in: float, fade_out: float, length: float) -> str:
    """Les fondus d'un son de `length` secondes, en filtres FFmpeg (« ,afade=… »), vide sans fondu."""
    chain = ""
    if fade_in > 0:
        chain += f",afade=t=in:st=0:d={min(fade_in, length):.3f}"
    if fade_out > 0 and length > 0:
        d = min(fade_out, length)
        chain += f",afade=t=out:st={max(length - d, 0):.3f}:d={d:.3f}"
    return chain


def _curve_points(a: dict[str, int], channel: int) -> str:
    return " ".join(f"{x / 8:.3f}/{tone(x / 8, a, channel):.3f}" for x in range(9))


def video_filters(facts: VideoFacts, edit: MediaEdit, aspect: str) -> str:
    """La chaîne de filtres FFmpeg qui reproduit les retouches d'une photo, image par image."""
    chain: list[str] = []
    width, height = facts.width, facts.height
    for _ in range(edit.quarter_turns):
        chain.append("transpose=1")
        width, height = height, width
    if edit.mirror:
        chain.append("hflip")
    if edit.straighten:
        zoom = _straighten_zoom(width, height, edit.straighten)
        chain.append(f"rotate={math.radians(edit.straighten):.5f}:fillcolor=black")
        cw, ch = width / zoom, height / zoom
        chain.append(f"crop={cw:.0f}:{ch:.0f}:{(width - cw) / 2:.0f}:{(height - ch) / 2:.0f}")
        width, height = round(cw), round(ch)
    left, top, right, bottom = _crop_box(width, height, edit, aspect)
    if (left, top, right, bottom) != (0, 0, width, height):
        chain.append(f"crop={right - left}:{bottom - top}:{left}:{top}")
    a, mono = combined(edit.filter, edit.intensity, edit.adjust)
    chain.append(f"curves=r='{_curve_points(a, 0)}':g='{_curve_points(a, 1)}':b='{_curve_points(a, 2)}'")
    saturation = max(0.0, 1 + a["saturation"] / 100 + a["vibrance"] / 200)
    if saturation != 1:
        chain.append(f"eq=saturation={saturation:.3f}")
    if mono:
        chain.append("hue=s=0")
    if a["sharpness"]:
        chain.append(f"unsharp=5:5:{a['sharpness'] / 50:.2f}")
    if a["structure"]:
        chain.append(f"unsharp=13:13:{a['structure'] / 100:.2f}")
    if a["vignette"]:
        chain.append(f"vignette=angle={0.15 + a['vignette'] / 100 * 0.75:.3f}")
    if a["grain"]:
        chain.append(f"noise=alls={round(a['grain'] * 0.3)}:allf=t")
    if edit.speed != 1:
        chain.append(f"setpts=PTS/{edit.speed}")
    side = VIDEO_MAX_SIDE
    chain.append(f"scale='if(gt(iw,ih),min({side},iw),-2)':'if(gt(iw,ih),-2,min({side},ih))'")
    chain.append("format=yuv420p")
    return ",".join(chain)


def video_frame_size(facts: VideoFacts, edit: MediaEdit, aspect: str) -> tuple[int, int]:
    """La taille des images de la vidéo publiée : celle que donne la chaîne de `video_filters`."""
    width, height = facts.width, facts.height
    if edit.quarter_turns % 2:
        width, height = height, width
    if edit.straighten:
        zoom = _straighten_zoom(width, height, edit.straighten)
        width, height = round(width / zoom), round(height / zoom)
    left, top, right, bottom = _crop_box(width, height, edit, aspect)
    width, height = right - left, bottom - top
    if max(width, height) > VIDEO_MAX_SIDE:
        if width > height:
            width, height = VIDEO_MAX_SIDE, round(height * VIDEO_MAX_SIDE / width)
        else:
            width, height = round(width * VIDEO_MAX_SIDE / height), VIDEO_MAX_SIDE
    return width - width % 2, height - height % 2


async def render_video(source: Path, destination: Path, edit: MediaEdit, aspect: str) -> VideoFacts:
    """Fabrique le MP4 publié (H.264 et AAC, lisible partout) et rend ce qu'on en sait."""
    facts = await probe_video(source)
    args = ["-y"]
    if edit.trim_start:
        args += ["-ss", f"{edit.trim_start:.3f}"]
    if edit.trim_end:
        # Avant -i : la durée gardée se compte dans la vidéo d'origine, avant le changement de vitesse.
        args += ["-t", f"{edit.trim_end - edit.trim_start:.3f}"]
    args += ["-i", str(source)]
    inks: list[Path] = []
    if edit.texts:
        # Chaque texte : un calque à la taille des images publiées, posé tout du long ou de `start` à `end`
        # (secondes de la vidéo publiée, coupée et à sa vitesse).
        width, height = video_frame_size(facts, edit, aspect)
        graph = f"[0:v:0]{video_filters(facts, edit, aspect)}[f0]"
        for k, text in enumerate(edit.texts):
            ink = destination.with_suffix(f".texte{k}.png")
            text_overlay(width, height, [text]).save(ink)
            inks.append(ink)
            args += ["-loop", "1", "-i", str(ink)]
            when = f"between(t,{text.start:.3f},{text.end:.3f})" if text.end else f"gte(t,{text.start:.3f})"
            graph += f";[f{k}][{k + 1}:v]overlay=0:0:shortest=1:enable='{when}'[f{k + 1}]"
        graph += f";[f{len(edit.texts)}]format=yuv420p[v]"
        args += ["-filter_complex", graph, "-map", "[v]"]
    else:
        args += ["-map", "0:v:0", "-vf", video_filters(facts, edit, aspect)]
    args += ["-c:v", "libx264", "-preset", "veryfast", "-crf", "23"]
    if facts.has_audio and edit.volume > 0:
        audio = [f"volume={edit.volume / 100:.2f}"] + ([f"atempo={edit.speed}"] if edit.speed != 1 else [])
        kept = ((edit.trim_end or facts.duration) - edit.trim_start) / edit.speed
        fades = audio_fades(edit.fade_in, edit.fade_out, kept)
        args += ["-map", "0:a:0", "-af", ",".join(audio) + fades, "-c:a", "aac", "-b:a", "128k"]
    args += ["-movflags", "+faststart", str(destination)]
    code, report = await _run(*args)
    for ink in inks:
        ink.unlink(missing_ok=True)
    if code != 0 or not destination.exists():
        destination.unlink(missing_ok=True)
        raise RenderError("Cette vidéo n'a pas pu être préparée.") from RuntimeError(report[-400:])
    return await probe_video(destination)


async def video_poster(video: Path, at: float, destination: Path) -> None:
    """La couverture d'une vidéo : l'image à l'instant choisi, en WebP."""
    frame = destination.with_suffix(".jpg")
    code, _ = await _run("-y", "-ss", f"{at:.3f}", "-i", str(video), "-frames:v", "1", "-q:v", "3", str(frame))
    if code != 0 or not frame.exists():
        code, _ = await _run("-y", "-i", str(video), "-frames:v", "1", "-q:v", "3", str(frame))
    if not frame.exists():
        raise RenderError("La couverture de cette vidéo n'a pas pu être prise.")
    with Image.open(frame) as image:
        image.convert("RGB").save(destination, "WEBP", quality=DISPLAY_QUALITY, method=4)
    frame.unlink(missing_ok=True)

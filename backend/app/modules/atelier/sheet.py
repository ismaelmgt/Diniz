"""La feuille de répartition d'un accord, en PDF d'une page : de quoi remplir la déclaration d'une œuvre (SACEM ou
autre). Elle reste en français, la langue de la déclaration ; elle ne remplace pas le bulletin officiel."""

import io
from dataclasses import dataclass
from datetime import datetime
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

_FONTS = Path(__file__).resolve().parents[1] / "media" / "fonts"
_TEXT = _FONTS / "InterTight-SemiBold.ttf"
_TITLE = _FONTS / "InstrumentSerif-Italic.ttf"
_MONO = _FONTS / "IBMPlexMono-Medium.ttf"

# A4 à 150 points par pouce.
_WIDTH, _HEIGHT, _MARGIN = 1240, 1754, 110
# Sous cette ligne, la place est gardée pour l'empreinte et la mention de bas de page.
_BOTTOM = _HEIGHT - _MARGIN - 330

RUBRIC_NAMES = {"lyrics": "Paroles", "music": "Composition", "master": "Master (enregistrement)", "image": "Image"}


@dataclass(frozen=True)
class SheetShare:
    name: str
    handle: str
    percent: int


@dataclass(frozen=True)
class SheetSigner:
    name: str
    handle: str
    signed_at: str


@dataclass(frozen=True)
class Sheet:
    project: str
    revision: int
    digest: str
    rubrics: list[tuple[str, list[SheetShare]]]
    signers: list[SheetSigner]
    made_at: datetime


def render_sheet(sheet: Sheet) -> bytes:
    page = Image.new("RGB", (_WIDTH, _HEIGHT), "white")
    draw = ImageDraw.Draw(page)
    text = ImageFont.truetype(str(_TEXT), 30)
    small = ImageFont.truetype(str(_TEXT), 24)
    title = ImageFont.truetype(str(_TITLE), 76)
    mono = ImageFont.truetype(str(_MONO), 20)
    ink, grey = (10, 10, 11), (82, 82, 91)
    y = _MARGIN

    draw.text((_MARGIN, y), "Feuille de répartition", font=small, fill=grey)
    y += 44
    draw.text((_MARGIN, y), sheet.project, font=title, fill=ink)
    y += 110
    draw.text((_MARGIN, y), f"Révision {sheet.revision} · établie le {_date(sheet.made_at)}", font=small, fill=grey)
    y += 70

    for rubric, shares in sheet.rubrics:
        draw.text((_MARGIN, y), RUBRIC_NAMES.get(rubric, rubric), font=text, fill=ink)
        y += 50
        for share in shares:
            if y > _BOTTOM:
                break
            draw.text((_MARGIN + 30, y), f"{share.name} (@{share.handle})", font=text, fill=ink)
            percent = f"{share.percent} %"
            draw.text((_WIDTH - _MARGIN - draw.textlength(percent, font=text), y), percent, font=text, fill=ink)
            y += 46
        y += 30

    draw.line((_MARGIN, y, _WIDTH - _MARGIN, y), fill=(228, 228, 224), width=2)
    y += 40
    draw.text((_MARGIN, y), "Signatures", font=text, fill=ink)
    y += 50
    for signer in sheet.signers:
        if y > _BOTTOM + 120:
            break
        signed = datetime.fromisoformat(signer.signed_at) if signer.signed_at else None
        state = f"signé le {_date(signed)}" if signed else "pas encore signé"
        draw.text((_MARGIN + 30, y), f"{signer.name} (@{signer.handle})", font=text, fill=ink)
        draw.text((_WIDTH - _MARGIN - draw.textlength(state, font=small), y + 4), state, font=small, fill=grey)
        y += 46

    y = _HEIGHT - _MARGIN - 130
    draw.text((_MARGIN, y), "Empreinte SHA-256 de cette révision", font=small, fill=grey)
    draw.text((_MARGIN, y + 36), sheet.digest, font=mono, fill=ink)
    draw.text(
        (_MARGIN, y + 90),
        "Établie avec Diniz. Ce document aide à remplir la déclaration de l'œuvre ; il ne remplace pas le bulletin "
        "officiel.",
        font=ImageFont.truetype(str(_TEXT), 18),
        fill=grey,
    )

    out = io.BytesIO()
    page.save(out, "PDF", resolution=150.0)
    return out.getvalue()


def _date(moment: datetime | None) -> str:
    months = ["janv.", "févr.", "mars", "avr.", "mai", "juin", "juil.", "août", "sept.", "oct.", "nov.", "déc."]
    if moment is None:
        return ""
    return f"{moment.day} {months[moment.month - 1]} {moment.year}"


# Repris par le certificat de licence (module licences) : mêmes polices, même façon d'écrire une date.
TEXT_FONT, TITLE_FONT, MONO_FONT = _TEXT, _TITLE, _MONO
PAGE_SIZE, PAGE_MARGIN = (_WIDTH, _HEIGHT), _MARGIN


def french_date(moment: datetime | None) -> str:
    """« 24 nov. 2026 »."""
    return _date(moment)

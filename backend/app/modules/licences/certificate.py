"""Le certificat d'une licence, en PDF d'une page, fait comme la feuille de répartition de l'atelier (mêmes polices,
même page A4). Il reste en français, comme la feuille ; l'app montre le certificat traduit."""

import io
from dataclasses import dataclass
from datetime import datetime

from PIL import Image, ImageDraw, ImageFont

from app.modules.atelier.sheet import MONO_FONT, PAGE_MARGIN, PAGE_SIZE, TEXT_FONT, TITLE_FONT, french_date

KIND_NAMES = {
    "personal": "Personnelle, monde, sans limite de durée",
    "commercial": "Commerciale, monde, sans limite de durée",
}
USES = {
    "personal": "Vidéo perso, réseaux sociaux sans publicité, école. Fichier original, sans marque.",
    "commercial": "Pub, clip, film, podcast, jeu, édition. Fichier original, sans marque, crédit obligatoire.",
}


@dataclass(frozen=True)
class Certificate:
    number: str
    title: str
    authors: str
    holder: str
    kind: str
    credit_line: str
    sold_at: datetime
    sha256: str
    registered_at: datetime | None
    tree_size: int
    root_hash: str


def render_certificate(certificate: Certificate) -> bytes:
    width, height = PAGE_SIZE
    margin = PAGE_MARGIN
    page = Image.new("RGB", (width, height), (244, 241, 234))
    draw = ImageDraw.Draw(page)
    text = ImageFont.truetype(str(TEXT_FONT), 30)
    small = ImageFont.truetype(str(TEXT_FONT), 24)
    title = ImageFont.truetype(str(TITLE_FONT), 80)
    mono = ImageFont.truetype(str(MONO_FONT), 20)
    ink, grey, line = (22, 20, 15), (110, 106, 98), (220, 215, 204)
    y = margin

    draw.text((margin, y), "CERTIFICAT DE LICENCE", font=small, fill=grey)
    y += 48
    for chunk in _wrap(draw, certificate.title, title, width - 2 * margin)[:2]:
        draw.text((margin, y), chunk, font=title, fill=ink)
        y += 92
    y += 30

    rows = [
        ("N°", certificate.number),
        ("Auteurs", certificate.authors),
        ("Titulaire", certificate.holder),
        ("Licence", KIND_NAMES.get(certificate.kind, certificate.kind)),
        ("Usages", USES.get(certificate.kind, "")),
    ]
    if certificate.kind == "commercial" and certificate.credit_line:
        rows.append(("Crédit exigé", certificate.credit_line))
    rows.append(("Date", french_date(certificate.sold_at)))
    for label, value in rows:
        draw.line((margin, y, width - margin, y), fill=line, width=2)
        y += 22
        draw.text((margin, y), label, font=small, fill=grey)
        for chunk in _wrap(draw, value, text, width - 2 * margin - 260):
            draw.text((margin + 260, y), chunk, font=text, fill=ink)
            y += 42
        y += 18

    y = height - margin - 300
    draw.text((margin, y), "Empreinte SHA-256 du fichier original", font=small, fill=grey)
    draw.text((margin, y + 36), certificate.sha256, font=mono, fill=ink)
    y += 90
    if certificate.registered_at is not None:
        when = french_date(certificate.registered_at)
        registry = f"Inscrite à KHIS Rights le {when} · journal {certificate.tree_size}"
        draw.text((margin, y), registry, font=small, fill=grey)
        draw.text((margin, y + 36), certificate.root_hash, font=mono, fill=ink)
    else:
        draw.text((margin, y), "Inscription à KHIS Rights en cours", font=small, fill=grey)
    draw.text(
        (margin, height - margin - 60),
        "Établi avec Diniz. La licence reste valable même si l'œuvre est retirée ensuite.",
        font=ImageFont.truetype(str(TEXT_FONT), 18),
        fill=grey,
    )

    out = io.BytesIO()
    page.save(out, "PDF", resolution=150.0)
    return out.getvalue()


def _wrap(draw: ImageDraw.ImageDraw, value: str, font: ImageFont.FreeTypeFont, room: float) -> list[str]:
    """Le texte en lignes qui tiennent dans la largeur."""
    lines: list[str] = []
    current = ""
    for word in value.split():
        candidate = f"{current} {word}".strip()
        if current and draw.textlength(candidate, font=font) > room:
            lines.append(current)
            current = word
        else:
            current = candidate
    return [*lines, current] if current else lines or [""]

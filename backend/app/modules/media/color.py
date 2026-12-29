"""Couleur dominante d'une image : « la couleur vient des œuvres » (ADR 0002)."""

from pathlib import Path

from PIL import Image


def image_facts(path: Path) -> tuple[int, int, str]:
    """(largeur, hauteur, couleur dominante #RRGGBB). Lève une erreur si le fichier n'est pas une image lisible."""
    with Image.open(path) as img:
        img.verify()
    with Image.open(path) as img:
        width, height = img.size
        # Réduite avant d'être convertie : une photo de 48 Mpx n'est jamais décodée en entier pour 64 × 64 points.
        img.thumbnail((64, 64))
        small = img.convert("RGB").resize((64, 64))
        quantized = small.quantize(colors=5)
        palette = quantized.getpalette() or []
        counts = sorted(quantized.getcolors() or [], reverse=True)
        if not counts or not palette:
            return width, height, ""
        index = int(counts[0][1])  # type: ignore[call-overload]
        r, g, b = palette[index * 3 : index * 3 + 3]
        return width, height, f"#{r:02X}{g:02X}{b:02X}"

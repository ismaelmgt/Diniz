"""Ce qu'il est utile d'envoyer à l'examen : rien qui ait déjà été vu. Le quota de Sightengine est ménagé, sans
qu'une image passe jamais sans examen.

- Chaque fichier a une empreinte (SHA-256 de son contenu) : deux fichiers identiques ne partent qu'une fois, et un
  fichier déjà examiné par la même version des détecteurs ne repart pas (ses classes sont gardées).
- Dans une vidéo, une image identique à l'œil à la dernière envoyée (plan fixe, photo tenue) ne part pas : elle prend
  les classes de celle-ci. On compare à la dernière envoyée, pas à la précédente : un changement lent finit par partir.
"""

import hashlib
from dataclasses import dataclass
from pathlib import Path

from PIL import Image, ImageChops

STILL_SIDE = 32  # images comparées en 32 × 32 gris : chaque case moyenne un pavé de 16 × 16 px (sur 512)
STILL_DIFF = 6  # écart de gris (0 à 255) au-delà duquel une case a changé : au-dessus du bruit d'une vidéo


def fingerprint(path: str) -> str:
    return hashlib.sha256(Path(path).read_bytes()).hexdigest()


def _small(path: str) -> Image.Image:
    with Image.open(path) as image:
        return image.convert("L").resize((STILL_SIDE, STILL_SIDE), Image.Resampling.BOX)


def still(a: Image.Image, b: Image.Image) -> bool:
    """Identiques à l'œil : aucune case n'a bougé de plus que le bruit."""
    counts = ImageChops.difference(a, b).histogram()
    return not any(counts[STILL_DIFF + 1 :])


@dataclass(frozen=True)
class Plan:
    fingerprints: dict[str, str]  # chemin → empreinte du fichier
    same_as: dict[str, str]  # image de vidéo sautée → l'image envoyée qui la représente


def plan(groups: list[list[str]]) -> Plan:
    """`groups` : les images de chaque média, dans l'ordre (une vidéo : ses images dans le temps)."""
    fingerprints: dict[str, str] = {}
    same_as: dict[str, str] = {}
    for paths in groups:
        last: tuple[str, Image.Image] | None = None
        for path in paths:
            fingerprints[path] = fingerprint(path)
            if len(paths) < 2:
                continue
            small = _small(path)
            if last is not None and still(last[1], small):
                same_as[path] = last[0]
            else:
                last = (path, small)
    return Plan(fingerprints, same_as)

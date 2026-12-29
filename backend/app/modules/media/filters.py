"""Les retouches : quatorze réglages et soixante-dix-huit filtres en dix familles, décrits par des nombres.

Un filtre n'est qu'un jeu de réglages (plus, parfois, le noir et blanc). Le serveur l'applique pour fabriquer le
rendu final ; les apps reçoivent ce même catalogue (GET /v1/media/filters) pour leurs aperçus. Un filtre modifié
prend une nouvelle version : une œuvre déjà publiée garde son rendu.
"""

from dataclasses import dataclass, field

# Réglages de −100 à +100 (0 : rien) ; les trois derniers vont de 0 à 100.
SIGNED = (
    "exposure",
    "brightness",
    "contrast",
    "highlights",
    "shadows",
    "saturation",
    "vibrance",
    "warmth",
    "tint",
    "sharpness",
    "structure",
)
POSITIVE = ("grain", "vignette", "fade")
ADJUSTMENTS = SIGNED + POSITIVE


@dataclass(frozen=True)
class FilterPreset:
    name: str
    version: int
    adjust: dict[str, int] = field(default_factory=dict)
    mono: bool = False
    family: str = ""


# Les familles, dans l'ordre de l'écran.
FAMILIES = ("Chauds", "Froids", "Film", "Ciné", "Vintage", "Doux", "Vifs", "Nature", "Nuit", "Noir et blanc")


def _family(name: str, *presets: FilterPreset) -> tuple[FilterPreset, ...]:
    return tuple(FilterPreset(p.name, p.version, p.adjust, p.mono, name) for p in presets)


F = FilterPreset


# Rangés par familles, dans l'ordre de l'écran. Un filtre déjà publié ne change jamais : on en crée une version.
FILTERS: dict[str, FilterPreset] = {
    p.name: p
    for p in (
        *_family(
            "Chauds",
            F("Sable", 1, {"warmth": 30, "saturation": 10, "brightness": 6, "fade": 10}),
            F("Cuivre", 1, {"warmth": 25, "saturation": 35, "contrast": 6, "tint": 8}),
            F("Ambre", 1, {"warmth": 40, "saturation": 15, "contrast": 10, "highlights": -10, "fade": 8}),
            F("Miel", 1, {"warmth": 28, "exposure": 6, "saturation": 8, "shadows": 15, "fade": 12}),
            F("Terracotta", 1, {"warmth": 35, "tint": 12, "saturation": 20, "contrast": 14, "vignette": 15}),
            F("Soir", 1, {"warmth": 22, "exposure": -10, "contrast": 18, "highlights": -20, "vignette": 35}),
            F("Safran", 1, {"warmth": 45, "saturation": 30, "vibrance": 15, "contrast": 8}),
            F("Cannelle", 1, {"warmth": 32, "tint": 6, "saturation": -10, "contrast": 12, "fade": 14, "grain": 8}),
            F("Brique", 1, {"warmth": 30, "tint": 15, "contrast": 20, "saturation": 12, "shadows": -10}),
            F("Abricot", 1, {"warmth": 26, "tint": 10, "exposure": 8, "saturation": 6, "fade": 16}),
        ),
        *_family(
            "Froids",
            F("Givre", 1, {"warmth": -30, "saturation": -25, "brightness": 8}),
            F("Nuit", 1, {"exposure": -18, "contrast": 15, "warmth": -15, "saturation": -10, "vignette": 30}),
            F("Ardoise", 1, {"saturation": -55, "contrast": 10, "warmth": -8}),
            F("Lagon", 1, {"warmth": -25, "tint": -10, "saturation": 25, "contrast": 8}),
            F("Brume", 1, {"warmth": -12, "fade": 30, "contrast": -20, "saturation": -15, "brightness": 8}),
            F("Acier", 1, {"warmth": -18, "saturation": -35, "contrast": 22, "structure": 20}),
            F("Glacier", 1, {"warmth": -40, "exposure": 10, "highlights": 10, "saturation": -15, "contrast": 6}),
            F("Fjord", 1, {"warmth": -22, "tint": -6, "contrast": 16, "shadows": -10, "structure": 18}),
            F("Azur", 1, {"warmth": -28, "saturation": 30, "vibrance": 20, "brightness": 6}),
            F("Porcelaine", 1, {"warmth": -10, "brightness": 14, "contrast": -12, "saturation": -20, "fade": 12}),
        ),
        *_family(
            "Film",
            F("Argentique", 1, {"contrast": 8, "saturation": -15, "warmth": 12, "fade": 15, "grain": 20}),
            F("Velours", 1, {"saturation": -20, "contrast": -10, "brightness": 6, "fade": 20}),
            F("Pastel", 1, {"fade": 35, "saturation": -10, "brightness": 10, "contrast": -18, "highlights": -10}),
            F("Super 8", 1, {"warmth": 18, "fade": 22, "grain": 45, "vignette": 30, "contrast": 12, "saturation": -10}),
            F(
                "Instantané",
                1,
                {"warmth": 10, "tint": 6, "fade": 25, "contrast": -8, "vignette": 25, "highlights": -15},
            ),
            F("Matin", 1, {"exposure": 8, "warmth": 8, "shadows": 20, "fade": 15, "saturation": -8}),
            F("Diapo", 1, {"contrast": 24, "saturation": 22, "vibrance": 10, "shadows": -12, "vignette": 12}),
            F("Pellicule", 1, {"warmth": 8, "tint": -4, "fade": 18, "grain": 30, "saturation": -6}),
            F("Labo", 1, {"contrast": 14, "warmth": -6, "tint": 8, "fade": 10, "grain": 15}),
            F("Tirage", 1, {"warmth": 14, "contrast": 6, "highlights": -18, "fade": 20, "grain": 12, "vignette": 10}),
            F("Inversible", 1, {"contrast": 30, "saturation": 30, "warmth": -8, "highlights": -10, "shadows": -15}),
            F("Expiré", 1, {"warmth": 16, "tint": 14, "fade": 30, "grain": 35, "saturation": -18, "contrast": -6}),
        ),
        *_family(
            "Ciné",
            F("Polar", 1, {"warmth": -14, "tint": -8, "contrast": 26, "saturation": -30, "vignette": 30, "grain": 12}),
            F("Western", 1, {"warmth": 38, "saturation": -12, "contrast": 22, "fade": 10, "grain": 18}),
            F("Odyssée", 1, {"warmth": -20, "tint": 6, "contrast": 20, "highlights": -15, "shadows": -10}),
            F("Mélo", 1, {"warmth": 14, "tint": 12, "fade": 18, "contrast": -6, "vignette": 22}),
            F("Scope", 1, {"contrast": 18, "saturation": -8, "warmth": 6, "highlights": -20, "vignette": 40}),
            F("Nuit américaine", 1, {"exposure": -25, "warmth": -45, "contrast": 12, "saturation": -20}),
        ),
        *_family(
            "Vintage",
            F("Sépia", 1, {"saturation": -75, "warmth": 40, "fade": 12, "contrast": 6}),
            F("Grenier", 1, {"saturation": -40, "warmth": 24, "fade": 28, "grain": 25, "vignette": 30}),
            F("Carte postale", 1, {"saturation": 15, "warmth": 12, "tint": 8, "fade": 26, "contrast": -10}),
            F("Jauni", 1, {"warmth": 34, "tint": -6, "saturation": -25, "fade": 22, "highlights": -12}),
            F("Archive", 1, {"saturation": -55, "warmth": 10, "contrast": -14, "fade": 30, "grain": 30}),
            F("Brocante", 1, {"warmth": 20, "tint": 10, "saturation": -15, "fade": 16, "vignette": 38, "grain": 20}),
        ),
        *_family(
            "Doux",
            F("Coton", 1, {"brightness": 14, "contrast": -22, "fade": 22, "saturation": -12}),
            F("Nuage", 1, {"exposure": 12, "highlights": -20, "contrast": -15, "warmth": -6, "fade": 18}),
            F("Lin", 1, {"warmth": 12, "brightness": 10, "contrast": -12, "saturation": -18, "fade": 20}),
            F("Poudre", 1, {"tint": 12, "brightness": 12, "contrast": -16, "fade": 24, "saturation": -8}),
            F("Aube", 1, {"warmth": 16, "tint": 8, "exposure": 10, "shadows": 18, "fade": 12}),
            F("Rosée", 1, {"warmth": -6, "tint": 6, "brightness": 8, "vibrance": 15, "fade": 14}),
        ),
        *_family(
            "Vifs",
            F("Éclat", 1, {"contrast": 18, "saturation": 25, "vibrance": 30, "structure": 15}),
            F("Relief", 1, {"structure": 45, "sharpness": 25, "contrast": 12, "shadows": 10}),
            F("Pop", 1, {"saturation": 40, "vibrance": 20, "contrast": 20, "warmth": 6}),
            F("Tropique", 1, {"saturation": 35, "vibrance": 25, "warmth": 12, "tint": -8, "brightness": 6}),
            F("Fauve", 1, {"saturation": 55, "contrast": 28, "warmth": 10, "structure": 10}),
            F("Vitamine", 1, {"saturation": 30, "vibrance": 30, "exposure": 8, "warmth": 14}),
            F("Net", 1, {"sharpness": 40, "structure": 30, "contrast": 10, "vibrance": 10}),
        ),
        *_family(
            "Nature",
            F("Forêt", 1, {"tint": -14, "saturation": 18, "contrast": 12, "shadows": 12, "warmth": 4}),
            F("Prairie", 1, {"tint": -10, "warmth": 14, "vibrance": 25, "brightness": 6}),
            F("Océan", 1, {"warmth": -20, "tint": -6, "vibrance": 30, "contrast": 10, "structure": 10}),
            F("Automne", 1, {"warmth": 30, "tint": 6, "saturation": 22, "contrast": 12, "vignette": 12}),
            F("Orage", 1, {"exposure": -12, "contrast": 30, "saturation": -25, "structure": 25, "vignette": 25}),
            F("Désert", 1, {"warmth": 34, "saturation": -8, "contrast": 16, "highlights": -12, "fade": 8}),
        ),
        *_family(
            "Nuit",
            F("Minuit", 1, {"exposure": -22, "warmth": -25, "contrast": 20, "vignette": 40}),
            F("Néon", 1, {"tint": 20, "saturation": 40, "contrast": 24, "warmth": -12, "vignette": 25}),
            F("Lune", 1, {"exposure": -10, "warmth": -30, "saturation": -40, "contrast": 14, "fade": 10}),
            F("Réverbère", 1, {"exposure": -12, "warmth": 40, "contrast": 22, "highlights": -15, "vignette": 35}),
            F("Club", 1, {"tint": 28, "warmth": -16, "saturation": 30, "exposure": -10, "grain": 15}),
        ),
        *_family(
            "Noir et blanc",
            F("Fusain", 1, {"contrast": 25, "grain": 15}, mono=True),
            F("Craie", 1, {"contrast": -15, "brightness": 12, "fade": 25}, mono=True),
            F("Graphite", 1, {"contrast": 40, "structure": 30, "vignette": 25}, mono=True),
            F("Encre", 1, {"contrast": 55, "shadows": -20, "grain": 10}, mono=True),
            F("Perle", 1, {"brightness": 15, "contrast": -5, "fade": 15, "highlights": 10}, mono=True),
            F("Plomb", 1, {"exposure": -10, "contrast": 30, "shadows": -10, "vignette": 30}, mono=True),
            F("Argent", 1, {"brightness": 8, "contrast": 15, "highlights": 15, "structure": 15}, mono=True),
            F("Ébène", 1, {"exposure": -15, "contrast": 45, "shadows": -25, "grain": 20}, mono=True),
            F("Cendre", 1, {"contrast": -20, "fade": 35, "grain": 25}, mono=True),
            F("Brouillard", 1, {"brightness": 18, "contrast": -30, "fade": 30, "highlights": -10}, mono=True),
        ),
    )
}


def combined(filter_name: str, intensity: int, adjust: dict[str, int]) -> tuple[dict[str, int], bool]:
    """Les réglages à appliquer : le filtre (dosé par son intensité) plus les réglages de la personne.

    Rend aussi le noir et blanc : un filtre monochrome l'impose dès que son intensité dépasse la moitié.
    """
    preset = FILTERS.get(filter_name)
    total = {name: adjust.get(name, 0) for name in ADJUSTMENTS}
    mono = False
    if preset is not None:
        for name, value in preset.adjust.items():
            total[name] += round(value * intensity / 100)
        mono = preset.mono and intensity >= 50
    for name in SIGNED:
        total[name] = max(-100, min(100, total[name]))
    for name in POSITIVE:
        total[name] = max(0, min(100, total[name]))
    return total, mono


def tone(x: float, a: dict[str, int], channel: int) -> float:
    """La courbe d'un canal (0 rouge, 1 vert, 2 bleu) : de 0..1 vers 0..1.

    Exposition, luminosité, contraste, hautes lumières, ombres, fondu, chaleur et teinte. Les apps appliquent la
    même formule pour leurs aperçus.
    """
    x *= 2 ** (a["exposure"] / 100)
    x += a["brightness"] / 100 * 0.25
    x = (x - 0.5) * (1 + a["contrast"] / 100) + 0.5
    x += a["highlights"] / 100 * 0.25 * max(0.0, x) ** 2
    x += a["shadows"] / 100 * 0.25 * (1 - min(1.0, x)) ** 2
    fade = a["fade"] / 100 * 0.18
    x = fade + x * (1 - fade)
    if channel == 0:
        x *= 1 + a["warmth"] / 100 * 0.25
    elif channel == 2:
        x *= 1 - a["warmth"] / 100 * 0.25
    else:
        x *= 1 - a["tint"] / 100 * 0.2
    return max(0.0, min(1.0, x))

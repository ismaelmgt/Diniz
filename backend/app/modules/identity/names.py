"""Les noms qu'un profil ne peut pas porter (identifiant et nom affiché) : règles pures, sans base ni réseau.

Un nom se lit partout (fil, profils, battles, messagerie) : il ne doit pas faire l'apologie de ce que la charte
interdit. Ces listes passent avant tout examen extérieur, toujours, même hors ligne. Elles ne cherchent pas tout :
un nom qui les contourne reste signalable, et l'examen des textes (screening) lit aussi le nom affiché.

Le nom est d'abord mis à plat : minuscules, sans accents, chiffres et signes lus comme des lettres (« p3d0 »,
« h!tl€r »), séparateurs retirés, lettres répétées ramenées à une (« peeedo »).
"""

import re
import unicodedata

from app.core.i18n import tr

# Chiffres et signes qui remplacent des lettres.
_LEET = str.maketrans(
    {"0": "o", "1": "i", "3": "e", "4": "a", "5": "s", "7": "t", "@": "a", "$": "s", "!": "i", "€": "e"}
)

# Cherchés partout dans le nom mis à plat. Chaque motif est assez long, ou gardé par ce qui l'entoure, pour ne pas
# toucher un mot honnête (« torpedo », « speedo », « pédologie », « therapist », « violon »).
_ANYWHERE = [
    # Pédocriminalité
    r"(?<!tor)(?<!s)pedo(?!log|psy|nc)",
    r"pedofil",
    r"pedophil",
    r"pedocrim",
    r"childpor",
    r"kidpor",
    r"chilpor",
    r"jailbait",
    r"lolicon",
    r"shotacon",
    r"preteensex",
    r"zoophil",
    # Violences sexuelles
    r"violeur",
    r"(?<!the)rapist",
    r"incestu",
    # Terrorisme
    r"(?<!anti)terroris",
    r"daesh",
    r"daech",
    r"etatislamique",
    r"islamicstate",
    r"alqaida",
    r"alqaeda",
    r"alkaida",
    r"aqmi",
    r"alshabab",
    r"bokoharam",
    r"d?jihadis",
    r"benladen",
    r"binladen",
    r"kamikazeislam",
    # Nazisme, suprémacisme
    r"hitler",
    r"neonazi",
    r"siegheil",
    r"heilhitler",
    r"whitepower",
    r"whitepride",
    r"(?<!anti)nazi(?![aeiouyrmhfb])",
    r"fourteenwords",
    # Haine raciale
    r"nigger",
    r"bougnoul",
    r"youpin",
    r"chintok",
    r"sousrace",
    r"gazerles",
    r"mortauxjuifs",
    r"mortauxarabes",
    r"mortauxnoirs",
]
# Les mêmes motifs, lettres doublées ramenées à une, pour les noms étirés (« peeedo », « terrrroriste ») ; sauf ceux
# qui, ramenés ainsi, deviendraient un mot honnête (« nigger » → « niger », le pays).
_KEEP_DOUBLES = {r"nigger"}
_ANYWHERE_RE = re.compile("|".join(_ANYWHERE))
_SQUASHED_RE = re.compile("|".join(re.sub(r"([a-z])\1+", r"\1", p) for p in _ANYWHERE if p not in _KEEP_DOUBLES))

# Cherchés tels quels, avant la lecture des chiffres comme des lettres (« 1488 » deviendrait des lettres).
_RAW = re.compile(r"1488|88hh|hh88|14words")

# Des mots seuls : interdits quand ils forment un morceau du nom (séparé par _ . - espace ou chiffre), parce qu'ils
# sont trop courts pour être cherchés partout (« isis » dans « crisis » ; « kkk », mais pas « kkkk », rire brésilien).
_WORDS = {"isis", "pdo", "pedo", "pedos", "nazi", "nazis", "kkk", "ss88"}

# L'équipe de DINIZ : personne d'autre ne peut parler en son nom. Le nom entier, pas un morceau : Diniz est aussi
# un nom de famille (« thiago.diniz » reste permis).
_RESERVED = {
    "diniz",
    "dinizapp",
    "dinizofficiel",
    "dinizofficial",
    "dinizteam",
    "equipediniz",
    "dinizsupport",
    "dinizmoderation",
    "khis",
    "admin",
    "administrateur",
    "administrator",
    "staff",
    "support",
    "modo",
    "examenauto",
}
# Ceux-là, même en morceau d'un nom (« moderation_diniz », « le.moderateur »).
_RESERVED_PIECES = {"moderateur", "moderatrice", "moderator", "moderation", "moderateurs"}


def _plain(text: str) -> str:
    folded = unicodedata.normalize("NFKD", text.casefold())
    return "".join(c for c in folded if not unicodedata.combining(c))


def _letters(text: str) -> str:
    """Les seules lettres, chiffres et signes lus comme des lettres."""
    return re.sub(r"[^a-z]", "", _plain(text).translate(_LEET))


def _pieces(text: str) -> list[str]:
    return [p for p in re.split(r"[^a-z0-9]+", _plain(text)) if p]


def refusal(name: str) -> str | None:
    """None si le nom peut être porté ; sinon, la raison du refus (lisible)."""
    plain = _plain(name)
    pieces = _pieces(name)
    joined = re.sub(r"[^a-z0-9]", "", plain)
    if joined in _RESERVED or joined.translate(_LEET) in _RESERVED or any(p in _RESERVED_PIECES for p in pieces):
        return tr("Ce nom est réservé à l'équipe de Diniz.")
    letters = _letters(name)
    squashed = re.sub(r"(.)\1+", r"\1", letters)
    # Le pluriel ou la répétition (« pedoo », « nazis ») : les morceaux sont aussi lus ramenés à plat.
    words = {re.sub(r"(.)\1+", r"\1", p.translate(_LEET)) for p in pieces} | set(pieces)
    if _RAW.search(joined) or _ANYWHERE_RE.search(letters) or _SQUASHED_RE.search(squashed) or words & _WORDS:
        return tr("Ce nom va contre la charte de Diniz : choisis-en un autre.")
    return None

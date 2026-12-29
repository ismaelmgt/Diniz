"""Les règles de la messagerie, sans base ni réseau."""

import re
import uuid
from datetime import datetime, timedelta

# Supprimer un message pour tout le monde, sans laisser de trace : jusqu'à 72 h après l'envoi. Dans une demande que
# l'autre n'a pas encore acceptée, à tout moment.
DELETE_WINDOW = timedelta(hours=72)
# Modifier un message envoyé (texte seulement), comme sur Instagram.
EDIT_WINDOW = timedelta(minutes=15)
MAX_TEXT = 4000
MAX_MEDIA = 10
MAX_GROUP = 32
# Un groupe animé (son créateur décide qui écrit) : les autres membres lisent, il peut en réunir bien plus.
MAX_ANIMATED = 5000
# Qui écrit dans un groupe : tout le monde ; le créateur et ceux à qui il donne la parole ; le créateur seul.
WRITE_EVERYONE = "everyone"
WRITE_CHOSEN = "chosen"
WRITE_CREATOR = "creator"
WRITE_MODES = (WRITE_EVERYONE, WRITE_CHOSEN, WRITE_CREATOR)
# « Demander à écrire » : une phrase ; refusée, la demande peut revenir une semaine plus tard.
MAX_WRITE_REASON = 140
ASK_AGAIN_AFTER = timedelta(days=7)
# L'aura donnée à un message : de −5 à +5, une fois par personne (remplacée par la suivante). Elle reste dans le
# groupe : ni les paliers ni le fil ne la voient.
MESSAGE_AURA = 5
# Membres décrits dans une conversation : au-delà (un groupe animé), ceux qui écrivent d'abord, puis les premiers.
MEMBERS_SHOWN = 100
# Un message retiré par la modération : il ne paraît plus nulle part, mais reste en base (son genre porte ce préfixe),
# pour que l'auteur puisse contester la décision et le récupérer.
WITHDRAWN = "x:"
# Le code d'un lien d'invitation.
INVITE_CODE_BYTES = 9
# Conversations épinglées en haut de la boîte, au plus.
MAX_PINS = 3
PAGE = 50
# Messages éphémères : désactivés, 24 h ou 7 jours après l'envoi.
EPHEMERAL_CHOICES = (0, 24 * 3600, 7 * 24 * 3600)
# Les thèmes d'une conversation (couleurs dessinées par l'app) ; vide : celui de DINIZ.
THEMES = ("", "aube", "nuit", "sable", "ocean")
_LINK = re.compile(r"https?://\S+", re.IGNORECASE)


def pair_key(a: uuid.UUID, b: uuid.UUID) -> str:
    """La clé d'une conversation à deux, la même dans les deux sens."""
    first, second = sorted((a.hex, b.hex))
    return f"{first}:{second}"


def group_limit(write_mode: str) -> int:
    """Combien de personnes un groupe réunit : 32 quand tout le monde écrit, bien plus dans un groupe animé."""
    return MAX_GROUP if write_mode == WRITE_EVERYONE else MAX_ANIMATED


def writes(write_mode: str, *, is_owner: bool, given_word: bool) -> bool:
    """Qui écrit dans un groupe : tout le monde, ou le créateur, et ceux à qui il a donné la parole."""
    if write_mode == WRITE_EVERYONE or is_owner:
        return True
    return write_mode == WRITE_CHOSEN and given_word


def message_aura_problem(points: int) -> str | None:
    if points == 0 or abs(points) > MESSAGE_AURA:
        return "L'aura d'un message va de −5 à +5."
    return None


def can_delete(created_at: datetime, now: datetime, *, unaccepted: bool) -> bool:
    return unaccepted or now - created_at <= DELETE_WINDOW


def can_edit(created_at: datetime, now: datetime) -> bool:
    return now - created_at <= EDIT_WINDOW


def has_link(text: str) -> bool:
    return _LINK.search(text) is not None


# Les blocs d'Unicode où vivent les émojis, et ce qui les compose (teintes de peau, ZWJ, sélecteur d'émoji, touches,
# drapeaux de régions) : rien d'autre ne passe, ni lettre ni idéogramme, dans aucune écriture.
_EMOJI_RANGES = (
    (0x1F000, 0x1FAFF),  # pictogrammes, visages, gestes, drapeaux (indicateurs régionaux), teintes de peau
    (0x2190, 0x21FF),  # flèches (↔️, ↩️)
    (0x2300, 0x23FF),  # objets techniques (⌚, ⏰)
    (0x2460, 0x24FF),  # Ⓜ️
    (0x25A0, 0x27BF),  # formes, symboles divers, dingbats (☀️, ✅, ❤️)
    (0x2900, 0x297F),  # flèches (⤴️)
    (0x2B00, 0x2BFF),  # ⭐, ⬆️
    (0xE0020, 0xE007F),  # étiquettes des drapeaux d'Écosse, du pays de Galles…
)
_EMOJI_SINGLES = {0x00A9, 0x00AE, 0x203C, 0x2049, 0x2122, 0x2139, 0x3030, 0x303D, 0x3297, 0x3299}
_JOINERS = {0x200D, 0xFE0F, 0xFE0E, 0x20E3}  # ZWJ, sélecteurs de présentation, touche


def _emoji_code_point(code: int) -> bool:
    return code in _EMOJI_SINGLES or code in _JOINERS or any(low <= code <= high for low, high in _EMOJI_RANGES)


def valid_emoji(emoji: str) -> bool:
    """Une réaction : un émoji, n'importe lequel (teintes de peau, drapeaux, familles, touches 1️⃣), jamais du texte,
    dans aucune écriture. Un émoji composé tient en 16 points de code au plus (« 👩🏽‍❤️‍💋‍👨🏻 » en compte 10) ; un
    chiffre, « # » ou « * » ne passent que dans une touche (suivis de U+20E3)."""
    value = emoji.strip()
    if not 0 < len(value) <= 16:
        return False
    keycap = "\u20e3" in value
    pictures = 0
    for char in value:
        code = ord(char)
        if keycap and char in "0123456789#*":
            continue
        if not _emoji_code_point(code):
            return False
        if code not in _JOINERS and not 0x1F3FB <= code <= 0x1F3FF:
            pictures += 1
    return pictures > 0 or keycap


def clean_handle(handle: str) -> str:
    return handle.strip().lstrip("@").lower()

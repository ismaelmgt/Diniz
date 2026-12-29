"""Les règles de la version D des battles : un thème, deux œuvres, le public choisit avec son aura.

Fonctions pures (sans base), essayées à part : le rythme fixe, les saisons, le niveau caché (Elo), le jumelage, le
thème du jour choisi parmi les propositions du salon, l'appariement de l'arène.
"""

import itertools
import uuid
from collections.abc import Iterable
from dataclasses import dataclass
from datetime import UTC, datetime, timedelta

from app.core.i18n import N_

CREATE_HOURS = 24  # pour créer
VOTE_HOURS = 24  # pour voter
START_RATING = 1000.0
ELO_K = 32.0
PAIR_GAP = 150.0  # écart de niveau accepté d'emblée pour « Jouer »…
PAIR_GAP_PER_HOUR = 100.0  # … élargi à chaque heure d'attente, pour que personne n'attende indéfiniment
FINALISTS = 8  # les premiers de la saison jouent la finale

# Les thèmes viennent des membres du salon : chacun peut en proposer un pour le lendemain, le plus soutenu devient le
# thème du jour. Personne n'a rien proposé : le jour est à thème libre.
THEME_MIN, THEME_MAX = 2, 80
SHOWN_PROPOSALS = 10  # les propositions affichées au vote, les plus soutenues d'abord

# Les saisons suivent celles du calendrier (dates fixes, UTC) : printemps, été, automne, hiver.
_SEASONS = ((3, 20, "printemps"), (6, 21, "ete"), (9, 22, "automne"), (12, 21, "hiver"))
SEASON_NAMES = {
    "printemps": N_("Saison de printemps"),
    "ete": N_("Saison d'été"),
    "automne": N_("Saison d'automne"),
    "hiver": N_("Saison d'hiver"),
}


@dataclass(frozen=True)
class Season:
    key: str  # 2026-automne ; l'hiver porte l'année où il commence
    name: str  # « Saison d'automne », à traduire à la lecture
    starts_at: datetime
    ends_at: datetime


def _starts(year: int) -> list[tuple[datetime, str]]:
    return [(datetime(year, m, d, tzinfo=UTC), name) for m, d, name in _SEASONS]


def season_of(at: datetime) -> Season:
    """La saison en cours à ce moment."""
    starts = _starts(at.year - 1)[-1:] + _starts(at.year) + _starts(at.year + 1)[:1]
    for (start, name), (end, _) in itertools.pairwise(starts):
        if start <= at < end:
            return Season(f"{start.year}-{name}", SEASON_NAMES[name], start, end)
    raise AssertionError  # une date appartient toujours à une saison


def previous_season(season: Season) -> Season:
    return season_of(season.starts_at - timedelta(seconds=1))


def elo(winner: float, loser: float, k: float = ELO_K) -> tuple[float, float]:
    """Les niveaux après une victoire : le gagnant prend d'autant plus que l'adversaire était fort."""
    expected = 1 / (1 + 10 ** ((loser - winner) / 400))
    gain = k * (1 - expected)
    return winner + gain, loser - gain


def can_pair(a: float, b: float, waited: timedelta) -> bool:
    """Deux créateurs qui veulent jouer se rencontrent si leurs niveaux sont proches ; l'écart toléré s'élargit avec
    l'attente."""
    return abs(a - b) <= PAIR_GAP + PAIR_GAP_PER_HOUR * waited.total_seconds() / 3600


# ─── L'arène : DINIZ met en duel deux œuvres déjà publiées, personne ne choisit son adversaire ───
ARENA_NOTICE = timedelta(hours=1)  # l'artiste est prévenu : il peut retirer son œuvre avant l'ouverture du vote
ARENA_LIVE = 6  # le plancher : duels de l'arène ouverts en même temps dans un salon, même sans personne pour juger
ARENA_LOW = 3  # un juge actif à qui il reste moins de duels au vote à juger : la demande dépasse le stock
ARENA_BATCH = 6  # la fournée que DINIZ ajoute en préparation quand la demande dépasse le stock
ARENA_PACE_WINDOW = timedelta(hours=1)  # le rythme des juges se lit sur la dernière heure (le temps de l'annonce)
ARENA_TICK_EVERY = timedelta(minutes=1)  # le stock de chaque salon est revu chaque minute (boucle de fond)
WORK_REST = timedelta(days=7)  # une œuvre ne revient pas en duel avant une semaine
PAIR_REST = timedelta(days=30)  # deux artistes ne se retrouvent pas face à face avant un mois
ARENA_LEVEL = "arene"  # le niveau caché de l'arène, sans saison : il sert seulement à apparier
ARENA_WORKS_PER_ARTIST = 5  # avec le sens : les dernières œuvres d'un artiste qui peuvent chercher une rivale


@dataclass(frozen=True)
class Candidate:
    """Une œuvre que Diniz peut mettre en duel : son artiste, le niveau caché de celui-ci dans le salon et, s'il est lu,
    le sens de l'œuvre (vecteur normé, voir app/modules/meanings)."""

    content_id: uuid.UUID
    creator_id: uuid.UUID
    rating: float
    meaning: tuple[float, ...] | None = None


def closeness(a: tuple[float, ...], b: tuple[float, ...]) -> float:
    """La proximité de sens de deux œuvres : le cosinus de leurs vecteurs normés (1 : même chose)."""
    return sum(x * y for x, y in zip(a, b, strict=True))


def arena_want(live: int, announced: int, pace: int, hungry: bool) -> int:
    """Combien de duels Diniz ouvre maintenant dans un salon. Le stock suit la demande : en préparation (l'heure
    d'annonce), autant de duels que le juge le plus rapide en a jugé la dernière heure, une fournée de plus quand un
    juge actif arrive au bout ; jamais moins que le plancher. Les œuvres disponibles bornent le reste."""
    target = pace + (ARENA_BATCH if hungry else 0)
    return max(ARENA_LIVE - live, target - announced, 0)


def arena_pairs(
    candidates: list[Candidate],
    rested: set[uuid.UUID],
    recent_pairs: Iterable[frozenset[uuid.UUID]],
    want: int,
    meaning_min: float | None = None,
) -> list[tuple[Candidate, Candidate]]:
    """Les duels à ouvrir : la plus récente œuvre de chaque artiste disponible, face à l'œuvre de l'artiste de niveau
    le plus proche (un duel serré se juge mieux), jamais deux fois le même face-à-face dans le mois. Les candidats
    arrivent les plus récents d'abord ; une œuvre qui sort d'un duel se repose (`rested`).

    Avec `meaning_min`, deux œuvres ne se rencontrent que si leurs sens sont assez proches (même thème). Chaque artiste
    entre alors avec ses `ARENA_WORKS_PER_ARTIST` dernières œuvres : la plus récente qui a une rivale de même thème est
    choisie. Une œuvre dont le sens n'est pas encore lu attend, et un artiste sans aucune rivale de même thème aussi :
    mieux vaut moins de duels que des duels au hasard. Le choix de l'adversaire passera ensuite par le modèle de recommandation (duels serrés et
    qui feront réagir) quand une mesure sur les duels enregistrés l'aura justifié."""
    per_artist = 1 if meaning_min is None else ARENA_WORKS_PER_ARTIST
    works: dict[uuid.UUID, list[Candidate]] = {}  # par artiste, les plus récentes d'abord ; l'ordre suit les candidats
    for c in candidates:
        if c.content_id in rested or (meaning_min is not None and c.meaning is None):
            continue
        mine = works.setdefault(c.creator_id, [])
        if len(mine) < per_artist:
            mine.append(c)
    avoid = set(recent_pairs)
    used: set[uuid.UUID] = set()
    pairs: list[tuple[Candidate, Candidate]] = []

    def fits(a: Candidate, b: Candidate) -> bool:
        return meaning_min is None or closeness(a.meaning or (), b.meaning or ()) >= meaning_min

    for artist, own in works.items():
        if len(pairs) >= want:
            break
        if artist in used:
            continue
        for a in own:
            rivals = [
                b
                for other, theirs in works.items()
                if other not in used and other != artist and frozenset((artist, other)) not in avoid
                for b in theirs
                if fits(a, b)
            ]
            if not rivals:
                continue
            # Le niveau le plus proche ; à niveau égal, l'œuvre la plus proche par le sens.
            b = min(
                rivals,
                key=lambda r: (
                    abs(r.rating - a.rating),
                    -closeness(a.meaning, r.meaning) if a.meaning and r.meaning else 0,
                ),
            )
            pairs.append((a, b))
            used |= {artist, b.creator_id}
            break
    return pairs


def clean_theme(text: str) -> str:
    """Un thème tel qu'on le garde : les espaces resserrés, sans guillemets autour."""
    return " ".join(text.split()).strip("«»\"' ").strip()


def same_theme(a: str, b: str) -> bool:
    """Deux propositions identiques à la casse et aux espaces près (« La nuit » et « la  nuit »)."""
    return clean_theme(a).casefold() == clean_theme(b).casefold()


def judged_elsewhere(given: list[tuple[float, datetime]], vote_starts_at: datetime, budget: int) -> bool:
    """Vrai si ce juge s'est déjà prononcé sur ces œuvres en dehors du duel : le duel ne lui est pas proposé, il
    n'aurait plus ses 5 points à partager. `given` : son don sur chaque œuvre (points signés, date du premier)."""
    if any(first < vote_starts_at for points, first in given if points):
        return True
    total = sum(abs(points) for points, _ in given)
    return total > budget or (total > 0 and all(points <= 0 for points, _ in given))


def ranked(votes: dict[str, int], proposals: list[str]) -> list[str]:
    """Les propositions, les plus soutenues d'abord ; à égalité, dans l'ordre où elles sont arrivées."""
    return sorted(proposals, key=lambda t: (-votes.get(t, 0), proposals.index(t)))


def chosen(votes: dict[str, int], proposals: list[str]) -> str:
    """Le thème du jour parmi les propositions de la veille : la plus soutenue. Sans proposition : "" (thème libre)."""
    return ranked(votes, proposals)[0] if proposals else ""

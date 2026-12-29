"""Composer les fils : règles pures, sans base ni réseau (testées à part).

Le classement (formule personnalisée, ou le modèle quand le service tourne) ne décide que de l'ORDRE des œuvres
classées. Les parts qui protègent la diversité ne lui appartiennent pas, elles sont fixées ici :
  - une part d'exploration tirée au hasard parmi les candidats (30 % : ARCHITECTURE section 1) ;
  - une part garantie aux nouveaux créateurs, pour que l'aura n'aille pas toujours aux mêmes.
Un don négatif attendu compte autant qu'un positif : un contenu clivant reste visible.
Le fil Récent, lui, ne lit rien du lecteur : le même ordre pour tout le monde.
"""

import math
import random
import uuid
from collections.abc import Callable, Hashable
from dataclasses import dataclass, field
from enum import StrEnum


class Slot(StrEnum):
    """Pourquoi une œuvre est à sa place (journal et « Pourquoi »)."""

    RANKED = "classee"
    EXPLORATION = "exploration"
    NEW_CREATOR = "nouveau"
    FOLLOWED = "abonnement"
    SEEN = "deja_vue"
    RECENT = "recent"
    RELAYED = "relais"  # relayée par quelqu'un que je suis, ou aura donnée par lui


class Reason(StrEnum):
    """Ce qui pèse le plus dans la note personnelle d'une œuvre classée."""

    FOLLOWED = "suivi"
    CREATOR = "createur"
    DOMAIN = "domaine"
    AURA = "aura"
    FRESH = "neuf"
    TASTE = "sens"  # elle ressemble à des œuvres auxquelles le lecteur a donné de l'aura


@dataclass(frozen=True)
class Candidate:
    content_id: uuid.UUID
    creator_id: uuid.UUID
    plus: float  # aura publique positive
    minus: float  # aura publique négative, en valeur absolue
    new_creator: bool
    domain: str = ""
    age_h: float = 0.0  # âge de l'œuvre, en heures


@dataclass(frozen=True)
class Affinity:
    """Ce que le lecteur a dit lui-même : ses dons (en valeur absolue : réagir en + ou en − compte pareil), ses
    abonnements, ses « pas pour moi ». Rien d'autre n'est lu."""

    creators: dict[uuid.UUID, float] = field(default_factory=dict)  # points donnés aux œuvres de chaque créateur
    domains: dict[str, float] = field(default_factory=dict)  # points donnés dans chaque domaine
    following: frozenset[uuid.UUID] = frozenset()
    hidden_creators: dict[uuid.UUID, int] = field(default_factory=dict)  # « pas pour moi » par créateur
    hidden_domains: dict[str, int] = field(default_factory=dict)  # « pas pour moi » par domaine
    # Par œuvre candidate, de 0 à 1 : sa proximité de sens avec les œuvres auxquelles le lecteur a donné de l'aura
    # (`taste`), et avec celles qu'il a écartées d'un « pas pour moi » (`unwanted`). Voir `closeness_share`.
    taste: dict[uuid.UUID, float] = field(default_factory=dict)
    unwanted: dict[uuid.UUID, float] = field(default_factory=dict)


TASTE_WEIGHT = 0.6  # autant qu'un don de +1,7 à l'artiste : le sens éclaire, il ne remplace pas ce qu'on a dit
UNWANTED_WEIGHT = 0.5
TWIN = 0.9  # au-delà, deux œuvres sont presque la même (même série, même image) : pas trois d'affilée


def closeness_share(cosine: float, floor: float) -> float:
    """De 0 à 1 : 0 sous le seuil de « même thème » (`floor`, celui de l'arène), 1 pour la même œuvre."""
    return max(0.0, (cosine - floor) / max(1.0 - floor, 1e-6))


def freshness(age_h: float, half_life_h: float) -> float:
    """La note se divise par deux tous les `half_life_h` heures, sans tomber à rien : une vieille œuvre peut revenir."""
    decay: float = 0.5 ** (max(age_h, 0.0) / max(half_life_h, 1.0))
    return max(decay, 0.05)


def _mine(c: Candidate, a: Affinity) -> dict[Reason, float]:
    return {
        Reason.FOLLOWED: 0.8 if c.creator_id in a.following else 0.0,
        Reason.CREATOR: 0.6 * math.log1p(a.creators.get(c.creator_id, 0.0)),
        Reason.DOMAIN: 0.3 * math.log1p(a.domains.get(c.domain, 0.0)),
        Reason.TASTE: TASTE_WEIGHT * a.taste.get(c.content_id, 0.0),
    }


def personal_score(c: Candidate, a: Affinity, half_life_h: float) -> float:
    """La formule de lancement, plus ce que le lecteur a dit lui-même, le tout pondéré par la fraîcheur."""
    penalty = 0.7 * a.hidden_creators.get(c.creator_id, 0) + 0.2 * a.hidden_domains.get(c.domain, 0)
    penalty += UNWANTED_WEIGHT * a.unwanted.get(c.content_id, 0.0)
    return (1.0 + formula_score(c) + sum(_mine(c, a).values()) - penalty) * freshness(c.age_h, half_life_h)


def reason(c: Candidate, a: Affinity) -> Reason:
    """Le motif principal d'une œuvre classée, pour la phrase du « Pourquoi »."""
    parts = _mine(c, a)
    best = max(parts, key=lambda k: parts[k])
    if parts[best] > 0:
        return best
    return Reason.AURA if c.plus + c.minus > 0 else Reason.FRESH


def formula_score(c: Candidate) -> float:
    """Formule de lancement (ARCHITECTURE section 5), sans aura du créateur ni bonus de nouveauté :
    la nouveauté passe par la part garantie, pas par la note."""
    return math.log1p(max(c.plus, 0.0)) + 0.5 * math.log1p(max(c.minus, 0.0))


def _spread(total: int, share: float) -> set[int]:
    """Positions réparties régulièrement pour une part donnée (k positions sur `total`)."""
    k = min(total, round(share * total))
    return {int((i + 0.5) * total / k) for i in range(k)} if k else set()


def compose(
    candidates: list[Candidate],
    scores: dict[uuid.UUID, float],
    limit: int,
    *,
    exploration_share: float,
    new_creators_share: float,
    rng: random.Random,
) -> list[uuid.UUID]:
    """L'ordre servi : les parts d'exploration et de nouveaux créateurs d'abord placées, le reste par note."""
    return [
        i
        for i, _ in compose_slots(
            candidates,
            scores,
            limit,
            exploration_share=exploration_share,
            new_creators_share=new_creators_share,
            rng=rng,
        )
    ]


def compose_slots(
    candidates: list[Candidate],
    scores: dict[uuid.UUID, float],
    limit: int,
    *,
    exploration_share: float,
    new_creators_share: float,
    rng: random.Random,
) -> list[tuple[uuid.UUID, Slot]]:
    """Comme `compose`, avec la raison de chaque place (classée, exploration, nouveau créateur)."""
    ranked = sorted(candidates, key=lambda c: -scores.get(c.content_id, 0.0))
    limit = min(limit, len(candidates))
    explore_at = _spread(limit, exploration_share)
    free = [p for p in range(limit) if p not in explore_at]  # la part des nouveaux, répartie sur les places libres
    new_at = {free[i] for i in _spread(len(free), new_creators_share * limit / max(len(free), 1))}
    taken: set[uuid.UUID] = set()
    out: list[tuple[uuid.UUID, Slot]] = []

    def pick(pool: list[Candidate]) -> Candidate | None:
        return next((c for c in pool if c.content_id not in taken), None)

    for pos in range(limit):
        chosen: Candidate | None = None
        slot = Slot.RANKED
        if pos in explore_at:
            rest = [c for c in candidates if c.content_id not in taken]
            chosen = rng.choice(rest) if rest else None
            slot = Slot.EXPLORATION
        elif pos in new_at:
            chosen = pick([c for c in ranked if c.new_creator])
            slot = Slot.NEW_CREATOR
        if chosen is None:
            chosen = pick(ranked)
            slot = Slot.RANKED
        if chosen is None:
            break
        taken.add(chosen.content_id)
        out.append((chosen.content_id, slot))
    return out


RELAYED_EVERY = 5  # Pour toi : au plus une œuvre relayée (ou aimée) par mes abonnements toutes les 5 places
RELAYED_FROM = 2  # la première à la 3e place


def weave[T](base: list[T], extra: list[T], every: int = RELAYED_EVERY, start: int = RELAYED_FROM) -> list[T]:
    """Glisse `extra` dans `base` à intervalles réguliers (places `start`, `start + every`…), dans l'ordre."""
    out = list(base)
    for i, item in enumerate(extra):
        out.insert(min(start + i * every, len(out)), item)
    return out


def recent_key(created_ts: float, plus: float, minus: float, boost_h: float) -> float:
    """Fil Récent : la date de publication, avancée de `boost_h` heures par cran d'aura publique (+ et − comptent
    pareil). Le même calcul pour tout le monde : rien du lecteur n'y entre."""
    return created_ts + boost_h * 3600 * math.log1p(max(plus, 0.0) + max(minus, 0.0))


def spread[T](
    order: list[T], creator_of: Callable[[T], Hashable], domain_of: Callable[[T], Hashable] | None = None
) -> list[T]:
    """Pas deux œuvres du même artiste d'affilée, ni trois du même domaine, quand on peut l'éviter : la suivante qui
    convient remonte, l'ordre est gardé autant que possible."""
    rest = list(order)
    out: list[T] = []

    def fits(x: T, strict: bool) -> bool:
        if out and creator_of(x) == creator_of(out[-1]):
            return False
        return not (
            strict
            and domain_of is not None
            and len(out) >= 2
            and domain_of(out[-1]) == domain_of(out[-2]) == domain_of(x)
        )

    while rest:
        index = next((k for k, x in enumerate(rest) if fits(x, True)), None)
        if index is None:
            index = next((k for k, x in enumerate(rest) if fits(x, False)), 0)
        out.append(rest.pop(index))
    return out


def no_triplets[T](order: list[T], twins: Callable[[T, T], bool]) -> list[T]:
    """Pas trois œuvres presque identiques d'affilée (`twins`), quand on peut l'éviter : la suivante qui convient
    remonte, l'ordre est gardé autant que possible."""
    rest = list(order)
    out: list[T] = []
    while rest:
        pick = 0
        if len(out) >= 2:
            pick = next((i for i, x in enumerate(rest) if not (twins(x, out[-1]) and twins(x, out[-2]))), 0)
        out.append(rest.pop(pick))
    return out

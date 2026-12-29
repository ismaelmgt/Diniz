"""Les règles pures des licences : la répartition d'une vente, au centime, et les parts entre co-auteurs."""

from collections.abc import Hashable, Mapping
from fractions import Fraction
from math import floor

# La part d'Apple ou de Google (programme des petites entreprises), puis celle des créateurs sur le reste.
STORE_PERCENT = 15
CREATORS_PERCENT = 80


def split[K: Hashable](price_cents: int, weights: Mapping[K, Fraction]) -> tuple[int, dict[K, int], int]:
    """(part de la boutique, part de chaque créateur, part de Diniz), en centimes ; la somme fait le prix.

    net = prix × 0,85 (la boutique, arrondie au centime le plus proche), puis 80 % du net aux créateurs selon leurs
    parts, chacun arrondi au centime inférieur ; le reste, arrondis compris, va à Diniz.
    Sur 4,99 € : 0,75 € pour Apple ou Google, 3,39 € pour les créateurs, 0,85 € pour Diniz.
    """
    store = (price_cents * STORE_PERCENT + 50) // 100
    net = price_cents - store
    pool = Fraction(net * CREATORS_PERCENT, 100)
    total = sum(weights.values(), Fraction(0))
    creators = {who: floor(pool * weight / total) for who, weight in weights.items()} if total else {}
    return store, creators, price_cents - store - sum(creators.values())


def equal_weights[K: Hashable](people: list[K]) -> dict[K, Fraction]:
    return {who: Fraction(1, len(people)) for who in dict.fromkeys(people)}


def accord_weights[K: Hashable](rubrics: Mapping[str, Mapping[K, int]]) -> dict[K, Fraction]:
    """Les parts de l'accord signé dans l'atelier, en une seule : chaque rubrique (paroles, composition, master,
    image) compte autant, et chacun y reçoit son pourcentage."""
    weights: dict[K, Fraction] = {}
    for shares in rubrics.values():
        for who, percent in shares.items():
            weights[who] = weights.get(who, Fraction(0)) + Fraction(percent, 100 * len(rubrics))
    return {who: weight for who, weight in weights.items() if weight > 0}

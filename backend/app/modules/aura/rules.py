"""Règles d'aura pures, validées par la simulation.

Aucune entrée-sortie ici : ni base, ni réseau, ni FastAPI (contrat import-linter).
"""

from collections.abc import Callable, Hashable, Iterable, Mapping, Sequence
from dataclasses import dataclass
from math import log1p

from app.core.i18n import tr


@dataclass(frozen=True, slots=True)
class AuraRules:
    anchoring_gifts: float = 5.0  # dons positifs dans le domaine pour un ancrage plein
    harassment_factor: float = 0.2  # poids d'un négatif jugé acharné
    coordination_factor: float = 0.05  # poids d'un négatif pris dans 2 campagnes synchrones
    reciprocity_beta: float = 1.0  # anti-complaisance : la part de dons rendus ne compte pas (expérience 8)
    close_supporter_factor: float = 0.1  # vote d'un proche pour son créateur, en battle
    battle_stake: float = 0.05


DEFAULT_RULES = AuraRules()


def _clamp(x: float, lo: float, hi: float) -> float:
    return max(lo, min(hi, x))


def anchoring(positive_gifts_in_domain: int, rules: AuraRules = DEFAULT_RULES) -> float:
    """Poids d'un don négatif selon l'ancrage du donneur dans le domaine (0 → 1)."""
    return _clamp(positive_gifts_in_domain / rules.anchoring_gifts, 0.0, 1.0)


def gift_weight(
    points: float,
    *,
    giver_verified: bool,
    giver_aura: float,
    watched_ratio: float,
    reciprocity_overlap: float = 0.0,
    positive_gifts_in_domain: int = 0,
    harassment_flag: bool = False,
    coordination_flag: bool = False,
    rules: AuraRules = DEFAULT_RULES,
    epsilon: float = 0.1,
    artist: float = 1.0,
    dilution: float = 1.0,
) -> float:
    """Poids réel d'un don, signé. Un compte non vérifié pèse 0.

    `artist` et `dilution` : les facteurs du don sans budget (`artist_factor`, `dilution_factor`), 1 par défaut.
    """
    if not giver_verified:
        return 0.0
    attention = 1.0 if watched_ratio >= 0.7 else 0.3
    weight = points * (epsilon + max(giver_aura, 0.0)) * attention * artist * dilution
    weight *= 1 - rules.reciprocity_beta * _clamp(reciprocity_overlap, 0.0, 1.0)
    if points < 0:
        weight *= anchoring(positive_gifts_in_domain, rules)
        if harassment_flag:
            weight *= rules.harassment_factor
        if coordination_flag:
            weight *= rules.coordination_factor
    return weight


# ---------------------------------------------------------------------------
# Don sans budget
# Rien n'est refusé au-delà des seuils : chaque point pèse simplement moins.
# ---------------------------------------------------------------------------

WORK_CAP = 5  # points au plus d'un même membre sur une même œuvre, pour toujours, dans un seul sens
# En battle, 5 points à partager entre les œuvres : 4 à l'une, il en reste 1 pour l'autre. Rien ne s'y retire (le
# négatif se donne ailleurs, il ne compte pas dans un vote).
BATTLE_BUDGET = 5
BURST_DAYS = 7  # chez un même artiste, le + comme le − se comptent sur 7 jours glissants (une rafale)
BURST_KNEE = 25.0  # au-delà de 25 points en 7 jours chez un même artiste, dans un même sens, chaque point pèse moins
DILUTION_DAYS = 7
DILUTION_REF = 15.0  # au-delà de 15 points donnés en 7 jours, tous artistes confondus, chaque don pèse moins
RECIPROCITY_DAYS = 91  # les dons comptés pour la réciprocité (érosion de l'aura : 13 semaines)
# Le harcèlement se repère à sa forme, pas à son volume (expérience 9) :
RELENTLESS_WEEKS = 3  # acharnement : du négatif sur la même personne 3 semaines de suite…
RELENTLESS_SHARE = 0.5  # … et plus de la moitié de ses dons négatifs vers elle
CAMPAIGN_HOURS = 7.0  # campagne synchrone : au moins 8 dons négatifs sur une même personne en 7 h…
CAMPAIGN_MIN = 8
CAMPAIGN_DENSITY = 4.0  # … 4 fois plus serrés que s'ils étaient étalés sur la semaine
CAMPAIGN_WEEKS = 7  # deux campagnes en 7 semaines : le négatif de ceux qui y ont pris part ne pèse presque plus


def battle_room(given_elsewhere: float) -> int:
    """Ce qu'un membre peut mettre au plus sur une œuvre de battle : le budget, moins ce qu'il a donné aux autres
    œuvres de la battle (en valeur absolue)."""
    return max(0, min(WORK_CAP, BATTLE_BUDGET - round(given_elsewhere)))


def work_gift_problem(already: float, points: int, cap: int = WORK_CAP) -> str | None:
    """Ce qui empêche ce don sur cette œuvre, ou `None`. `already` : ce que le membre y a déjà donné, signé ;
    `cap` : ce qu'il peut y mettre au plus (moins de 5 en battle, quand une partie du budget est sur l'autre œuvre)."""
    if points == 0:
        return tr("Un don d'aura ne peut pas être nul.")
    if already and (already > 0) != (points > 0):
        return tr("Tu as déjà donné dans l'autre sens à cette œuvre : reprends d'abord ton aura.")
    room = cap - abs(already)
    if room <= 0:
        if cap < WORK_CAP:
            return tr(
                "Tes {n} points du duel sont déjà donnés : reprends-en sur l'autre œuvre pour en donner ici.",
                n=BATTLE_BUDGET,
            )
        return tr("Tu as déjà donné {n} points à cette œuvre, le maximum.", n=WORK_CAP)
    if abs(points) > room:
        if room > 1:
            return tr("Il te reste {n} points à donner à cette œuvre.", n=f"{room:g}")
        return tr("Il te reste {n} point à donner à cette œuvre.", n=f"{room:g}")
    return None


def decreasing(prior: float, points: float, knee: float) -> float:
    """1 tant que le total reste sous le seuil ; au-delà, seuil / total (la moitié au double, le quart au quadruple)."""
    total = max(prior, 0.0) + abs(points)
    return 1.0 if total <= knee else knee / total


def artist_factor(points: float, same_sign_last_days: float) -> float:
    """Chez un même artiste, le + comme le − ne sont freinés qu'en rafale : rien ne s'accumule pour toujours.

    `same_sign_last_days` : les points déjà donnés à cet artiste dans le même sens sur les 7 derniers jours.
    """
    return decreasing(same_sign_last_days, points, BURST_KNEE)


def dilution_factor(points_last_days: float, points: float) -> float:
    """Dilution invisible : qui donne énormément pèse à sa juste part, sans qu'aucun don soit refusé."""
    return decreasing(points_last_days, points, DILUTION_REF)


def reciprocity_overlap[K: Hashable](given: Mapping[K, float], share_back: Mapping[K, float]) -> float:
    """Part de mes dons « rendus » : pour chaque créateur, le minimum entre ma part vers lui et sa part vers moi.

    `given` : mes points positifs par créateur ; `share_back` : pour chacun, la part de ses propres dons qui me revient.
    """
    total = sum(p for p in given.values() if p > 0)
    if total <= 0:
        return 0.0
    overlap = sum(min(p / total, share_back.get(c, 0.0)) for c, p in given.items() if p > 0)
    return _clamp(overlap, 0.0, 1.0)


def is_relentless(negative_weeks: set[int], to_target: int, negatives: int) -> bool:
    """Acharnement : du négatif sur la même personne chacune des 3 dernières semaines (0 = celle en cours),
    et plus de la moitié de ses dons négatifs (`to_target` sur `negatives`) vers elle."""
    if negatives <= 0 or not set(range(RELENTLESS_WEEKS)) <= negative_weeks:
        return False
    return to_target / negatives > RELENTLESS_SHARE


def campaign_givers[K: Hashable](gifts: Sequence[tuple[K, float]], period_hours: float = 7 * 24.0) -> set[K]:
    """Les donneurs d'une campagne synchrone dans une période : `gifts` = (donneur, heure du don dans la période).

    Vide si la fenêtre de 7 h la plus dense compte moins de 8 dons, ou n'est pas 4 fois plus dense que le hasard.
    """
    ordered = sorted(gifts, key=lambda g: g[1])
    best, start, best_range = 0, 0, (0, 0)
    for i, (_, at) in enumerate(ordered):
        while ordered[start][1] < at - CAMPAIGN_HOURS:
            start += 1
        if i - start + 1 > best:
            best, best_range = i - start + 1, (start, i)
    expected = len(ordered) * CAMPAIGN_HOURS / period_hours
    if best < CAMPAIGN_MIN or best < CAMPAIGN_DENSITY * expected:
        return set()
    first, last = best_range
    return {giver for giver, _ in ordered[first : last + 1]}


def is_coordinated[K: Hashable](giver: K, weekly_gifts: Sequence[Sequence[tuple[K, float]]]) -> bool:
    """Pris dans deux campagnes synchrones au moins sur les 7 dernières semaines (une liste de dons par semaine)."""
    return sum(giver in campaign_givers(week) for week in weekly_gifts[:CAMPAIGN_WEEKS]) >= 2


def battle_vote_weight(base_weight: float, *, is_close_supporter: bool, rules: AuraRules = DEFAULT_RULES) -> float:
    """En battle, le vote d'un proche (abonné, ancien abonné récent, gros donateur) pour son créateur pèse ×0,1."""
    return base_weight * (rules.close_supporter_factor if is_close_supporter else 1.0)


def duel_votes[K: Hashable](
    judges: Iterable[Mapping[K, tuple[float, float]]], budget: float = BATTLE_BUDGET
) -> dict[K, float]:
    """Ce que chaque œuvre d'un duel a reçu du public. `judges` : pour chaque juge, (points, poids) par œuvre.

    Le partage d'un juge est respecté : 4 points à l'une et 1 à l'autre comptent toujours 80 % et 20 %. Son poids, lui,
    vaut pour tout son vote : le plus faible de ses deux dons (un proche pèse dix fois moins, une œuvre à peine regardée
    aussi pèse moins), sans quoi l'écran montrerait un autre choix que le sien. Un juge pèse au plus `budget` points,
    même s'il en a donné plus en dehors du duel."""
    received: dict[K, float] = {}
    for votes in judges:
        cast = {work: (points, weight) for work, (points, weight) in votes.items() if points > 0}
        total = sum(points for points, _ in cast.values())
        if total <= 0:
            continue
        per_point = min(max(weight, 0.0) / points for points, weight in cast.values())
        share = per_point * min(1.0, budget / total)
        for work, (points, _) in cast.items():
            received[work] = received.get(work, 0.0) + points * share
    return received


def battle_stake(share: float, participants: int, *, consented: bool = True, rules: AuraRules = DEFAULT_RULES) -> float:
    """Enjeu proportionnel : 0,05 × (n·part − 1). Sans consentement explicite (battle engagée par la communauté) :
    gain seulement, jamais de perte."""
    if participants < 2:
        raise ValueError("Une battle réunit au moins 2 participants.")
    stake = rules.battle_stake * (participants * share - 1)
    return stake if consented else max(0.0, stake)


def display_aura(weight_sum: float, epsilon: float = 0.1) -> int:
    """Aura affichée : un point donné par un membre qui a tout regardé vaut 1."""
    return round(weight_sum / epsilon)


def is_contested(plus: float, minus: float, threshold: float = 0.3) -> bool:
    """« Contesté » : beaucoup de + ET de − (le négatif atteint au moins 30 % du positif). Seuil initial, à calibrer."""
    return plus > 0 and minus > 0 and minus >= threshold * plus


# ---------------------------------------------------------------------------
# Aura des créateurs
# ---------------------------------------------------------------------------

HALF_LIFE_DAYS = 91.0  # érosion : un don compte moitié moins après 13 semaines
NEGATIVE_WEIGHT = 0.5  # η : poids du négatif dans l'aura du créateur
# Aura normalisée (part de celle du sommet du domaine) → paliers 1 à 12. Le palier 8 garde le seuil de 0,30.
PALIER_THRESHOLDS = (0.0, 0.02, 0.04, 0.07, 0.11, 0.16, 0.22, 0.30, 0.42, 0.55, 0.70, 0.85)
PEER_THRESHOLD = 0.30  # un donneur dont l'aura dans le domaine atteint ce seuil compte parmi les « pairs »


@dataclass(frozen=True, slots=True)
class ReceivedGift:
    """Un don reçu par un créateur, vu par les règles : poids signé et âge."""

    giver_id: Hashable
    creator_id: Hashable
    weight: float
    age_days: float


def decay(age_days: float, half_life_days: float = HALF_LIFE_DAYS) -> float:
    return float(0.5 ** (max(age_days, 0.0) / half_life_days))


def raw_score(positive: float, negative: float) -> float:
    """S = log(1 + P) − η·log(1 + N) : un seul contenu viral n'écrase pas tout, le négatif pèse moitié."""
    return log1p(max(positive, 0.0)) - NEGATIVE_WEIGHT * log1p(max(negative, 0.0))


def domain_auras(gifts: list[ReceivedGift], keep: Callable[[Hashable], bool] | None = None) -> dict[Hashable, float]:
    """Aura de chaque créateur d'un domaine, normalisée dans [−1, 1] par le meilleur score du domaine.

    `keep`, s'il est fourni, est un prédicat sur l'identifiant du donneur : seuls ses dons comptent
    (utile pour séparer l'aura des pairs de celle du public).
    """
    positive: dict[Hashable, float] = {}
    negative: dict[Hashable, float] = {}
    for g in gifts:
        if keep is not None and not keep(g.giver_id):
            continue
        w = g.weight * decay(g.age_days)
        if w >= 0:
            positive[g.creator_id] = positive.get(g.creator_id, 0.0) + w
        else:
            negative[g.creator_id] = negative.get(g.creator_id, 0.0) - w
    creators = set(positive) | set(negative)
    scores = {c: raw_score(positive.get(c, 0.0), negative.get(c, 0.0)) for c in creators}
    top = max((abs(s) for s in scores.values()), default=0.0)
    if top == 0:
        return {c: 0.0 for c in creators}
    return {c: s / top for c, s in scores.items()}


def palier(aura: float) -> int:
    """Palier de 1 à 12 (1 = débutant, 12 = sommet du domaine)."""
    level = 1
    for i, threshold in enumerate(PALIER_THRESHOLDS, start=1):
        if aura >= threshold:
            level = i
    return level


TALENT_RATIO = 2.0  # l'aura des pairs doit valoir au moins le double de celle du public


def is_new_talent(from_peers: float, from_public: float) -> bool:
    """Nouveau talent : ses pairs le reconnaissent nettement plus que le public (ARCHITECTURE, onglet Créatif)."""
    return from_peers > 0 and from_peers >= TALENT_RATIO * max(from_public, 0.0)


def level_label(aura: float) -> str:
    """Niveau lisible pour la distinction pairs / public."""
    if aura >= 0.5:
        return "Élevée"
    if aura >= 0.15:
        return "Moyenne"
    if aura > 0:
        return "Naissante"
    return "Aucune"


def trend_percent(now: float, week_ago: float) -> float | None:
    """Tendance sur 7 jours, en pourcentage. `None` quand il n'y avait rien il y a une semaine."""
    if week_ago <= 0:
        return None
    return round((now - week_ago) / week_ago * 100, 1)


# ---------------------------------------------------------------------------
# Battles
# ---------------------------------------------------------------------------

CLOSE_WINDOW_DAYS = 90
CLOSE_MIN_GIFTS = 3
CLOSE_MIN_SHARE = 0.30
BATTLE_STAKE_SCALE = 10.0  # enjeu → poids d'aura (0,05 ≈ 5 points d'aura affichés) ; calibrage initial


def is_close_supporter(
    gifts_to_creator: int, points_to_creator: float, points_total: float, *, is_follower: bool = False
) -> bool:
    """« Proche » d'un créateur : un abonné, ou au moins 3 dons et 30 % de ses points vers lui sur 90 jours."""
    if is_follower:
        return True
    if gifts_to_creator < CLOSE_MIN_GIFTS or points_total <= 0:
        return False
    return points_to_creator / points_total >= CLOSE_MIN_SHARE


def battle_stake_weight(stake: float) -> float:
    return stake * BATTLE_STAKE_SCALE

"""Règles pures de la modération (sans base ni réseau) : l'ordre de la file et les actions permises.

L'ordre de la file ne décide de rien : il dit seulement quel dossier un humain regarde en premier.
  1. la gravité du motif le plus grave signalé ;
  2. le nombre de signaleurs DIFFÉRENTS et VÉRIFIÉS : une campagne de faux comptes ne fait rien remonter ;
  3. l'ancienneté : à gravité égale, le plus vieux dossier d'abord.
"""

from collections import Counter
from dataclasses import dataclass
from datetime import datetime, timedelta

from app.core.i18n import tr

SEVERITY = {
    "illegal": 5,
    "harassment": 4,
    "inappropriate": 3,
    "impersonation": 3,
    "rights": 2,
    "spam": 1,
    "product_placement": 1,
    "other": 1,
    "bug": 0,
}

# Ce qu'une décision peut faire, selon ce qui est visé.
ACTIONS = {
    "work": {"warn", "mask", "remove", "restore", "dismiss", "blur"},
    "account": {"warn", "suspend", "restore", "dismiss"},
    # Un son signalé pour ses droits est coupé dès le signalement : classer sans suite le rend.
    "sound": {"warn", "mask", "remove", "restore", "dismiss"},
    # Un message signalé : le retirer de sa conversation, ou viser son auteur.
    "message": {"warn", "remove", "suspend", "dismiss"},
}
SUSPENSION_MAX_DAYS = 365
STATEMENT_MIN = 20  # une motivation, pas un mot
APPEAL_WINDOW = timedelta(days=183)  # six mois pour contester (DSA, art. 20)
# Ce qui se conteste : tout ce qui retire, masque, suspend ou avertit. Rendre ou classer ne fait grief à personne.
CONTESTABLE = {"warn", "mask", "remove", "suspend", "blur"}


@dataclass(frozen=True)
class Signal:
    reason: str
    reporter: object
    reporter_verified: bool
    at: datetime


def severity(signals: list[Signal]) -> int:
    return max((SEVERITY.get(s.reason, 1) for s in signals), default=0)


def verified_reporters(signals: list[Signal]) -> int:
    return len({s.reporter for s in signals if s.reporter_verified})


def priority_key(signals: list[Signal]) -> tuple[int, int, datetime]:
    """Clé de tri croissante : le dossier le plus urgent en tête."""
    oldest = min(s.at for s in signals)
    return (-severity(signals), -verified_reporters(signals), oldest)


def check_decision(kind: str, action: str, *, days: int | None, rule: str, statement: str) -> str | None:
    """None si la décision est recevable, sinon la raison du refus (lisible)."""
    if action not in ACTIONS.get(kind, set()):
        return tr("Cette action ne s'applique pas à ce qui est visé.")
    if action == "suspend" and not (days and 1 <= days <= SUSPENSION_MAX_DAYS):
        return tr("Une suspension dure de 1 à {n} jours.", n=SUSPENSION_MAX_DAYS)
    if action != "suspend" and days is not None:
        return tr("Seule une suspension a une durée.")
    if action != "dismiss" and not rule.strip():
        return tr("Indique la règle ou la loi appliquée.")
    if len(statement.strip()) < STATEMENT_MIN:
        return tr("Motive la décision en une phrase au moins : l'auteur la lira.")
    return None


def check_appeal(action: str, *, decided_at: datetime, now: datetime, superseded: bool, statement: str) -> str | None:
    """None si l'auteur peut contester cette décision maintenant, sinon la raison du refus."""
    if action not in CONTESTABLE:
        return tr("Cette décision ne te retire rien : il n'y a rien à contester.")
    if superseded:
        return tr("Une décision plus récente a remplacé celle-ci.")
    if now > decided_at + APPEAL_WINDOW:
        return tr("Le délai de six mois pour contester est passé.")
    if len(statement.strip()) < STATEMENT_MIN:
        return tr("Explique en une phrase au moins pourquoi la décision te paraît injuste.")
    return None


def check_settlement(*, handler: object, decider: object, author: object, response: str) -> str | None:
    """Un recours est examiné par un autre que celui qui a décidé (DSA, art. 20, §6), et jamais par l'auteur."""
    if handler == decider:
        return tr("Un autre modérateur doit examiner ce recours : c'est toi qui as décidé.")
    if handler == author:
        return tr("Tu ne peux pas trancher sur ton propre recours.")
    if len(response.strip()) < STATEMENT_MIN:
        return tr("Motive l'issue du recours en une phrase au moins : l'auteur la lira.")
    return None


# ─── Rapport de transparence (DSA, art. 15 et 24) : des comptes, jamais des noms ───


def median(values: list[float]) -> float | None:
    if not values:
        return None
    ordered = sorted(values)
    middle = len(ordered) // 2
    return ordered[middle] if len(ordered) % 2 else (ordered[middle - 1] + ordered[middle]) / 2


def counts(values: list[str]) -> dict[str, int]:
    """Comptes triés par clé : un rapport se compare d'une période à l'autre."""
    return dict(sorted(Counter(values).items()))


def first_report_before(
    report_times: list[datetime], decided_at: datetime, previous: datetime | None
) -> datetime | None:
    """Le signalement qui a ouvert le dossier tranché par une décision : le plus ancien reçu après la décision
    précédente sur la même cible (ou depuis toujours) et avant celle-ci."""
    opened = [t for t in report_times if t <= decided_at and (previous is None or t > previous)]
    return min(opened, default=None)

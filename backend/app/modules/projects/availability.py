"""Disponibilité d'un profil pro : choisie (quand, rythme, pour quels projets), puis dite en une phrase."""

from datetime import UTC, date, datetime

from app.modules.projects.schemas import Compensation, Rhythm

_MONTHS = (
    "janvier",
    "février",
    "mars",
    "avril",
    "mai",
    "juin",
    "juillet",
    "août",
    "septembre",
    "octobre",
    "novembre",
    "décembre",
)
_RHYTHMS = {Rhythm.WEEKDAYS: "en semaine", Rhythm.WEEKEND: "le week-end", Rhythm.EVENINGS: "le soir"}
_TERMS = {Compensation.PAID: "rémunéré", Compensation.VOLUNTEER: "bénévole", Compensation.EXCHANGE: "échange"}


def this_month(today: date | None = None) -> str:
    today = today or datetime.now(UTC).date()
    return f"{today.year:04d}-{today.month:02d}"


def is_available_now(available: bool, available_from: str, today: date | None = None) -> bool:
    """Disponible maintenant : sans mois de départ, ou ce mois-ci est arrivé."""
    return available and (not available_from or available_from <= this_month(today))


def phrase(
    available: bool, available_from: str, rhythms: list[str], terms: list[str], today: date | None = None
) -> str:
    """« Disponible dès mars · le week-end · rémunéré ou échange » ; vide si la personne n'est pas disponible."""
    if not available:
        return ""
    today = today or datetime.now(UTC).date()
    if is_available_now(available, available_from, today):
        parts = ["Disponible maintenant"]
    else:
        year, month = (int(p) for p in available_from.split("-"))
        when = _MONTHS[month - 1] + ("" if year == today.year else f" {year}")
        parts = [f"Disponible dès {when}"]
    rhythm_words = [_RHYTHMS[Rhythm(r)] for r in Rhythm if r.value in rhythms]
    if rhythm_words:
        parts.append(", ".join(rhythm_words))
    term_words = [_TERMS[Compensation(t)] for t in Compensation if t.value in terms]
    if term_words:
        parts.append(" ou ".join(term_words))
    return " · ".join(parts)

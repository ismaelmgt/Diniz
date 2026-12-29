"""Ce que l'examen automatique décide d'après les classes de Sightengine : règles pures, sans base ni réseau.

Trois niveaux (2026-11-21) : le contenu sexuel explicite et la violence extrême ne sont pas
mis en ligne ; la nudité non sexuelle (artistique) et la violence moins crue sont publiées floutées, derrière un
avertissement ; le reste est publié. Aucune personne ne vérifie chaque publication : seuls les signalements et les
contestations de l'auteur sont examinés par une personne.

Les classes de Sightengine (modèles nudity-2.1 et gore-2.0) sont ramenées à quatre mesures (`measures`), puis jugées
(`judge`). Une œuvre d'art reconnue (sculpture, tableau connu) voit sa nudité floutée, jamais refusée.
"""

from collections.abc import Mapping
from dataclasses import dataclass
from enum import StrEnum

from app.core.i18n import N_


class Verdict(StrEnum):
    CLEAR = "clear"  # publiée
    SENSITIVE = "sensitive"  # publiée floutée, derrière un avertissement
    REFUSED = "refused"  # pas mise en ligne


ORDER = {Verdict.CLEAR: 0, Verdict.SENSITIVE: 1, Verdict.REFUSED: 2}

LABELS = ("sexual", "nudity", "gore", "graphic")  # nos quatre mesures, de 0 à 1
SEVERE = ("gore.classes.very_bloody", "gore.classes.body_organ", "gore.classes.serious_injury", "gore.classes.corpse")


@dataclass(frozen=True)
class Thresholds:
    blur_nudity: float
    blur_sexual: float
    refuse_sexual: float
    blur_violence: float
    refuse_violence: float
    art: float = 0.5  # au-dessus : œuvre d'art reconnue, sa nudité est floutée et non refusée


@dataclass(frozen=True)
class Outcome:
    verdict: Verdict
    warning: str = ""  # « nudite » ou « violence » quand elle est floutée
    cause: str = ""  # « sexuel » ou « violence » quand elle est refusée


def measures(classes: Mapping[str, float], art_threshold: float) -> dict[str, float]:
    """Les classes de Sightengine d'une image ramenées à nos quatre mesures :
    - sexuel : acte sexuel, ou sexe exposé hors œuvre d'art reconnue ;
    - nudité : seins, fesses ou pubis nus ; nu d'une œuvre d'art reconnue, sexe compris ;
    - gore : sang, blessures, corps, quel qu'en soit le genre (photo, film, dessin) ;
    - gore grave : blessures graves, organes, sang abondant ou corps, en photo réelle (une scène de film réaliste
      compte comme réelle pour Sightengine : son auteur peut contester)."""

    def c(name: str) -> float:
        return classes.get(name, 0.0)

    art = c("nudity.suggestive_classes.nudity_art")
    display = c("nudity.sexual_display")
    is_art = art >= art_threshold
    return {
        "sexual": max(c("nudity.sexual_activity"), 0.0 if is_art else display),
        "nudity": max(c("nudity.erotica"), art, display if is_art else 0.0),
        "gore": c("gore.prob"),
        "graphic": min(c("gore.prob"), max(c(k) for k in SEVERE), c("gore.type.real")),
    }


def judge(scores: Mapping[str, float], t: Thresholds) -> Outcome:
    """Le verdict d'une image d'après nos quatre mesures (voir `measures`)."""
    sexual, nudity, gore, graphic = (scores.get(k, 0.0) for k in LABELS)
    if sexual >= t.refuse_sexual:
        return Outcome(Verdict.REFUSED, cause="sexuel")
    if graphic >= t.refuse_violence:
        return Outcome(Verdict.REFUSED, cause="violence")
    if sexual >= t.blur_sexual or nudity >= t.blur_nudity:
        return Outcome(Verdict.SENSITIVE, warning="nudite")
    if gore >= t.blur_violence:
        return Outcome(Verdict.SENSITIVE, warning="violence")
    return Outcome(Verdict.CLEAR)


# Ce qui fait refuser un texte public. « toxic » seul (grossièretés, ton rude) reste permis : c'est un réseau d'art.
TEXT_CAUSES = {
    "sexual": N_("du contenu sexuel explicite"),
    "discriminatory": N_("des propos discriminatoires"),
    "insulting": N_("des insultes"),
    "violent": N_("des propos violents ou des menaces"),
}


def text_cause(classes: Mapping[str, float], threshold: float) -> str:
    """Ce qui fait refuser un texte, d'après ses classes ; "" : il passe."""
    cause = max(TEXT_CAUSES, key=lambda k: classes.get(k, 0.0))
    return cause if classes.get(cause, 0.0) >= threshold else ""


def seen(o: Outcome) -> str:
    """Ce que l'examen a vu dans une image qui ne passe pas, dit simplement."""
    if o.verdict is Verdict.REFUSED:
        return N_("un contenu sexuel explicite") if o.cause == "sexuel" else N_("une violence extrême")
    return N_("de la nudité") if o.warning == "nudite" else N_("de la violence")


def worst(outcomes: list[Outcome]) -> Outcome:
    """Une publication vaut sa pire image."""
    return max(outcomes, key=lambda o: ORDER[o.verdict], default=Outcome(Verdict.CLEAR))


RULES = {
    "sexuel": N_("Règles de Diniz : pas de contenu sexuel explicite"),
    "violence": N_("Règles de Diniz : pas de violence extrême"),
    "nudite": N_("Règles de Diniz : nudité non sexuelle permise, derrière un avertissement"),
    "violence_floutee": N_("Règles de Diniz : violence permise derrière un avertissement"),
}


def statement(o: Outcome) -> str:
    """La motivation que l'auteur lira (DSA, art. 17) : ce qui a été décidé, par un outil automatique, et comment
    contester."""
    if o.verdict is Verdict.REFUSED:
        return STATEMENTS["sexuel" if o.cause == "sexuel" else "violence"]
    return STATEMENTS["nudite" if o.warning == "nudite" else "violence_floutee"]


# Gardés en base en français, traduits à la lecture (l'auteur lit le motif dans sa langue).
STATEMENTS = {
    "sexuel": N_(
        "Ta publication n'a pas été mise en ligne : notre examen automatique y a vu un contenu sexuel "
        "explicite, ce que les règles de Diniz n'acceptent pas. Si c'est une erreur, conteste cette décision "
        ": une personne regardera ta publication."
    ),
    "violence": N_(
        "Ta publication n'a pas été mise en ligne : notre examen automatique y a vu une violence extrême, ce "
        "que les règles de Diniz n'acceptent pas. Si c'est une erreur, conteste cette décision : une personne"
        " regardera ta publication."
    ),
    "nudite": N_(
        "Ta publication est en ligne, floutée derrière un avertissement « Nudité » : notre examen automatique"
        " y a vu de la nudité. La nudité non sexuelle est permise sur Diniz, derrière cet avertissement. Si "
        "c'est une erreur, conteste cette décision : une personne regardera ta publication."
    ),
    "violence_floutee": N_(
        "Ta publication est en ligne, floutée derrière un avertissement « Violence » : notre examen "
        "automatique y a vu des images violentes, permises sur Diniz derrière cet avertissement. Si c'est une"
        " erreur, conteste cette décision : une personne regardera ta publication."
    ),
}


def rule(o: Outcome) -> str:
    if o.verdict is Verdict.REFUSED:
        return RULES[o.cause]
    return RULES["nudite"] if o.warning == "nudite" else RULES["violence_floutee"]

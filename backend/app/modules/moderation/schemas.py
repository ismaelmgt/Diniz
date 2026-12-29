import uuid
from datetime import datetime
from enum import StrEnum

from pydantic import BaseModel, Field

from app.modules.content.schemas import ContentOut, ModerationState
from app.modules.identity.schemas import AccountOut
from app.modules.reports.schemas import ReportReason, ReportRecord


class TargetKind(StrEnum):
    WORK = "work"
    ACCOUNT = "account"
    SOUND = "sound"
    MESSAGE = "message"  # un message privé signalé : la décision porte sur son auteur (avertir, suspendre)


class ModerationAction(StrEnum):
    WARN = "warn"  # avertir, sans rien retirer
    MASK = "mask"  # œuvre masquée le temps de l'examen
    REMOVE = "remove"  # œuvre retirée, contraire aux règles
    SUSPEND = "suspend"  # compte suspendu pour une durée
    RESTORE = "restore"  # œuvre rendue (ou défloutée), ou suspension levée
    BLUR = "blur"  # œuvre floutée derrière un avertissement : permise, mais sensible
    DISMISS = "dismiss"  # classé sans suite


class CaseOut(BaseModel):
    """Un dossier de la file : tous les signalements ouverts sur une même cible."""

    target_kind: TargetKind
    target: str = Field(description="Id de l'œuvre, ou identifiant du compte")
    target_label: str
    reasons: list[ReportReason] = Field(description="Motifs signalés, du plus grave au moins grave")
    severity: int = Field(description="Gravité du motif le plus grave, de 0 à 5")
    reports: int = Field(description="Signalements ouverts")
    verified_reporters: int = Field(description="Signaleurs différents et vérifiés")
    in_review: bool = Field(description="Un modérateur a pris le dossier")
    oldest_at: datetime


class DecisionIn(BaseModel):
    target_kind: TargetKind
    target: str = Field(max_length=64)
    action: ModerationAction
    reason: ReportReason
    rule: str = Field(default="", max_length=120, description="Article des règles ou texte de loi appliqué")
    statement: str = Field(max_length=2000, description="Motivation, telle que l'auteur la lira")
    days: int | None = Field(default=None, description="Durée d'une suspension, de 1 à 365 jours")


class DecisionOut(BaseModel):
    id: uuid.UUID
    target_kind: TargetKind
    target: str
    target_label: str
    action: ModerationAction
    reason: ReportReason
    rule: str
    statement: str
    days: int | None
    moderator_id: uuid.UUID
    automated: bool = Field(description="Vrai : prise par l'examen automatique, sans personne (on peut la contester)")
    report_count: int = Field(description="Signalements tranchés par cette décision")
    created_at: datetime


class CaseDetailOut(BaseModel):
    """Tout ce qu'il faut pour décider : la cible telle quelle, les signalements, les décisions passées."""

    target_kind: TargetKind
    target: str
    target_label: str
    work: ContentOut | None = Field(default=None, description="L'œuvre, même masquée ou retirée")
    work_state: ModerationState | None = None
    account: AccountOut | None = Field(default=None, description="Le compte visé, ou l'auteur de l'œuvre")
    suspended_until: datetime | None = None
    message_text: str | None = Field(
        default=None, description="Message signalé : son texte, ou ce qu'en garde le signalement s'il a disparu"
    )
    reports: list[ReportRecord]
    decisions: list[DecisionOut]


class TemplateOut(BaseModel):
    """Une motivation type : règle et phrase déjà écrites pour un motif, que le modérateur peut changer. Gardée telle
    quelle, elle est traduite à la lecture (l'auteur la lit dans sa langue)."""

    key: str
    label: str = Field(description="Le nom court du motif, sur la puce")
    kinds: list[TargetKind]
    actions: list[ModerationAction]
    reason: ReportReason
    rule: str
    statement: str


class TemplatesOut(BaseModel):
    decisions: list[TemplateOut]
    appeal_upheld: str = Field(description="Réponse type d'un recours rejeté")
    appeal_overturned: str = Field(description="Réponse type d'un recours qui aboutit")


class SuspendedOut(BaseModel):
    """Un compte suspendu en ce moment, avec la décision qui l'a suspendu."""

    handle: str
    display_name: str
    until: datetime
    decision: DecisionOut | None = Field(description="La dernière suspension décidée ; vide si elle est introuvable")
    appeal_open: bool = Field(description="Un recours contre cette suspension attend d'être tranché")


class JournalOut(BaseModel):
    """Une décision du journal de l'équipe : qui a décidé (identifiant d'équipe, vide pour l'examen automatique)."""

    decision: DecisionOut
    moderator_handle: str


class ProblemOut(BaseModel):
    """Un problème de l'app signalé par un membre (un bug) : rien à décider, seulement à voir."""

    id: uuid.UUID
    reason: ReportReason
    details: str
    reporter_handle: str
    created_at: datetime


class AppealOutcome(StrEnum):
    UPHELD = "upheld"  # la décision est maintenue
    OVERTURNED = "overturned"  # la décision est levée : œuvre rendue, suspension levée


class AppealOut(BaseModel):
    """Un recours, tel que l'auteur le lit : sa demande, puis l'issue motivée. Jamais le nom du modérateur."""

    decision_id: uuid.UUID
    statement: str
    created_at: datetime
    outcome: AppealOutcome | None = Field(description="Vide tant que le recours est en examen")
    status: str = Field(
        default="pending", description="pending (en examen), upheld (maintenue) ou overturned (levée) ; jamais vide"
    )
    response: str = Field(description="Motivation de l'issue ; vide tant que le recours est en examen")
    decided_at: datetime | None


class NoticeRole(StrEnum):
    AUTHOR = "author"
    REPORTER = "reporter"


class NoticeOut(BaseModel):
    """Ce qu'un compte prévenu peut lire d'une décision. L'auteur lit tout (DSA, art. 17) ; un signaleur lit la
    suite donnée, sans la motivation (DSA, art. 16). Ni l'un ni l'autre ne voit qui a modéré, ni qui a signalé."""

    decision_id: uuid.UUID
    role: NoticeRole
    target_kind: TargetKind
    target_label: str
    action: ModerationAction
    reason: ReportReason
    rule: str = Field(description="Règle ou loi appliquée ; vide pour un signaleur")
    statement: str = Field(description="Motivation ; vide pour un signaleur")
    days: int = Field(default=0, description="Durée d'une suspension, en jours ; 0 sinon")
    automated: bool = Field(
        description="Vrai : prise par l'examen automatique ; un recours est examiné par une personne"
    )
    created_at: datetime
    contestable: bool = Field(
        default=False, description="Auteur : il peut contester maintenant (rien de contesté encore, délai qui court)"
    )
    appeal_until: datetime = Field(description="Fin du délai pour contester (six mois après la décision)")
    appeals: list[AppealOut] = Field(
        default_factory=list, description="Auteur : son recours (au plus un), s'il en a fait un"
    )


class AppealIn(BaseModel):
    statement: str = Field(max_length=2000, description="Pourquoi la décision paraît injuste à l'auteur")


class AppealCaseOut(BaseModel):
    """Pour l'équipe : le recours, la décision contestée et tout le dossier."""

    appeal: AppealOut
    decision: DecisionOut
    case: CaseDetailOut
    can_settle: bool = Field(description="Faux pour celui qui a pris la décision : un autre doit examiner")


class AppealSettleIn(BaseModel):
    outcome: AppealOutcome
    response: str = Field(max_length=2000, description="Motivation de l'issue, que l'auteur lira")


class ContactOut(BaseModel):
    """Points de contact uniques (DSA, art. 11 et 12). Une adresse lue par une personne, en plus du signalement
    dans l'app."""

    users_email: str = Field(description="Pour les utilisateurs ; vide tant qu'elle n'est pas choisie")
    authorities_email: str = Field(description="Pour les autorités des États membres, la Commission et le Comité")
    languages: list[str] = Field(description="Langues dans lesquelles on peut nous écrire")
    report_in_app: bool = Field(description="On peut aussi signaler une œuvre ou un compte depuis l'app")


class NoticeStats(BaseModel):
    total: int
    by_reason: dict[str, int]
    by_kind: dict[str, int]
    reporters: int = Field(description="Comptes différents ayant signalé")
    from_trusted_flaggers: int = Field(description="Signaleurs de confiance (art. 22) : aucun n'est désigné")


class DecisionStats(BaseModel):
    total: int
    by_action: dict[str, int]
    by_reason: dict[str, int]
    by_action_and_reason: dict[str, dict[str, int]]
    on_own_initiative: int = Field(description="Décisions prises sans signalement")
    automated: int = Field(description="Décisions prises par l'examen automatique, sans personne")
    suspensions: int
    median_hours_to_decision: float | None = Field(description="Du premier signalement à la décision")


class AppealStats(BaseModel):
    filed: int = Field(description="Recours déposés pendant la période")
    settled: int = Field(description="Recours tranchés pendant la période")
    upheld: int
    overturned: int
    pending: int = Field(description="Recours encore en examen à la fin de la période")
    median_days_to_settle: float | None


class TransparencyOut(BaseModel):
    """Rapport de transparence d'une période : des comptes, jamais un nom, un identifiant ni un contenu."""

    since: datetime
    until: datetime
    generated_at: datetime
    notices: NoticeStats
    decisions: DecisionStats
    appeals: AppealStats
    to_complete: list[str] = Field(description="Ce que l'app ne compte pas et qu'il faut ajouter à la main")

import uuid
from datetime import UTC, datetime

from sqlalchemy import Boolean, ForeignKey, Integer, String, Text, Uuid
from sqlalchemy.orm import Mapped, mapped_column

from app.core.db import Base, UTCDateTime


def _now() -> datetime:
    return datetime.now(UTC)


class Decision(Base):
    """Une décision de modération, motivée (DSA, art. 17) et jamais effacée : c'est l'historique de qui a décidé quoi,
    sur quoi, en vertu de quelle règle. Une décision ultérieure (rendre l'œuvre, lever la suspension) s'y ajoute."""

    __tablename__ = "moderation_decisions"

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    target_kind: Mapped[str] = mapped_column(String(10))  # work ou account
    target: Mapped[str] = mapped_column(String(64), index=True)  # id de l'œuvre, ou identifiant du compte
    target_label: Mapped[str] = mapped_column(String(80), default="")
    action: Mapped[str] = mapped_column(String(10))
    reason: Mapped[str] = mapped_column(String(20))
    rule: Mapped[str] = mapped_column(String(120), default="")  # article des règles ou texte de loi appliqué
    statement: Mapped[str] = mapped_column(Text, default="")  # la motivation, telle que l'auteur la lira
    days: Mapped[int | None] = mapped_column(Integer, nullable=True)  # durée d'une suspension
    moderator_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"))
    # Toujours faux pour l'instant : aucune décision n'est prise par une machine (à déclarer au DSA sinon).
    automated: Mapped[bool] = mapped_column(Boolean, default=False)
    report_count: Mapped[int] = mapped_column(Integer, default=0)
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now, index=True)


class Notice(Base):
    """Qui a été prévenu d'une décision, et à quel titre : l'auteur (lit la motivation entière) ou un signaleur
    (lit la suite donnée). C'est aussi ce qui ouvre la lecture de la décision à ce compte, et à lui seul."""

    __tablename__ = "moderation_notices"

    decision_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("moderation_decisions.id"), primary_key=True)
    account_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), primary_key=True)
    role: Mapped[str] = mapped_column(String(10))  # author ou reporter
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)


class Appeal(Base):
    """Un recours contre une décision (DSA, art. 20) : un par décision, examiné par un autre modérateur que celui qui
    a décidé. Jamais effacé, comme la décision elle-même."""

    __tablename__ = "moderation_appeals"

    decision_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("moderation_decisions.id"), primary_key=True)
    account_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    statement: Mapped[str] = mapped_column(Text)  # ce que l'auteur oppose à la décision
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now, index=True)
    outcome: Mapped[str | None] = mapped_column(String(10), nullable=True)  # upheld ou overturned ; vide : ouvert
    handler_id: Mapped[uuid.UUID | None] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), nullable=True)
    response: Mapped[str] = mapped_column(Text, default="")  # la motivation de l'issue, que l'auteur lira
    decided_at: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True)
    # Décision « rendre » prise quand le recours aboutit.
    reversal_id: Mapped[uuid.UUID | None] = mapped_column(Uuid, ForeignKey("moderation_decisions.id"), nullable=True)


class Check(Base):
    """Une décision de l'examen automatique revue par une personne et laissée telle quelle (« elle tient »). Une
    correction, elle, est une nouvelle décision. Sans ligne ici ni décision plus récente, elle reste à revoir."""

    __tablename__ = "moderation_checks"

    decision_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("moderation_decisions.id"), primary_key=True)
    moderator_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"))
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)

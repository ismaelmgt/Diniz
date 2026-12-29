import uuid
from datetime import UTC, datetime

from sqlalchemy import Boolean, Float, ForeignKey, Integer, String, Text, UniqueConstraint, Uuid
from sqlalchemy.orm import Mapped, mapped_column

from app.core.db import Base, UTCDateTime


def _now() -> datetime:
    return datetime.now(UTC)


class Notification(Base):
    """Une ligne d'activité pour son destinataire. Jamais de relance pour faire revenir (ARCHITECTURE)."""

    __tablename__ = "notifications"

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    recipient_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    kind: Mapped[str] = mapped_column(String(24))
    # Comptes à l'origine, du plus récent au plus ancien (l'aura reçue est regroupée par œuvre et par heure).
    actor_ids: Mapped[str] = mapped_column(Text, default="")
    content_id: Mapped[uuid.UUID | None] = mapped_column(Uuid, nullable=True)
    title: Mapped[str] = mapped_column(String(160), default="")  # titre de l'œuvre ou thème, figé à l'envoi
    ref_id: Mapped[str] = mapped_column(String(40), default="")  # battle ou appel concerné
    points: Mapped[float] = mapped_column(Float, default=0.0)
    rank: Mapped[int] = mapped_column(Integer, default=0)
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now, index=True)
    read: Mapped[bool] = mapped_column(Boolean, default=False)


class WeeklyMailRun(Base):
    """Une semaine dont le résumé par mail est parti (« 2026-W48 ») : un redémarrage du serveur le dimanche soir ne
    l'envoie pas deux fois."""

    __tablename__ = "notification_weekly_runs"

    week: Mapped[str] = mapped_column(String(8), primary_key=True)
    sent_at: Mapped[datetime] = mapped_column(UTCDateTime())


class NotificationSetting(Base):
    """Choix d'un compte pour un type de notification ; sans ligne, la valeur par défaut s'applique."""

    __tablename__ = "notification_settings"
    __table_args__ = (UniqueConstraint("account_id", "kind"),)

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    account_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    kind: Mapped[str] = mapped_column(String(24))
    enabled: Mapped[bool] = mapped_column(Boolean)

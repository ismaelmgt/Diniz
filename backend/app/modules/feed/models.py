import uuid
from datetime import UTC, datetime

from sqlalchemy import Float, ForeignKey, Integer, String, UniqueConstraint, Uuid
from sqlalchemy.orm import Mapped, mapped_column

from app.core.db import Base, UTCDateTime


def _now() -> datetime:
    return datetime.now(UTC)


class FeedHide(Base):
    """« Pas pour moi » : `account` ne veut plus voir cette œuvre dans ses fils. Elle reste sur le profil de son
    auteur, dans les salons et partout ailleurs."""

    __tablename__ = "feed_hides"
    __table_args__ = (UniqueConstraint("account_id", "content_id"),)

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    account_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    content_id: Mapped[uuid.UUID] = mapped_column(Uuid, index=True)
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)


class FeedServing(Base):
    """Une œuvre servie dans un fil : à qui, dans quel fil, à quelle place, pourquoi (classée, exploration, nouveau
    créateur, abonnement, déjà vue, ordre récent) et par quel classement (formule, modèle, récent).

    Avec les vues et les dons, c'est le jeu d'entraînement du modèle : les œuvres d'exploration, montrées sans l'avis du
    classement, le gardent honnête. Gardé `feed_journal_days` jours ; effacé avec le compte."""

    __tablename__ = "feed_servings"

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    account_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    content_id: Mapped[uuid.UUID] = mapped_column(Uuid, index=True)
    mode: Mapped[str] = mapped_column(String(12))
    position: Mapped[int] = mapped_column(Integer)
    slot: Mapped[str] = mapped_column(String(12))
    ranker: Mapped[str] = mapped_column(String(10))
    score: Mapped[float] = mapped_column(Float, default=0.0)
    batch_id: Mapped[uuid.UUID] = mapped_column(Uuid)
    served_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now, index=True)


class FeedRelay(Base):
    """Un relais : `account` fait passer l'œuvre d'un autre dans le « Pour toi » de ses abonnés, avec « relayé par »
    dessus. L'œuvre ne bouge pas : elle reste à son auteur. Effacé avec le compte qui relaie."""

    __tablename__ = "feed_relays"
    __table_args__ = (UniqueConstraint("account_id", "content_id"),)

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    account_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    content_id: Mapped[uuid.UUID] = mapped_column(Uuid, index=True)
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now, index=True)

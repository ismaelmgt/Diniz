import uuid
from datetime import UTC, datetime

from sqlalchemy import ForeignKey, UniqueConstraint, Uuid
from sqlalchemy.orm import Mapped, mapped_column

from app.core.db import Base, UTCDateTime


def _now() -> datetime:
    return datetime.now(UTC)


class Follow(Base):
    """Un abonnement : `follower` suit `followee`. Le nombre d'abonnés n'est jamais mis en avant (ARCHITECTURE)."""

    __tablename__ = "follows"
    __table_args__ = (UniqueConstraint("follower_id", "followee_id"),)

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    follower_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    followee_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)


class FollowRequest(Base):
    """Demande d'abonnement à un profil privé, en attente de la réponse du créateur."""

    __tablename__ = "follow_requests"
    __table_args__ = (UniqueConstraint("requester_id", "target_id"),)

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    requester_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    target_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)


class Block(Base):
    """`blocker` bloque `blocked` : plus d'abonnement, de don, de défi ni de profil entre eux, dans les deux sens."""

    __tablename__ = "blocks"
    __table_args__ = (UniqueConstraint("blocker_id", "blocked_id"),)

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    blocker_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    blocked_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)


class Mute(Base):
    """`muter` ne veut plus voir les œuvres de `muted` dans ses fils. Rien d'autre ne change : l'artiste n'en sait
    rien, son profil reste ouvert, l'abonnement éventuel demeure."""

    __tablename__ = "mutes"
    __table_args__ = (UniqueConstraint("muter_id", "muted_id"),)

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    muter_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    muted_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)

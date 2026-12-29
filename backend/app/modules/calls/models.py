import uuid
from datetime import UTC, datetime

from sqlalchemy import Float, ForeignKey, Integer, String, UniqueConstraint, Uuid
from sqlalchemy.orm import Mapped, mapped_column

from app.core.db import Base, UTCDateTime


def _now() -> datetime:
    return datetime.now(UTC)


class Call(Base):
    """Appel à œuvres d'un salon : ouvert à tous les créateurs, noms visibles (simulation, expérience 5)."""

    __tablename__ = "calls"

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    domain: Mapped[str] = mapped_column(String(20), index=True)
    theme: Mapped[str] = mapped_column(String(80))
    created_by: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    status: Mapped[str] = mapped_column(String(10), default="open", index=True)  # open → closed
    ends_at: Mapped[datetime] = mapped_column(UTCDateTime(), index=True)
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)


class CallEntry(Base):
    __tablename__ = "call_entries"
    __table_args__ = (UniqueConstraint("call_id", "creator_id"),)

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    call_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("calls.id"), index=True)
    creator_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"))
    content_id: Mapped[uuid.UUID] = mapped_column(Uuid, index=True)
    score: Mapped[float] = mapped_column(Float, default=0.0)  # points pondérés, calculés à la clôture
    rank: Mapped[int] = mapped_column(Integer, default=0)
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)


class CallVote(Base):
    """Points de réserve donnés à une participation. Ils désignent le palmarès et ne comptent pas dans l'aura."""

    __tablename__ = "call_votes"

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    call_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("calls.id"), index=True)
    entry_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("call_entries.id"), index=True)
    voter_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    points: Mapped[int] = mapped_column(Integer)
    weight: Mapped[float] = mapped_column(Float)
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)

import uuid
from datetime import UTC, datetime

from sqlalchemy import ForeignKey, String, Text, Uuid
from sqlalchemy.orm import Mapped, mapped_column

from app.core.db import Base, UTCDateTime


def _now() -> datetime:
    return datetime.now(UTC)


class Report(Base):
    """Un signalement : une œuvre, un compte ou un problème de l'app. Lu par l'équipe, jamais public."""

    __tablename__ = "reports"

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    reporter_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    kind: Mapped[str] = mapped_column(String(10))
    target: Mapped[str] = mapped_column(String(64), default="")
    target_label: Mapped[str] = mapped_column(String(80), default="")
    reason: Mapped[str] = mapped_column(String(20))
    details: Mapped[str] = mapped_column(Text, default="")
    status: Mapped[str] = mapped_column(String(10), default="received")
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)

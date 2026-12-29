import uuid
from datetime import UTC, datetime

from sqlalchemy import ForeignKey, UniqueConstraint, Uuid
from sqlalchemy.orm import Mapped, mapped_column

from app.core.db import Base, UTCDateTime


class EchoSave(Base):
    """Un écho enregistré : rangé à part des œuvres, dans la catégorie Échos des Enregistrés. Privé."""

    __tablename__ = "echo_saves"
    __table_args__ = (UniqueConstraint("account_id", "content_id"),)

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    account_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    content_id: Mapped[uuid.UUID] = mapped_column(Uuid, index=True)
    saved_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=lambda: datetime.now(UTC))

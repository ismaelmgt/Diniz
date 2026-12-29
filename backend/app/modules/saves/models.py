import uuid
from datetime import UTC, datetime

from sqlalchemy import ForeignKey, Integer, String, UniqueConstraint, Uuid
from sqlalchemy.orm import Mapped, mapped_column

from app.core.db import Base, UTCDateTime


def _now() -> datetime:
    return datetime.now(UTC)


class SavedWork(Base):
    """Une œuvre enregistrée : elle est dans « Tous mes enregistrements ». Privé, jamais compté publiquement."""

    __tablename__ = "saved_works"
    __table_args__ = (UniqueConstraint("account_id", "content_id"),)

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    account_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    content_id: Mapped[uuid.UUID] = mapped_column(Uuid, index=True)
    saved_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)


class SaveCollection(Base):
    """Une collection d'enregistrements (« Lumière de nuit »), comme une playlist."""

    __tablename__ = "save_collections"

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    account_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    name: Mapped[str] = mapped_column(String(60))
    position: Mapped[int] = mapped_column(Integer, default=0)
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)


class SaveCollectionItem(Base):
    """Une œuvre rangée dans une collection ; elle reste aussi dans « Tous mes enregistrements »."""

    __tablename__ = "save_collection_items"
    __table_args__ = (UniqueConstraint("collection_id", "content_id"),)

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    collection_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("save_collections.id"), index=True)
    content_id: Mapped[uuid.UUID] = mapped_column(Uuid, index=True)
    added_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)

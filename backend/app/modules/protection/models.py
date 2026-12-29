import uuid
from datetime import UTC, datetime

from sqlalchemy import Boolean, ForeignKey, Integer, String, Text, Uuid
from sqlalchemy.orm import Mapped, mapped_column

from app.core.db import Base, UTCDateTime


class ProtectionSetting(Base):
    """Le réglage « Protéger chaque publication » d'un compte. Sans ligne : activé (le réglage par défaut)."""

    __tablename__ = "protection_settings"

    account_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), primary_key=True)
    enabled: Mapped[bool] = mapped_column(Boolean, default=True)
    updated_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=lambda: datetime.now(UTC))


class ProtectedMedia(Base):
    """Un fichier publié d'une œuvre, inscrit (ou en attente de l'être) dans KHIS Rights : son empreinte, le titre et
    la date. L'œuvre elle-même ne part jamais. Sans réponse du registre, la ligne attend : on réessaie plus tard."""

    __tablename__ = "protected_media"

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    content_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("content_items.id"), index=True)
    account_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    media_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("media_assets.id"))
    position: Mapped[int] = mapped_column(Integer)
    sha256: Mapped[str] = mapped_column(String(64), index=True)
    title: Mapped[str] = mapped_column(Text)
    kind: Mapped[str] = mapped_column(String(10))
    state: Mapped[str] = mapped_column(String(12), default="pending", index=True)  # pending | registered
    attempts: Mapped[int] = mapped_column(Integer, default=0)
    rights_work_id: Mapped[str] = mapped_column(String(64), default="")
    registered_at: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True)
    tree_size: Mapped[int] = mapped_column(Integer, default=0)
    root_hash: Mapped[str] = mapped_column(String(64), default="")
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=lambda: datetime.now(UTC))

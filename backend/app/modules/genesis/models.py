import uuid
from datetime import UTC, datetime

from sqlalchemy import Float, ForeignKey, String, UniqueConstraint, Uuid
from sqlalchemy.orm import Mapped, mapped_column

from app.core.db import Base, UTCDateTime


def _now() -> datetime:
    return datetime.now(UTC)


class Genesis(Base):
    """La naissance d'une œuvre : une suite de fragments (essais, brouillons, répétitions) qu'un artiste montre pendant
    qu'il crée. Le jour où l'œuvre est publiée, la Genèse s'y attache pour toujours (`content_id`)."""

    __tablename__ = "geneses"

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    owner_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    title: Mapped[str] = mapped_column(String(80))
    content_id: Mapped[uuid.UUID | None] = mapped_column(Uuid, nullable=True, index=True)
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)
    attached_at: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True)


class GenesisFragment(Base):
    """Un fragment : une photo ou une courte vidéo, et un mot. Daté, et scellé sur KHIS Rights quand le registre
    répond (son empreinte prouve l'antériorité)."""

    __tablename__ = "genesis_fragments"

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    genesis_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("geneses.id"), index=True)
    owner_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    media_id: Mapped[uuid.UUID] = mapped_column(Uuid)
    note: Mapped[str] = mapped_column(String(140), default="")
    sha256: Mapped[str] = mapped_column(String(64), default="")
    rights_work_id: Mapped[str] = mapped_column(String(80), default="")
    sealed_at: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True)
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now, index=True)
    # Un morceau de la bibliothèque libre joué sur la story, à partir de `sound_start` secondes ; `None` : aucun.
    sound_track_id: Mapped[uuid.UUID | None] = mapped_column(Uuid, nullable=True)
    sound_start: Mapped[float] = mapped_column(Float, default=0.0, server_default="0")


class GenesisView(Base):
    """Un fragment vu : la vignette de l'artiste perd son contour dans la rangée de Messages."""

    __tablename__ = "genesis_views"
    __table_args__ = (UniqueConstraint("fragment_id", "viewer_id"),)

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    fragment_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("genesis_fragments.id"), index=True)
    viewer_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    seen_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)

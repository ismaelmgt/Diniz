import uuid
from datetime import UTC, datetime

from sqlalchemy import Float, Integer, String, UniqueConstraint, Uuid
from sqlalchemy.orm import Mapped, mapped_column

from app.core.db import Base, UTCDateTime


def _now() -> datetime:
    return datetime.now(UTC)


class MusicTrack(Base):
    """Un morceau trouvé dans la bibliothèque libre : ce qu'il faut pour le créditer et le retrouver (le son reste
    chez sa source)."""

    __tablename__ = "music_tracks"

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True)
    provider: Mapped[str] = mapped_column(String(20))
    provider_id: Mapped[str] = mapped_column(String(300), unique=True)
    title: Mapped[str] = mapped_column(String(200))
    artist: Mapped[str] = mapped_column(String(200))
    license: Mapped[str] = mapped_column(String(20))
    source_url: Mapped[str] = mapped_column(String(600))
    audio_url: Mapped[str] = mapped_column(String(800))
    duration: Mapped[float] = mapped_column(Float, default=0)
    genre: Mapped[str] = mapped_column(String(80), default="")
    updated_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)


class ContentMusicCredit(Base):
    """Un morceau de la bibliothèque utilisé par une œuvre : son crédit s'affiche sur l'œuvre."""

    __tablename__ = "content_music_credits"
    __table_args__ = (UniqueConstraint("content_id", "track_id"),)

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    content_id: Mapped[uuid.UUID] = mapped_column(Uuid, index=True)
    track_id: Mapped[uuid.UUID] = mapped_column(Uuid, index=True)
    position: Mapped[int] = mapped_column(Integer, default=0)

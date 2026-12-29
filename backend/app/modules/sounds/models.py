import uuid
from datetime import UTC, datetime

from sqlalchemy import Boolean, Float, ForeignKey, String, Uuid
from sqlalchemy.orm import Mapped, mapped_column

from app.core.db import Base, UTCDateTime


def _now() -> datetime:
    return datetime.now(UTC)


class Sound(Base):
    """Un son à soi (une voix, une musique, n'importe quoi), né avec l'œuvre où il a été publié la première fois : les
    autres peuvent le reprendre tant qu'il est ouvert, son nom reste sur chaque œuvre qui le reprend."""

    __tablename__ = "sounds"

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    author_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    content_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("content_items.id"), index=True)
    media_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("media_assets.id"))
    name: Mapped[str] = mapped_column(String(80))
    is_open: Mapped[bool] = mapped_column(Boolean, default=True)
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)


class ContentSound(Base):
    """Une œuvre et le son qu'elle porte : l'originale ou une reprise. `detached` : l'auteur du son en a retiré son nom
    (l'œuvre reste, sans lien vers lui)."""

    __tablename__ = "content_sounds"

    content_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("content_items.id"), primary_key=True)
    sound_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("sounds.id"), primary_key=True, index=True)
    detached: Mapped[bool] = mapped_column(Boolean, default=False)
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now, index=True)


class SoundDuration(Base):
    """La durée d'un son, mesurée une fois (sa page et la liste des sons l'affichent)."""

    __tablename__ = "sound_durations"

    sound_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("sounds.id"), primary_key=True)
    seconds: Mapped[float] = mapped_column(Float)


class SoundModeration(Base):
    """Un son coupé : le temps de l'examen d'un signalement de droits (`masked`), ou retiré après examen (`removed`).
    Table à part : rien n'est effacé, un son rendu revient tel quel."""

    __tablename__ = "sound_moderation"

    sound_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("sounds.id"), primary_key=True)
    state: Mapped[str] = mapped_column(String(10))
    decided_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)

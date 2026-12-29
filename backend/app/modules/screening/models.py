import uuid
from datetime import UTC, datetime

from sqlalchemy import JSON, String, Uuid
from sqlalchemy.orm import Mapped, mapped_column

from app.core.db import Base, UTCDateTime


def _now() -> datetime:
    return datetime.now(UTC)


class MediaScan(Base):
    """Un examen automatique d'un média : par quel outil, quelle version, quand, avec quels scores et quel verdict.
    Jamais effacé : c'est la trace des audits (un média est réexaminé quand un détecteur change)."""

    __tablename__ = "screening_scans"

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    media_id: Mapped[uuid.UUID] = mapped_column(Uuid, index=True)
    tool: Mapped[str] = mapped_column(String(60))
    version: Mapped[str] = mapped_column(String(40), index=True)
    verdict: Mapped[str] = mapped_column(String(12))
    scores: Mapped[dict[str, float]] = mapped_column(JSON, default=dict)
    scanned_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now, index=True)


class ScreenedImage(Base):
    """Une image déjà examinée, par l'empreinte de son fichier (SHA-256) : la même image ne repart pas au service
    d'examen tant que ses détecteurs n'ont pas changé. Rien de l'image n'est gardé, seulement ses classes."""

    __tablename__ = "screening_images"

    fingerprint: Mapped[str] = mapped_column(String(64), primary_key=True)
    version: Mapped[str] = mapped_column(String(40), primary_key=True)
    classes: Mapped[dict[str, float]] = mapped_column(JSON, default=dict)
    seen_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)

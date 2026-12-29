import uuid
from datetime import UTC, datetime

from sqlalchemy import LargeBinary, String, Uuid
from sqlalchemy.orm import Mapped, mapped_column

from app.core.db import Base, UTCDateTime


def _now() -> datetime:
    return datetime.now(UTC)


class Fingerprint(Base):
    """L'empreinte d'un média, pour le reconnaître une fois transformé : les codes de son son, les points clés de son
    image (ou de quelques images d'une vidéo). Calculée une fois, à la première comparaison ; refaite si le moteur
    change de version. Rien du média lui-même n'y est gardé."""

    __tablename__ = "fingerprints"

    media_id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True)
    engine: Mapped[str] = mapped_column(String(10))
    # Codes et instants du son (tableaux numpy compressés) ; vide sans son.
    sound: Mapped[bytes] = mapped_column(LargeBinary, default=b"")
    # Points clés des images (une photo, ou une image toutes les 2 s d'une vidéo) ; vide sans image.
    images: Mapped[bytes] = mapped_column(LargeBinary, default=b"")
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)

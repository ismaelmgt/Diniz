import uuid
from datetime import UTC, datetime

from sqlalchemy import LargeBinary, String, Uuid
from sqlalchemy.orm import Mapped, mapped_column

from app.core.db import Base, UTCDateTime


def _now() -> datetime:
    return datetime.now(UTC)


class ContentMeaning(Base):
    """Le sens d'une œuvre, lu par le service de sens (`sens/`) dans ses images et son texte : un
    vecteur, qui ne permet ni de refaire l'œuvre ni de savoir qui l'a vue. Sert à n'opposer en battle que des œuvres de
    même thème. Calculé une fois ; refait si le modèle change ; effacé avec l'œuvre (app/core/references.py)."""

    __tablename__ = "content_meanings"

    content_id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True)
    model: Mapped[str] = mapped_column(String(60))
    state: Mapped[str] = mapped_column(String(10))  # pret, ou echec (rien à lire, ou le service a refusé)
    # float32, normé (longueur 1) ; vide en échec.
    vector: Mapped[bytes] = mapped_column(LargeBinary, default=b"")
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)

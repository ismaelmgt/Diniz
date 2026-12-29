import uuid
from datetime import UTC, datetime

from sqlalchemy import ForeignKey, String, Text, Uuid
from sqlalchemy.orm import Mapped, mapped_column

from app.core.db import Base, UTCDateTime


def _now() -> datetime:
    return datetime.now(UTC)


class Stream(Base):
    """Un direct : un artiste filme son atelier pour ses abonnés (pas de commentaires). Diffusé par LiveKit, dans la
    salle `live-<id>` ; il parle peut-être d'une œuvre en cours (`genesis_id`, son titre gardé à part)."""

    __tablename__ = "streams"

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    owner_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    genesis_id: Mapped[uuid.UUID | None] = mapped_column(Uuid, nullable=True)
    title: Mapped[str] = mapped_column(String(80), default="")
    started_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now, index=True)
    ended_at: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True)
    # Sa rediffusion : la story faite de l'enregistrement de l'artiste ; vide : aucune.
    replay_fragment_id: Mapped[uuid.UUID | None] = mapped_column(Uuid, nullable=True)
    # Chiffré de bout en bout : la clé publique ML-DSA-65 de l'artiste (base64), qui signe la clé du direct qu'il
    # remet à chacun de ceux qui regardent ; le serveur ne voit jamais cette clé. Vide : direct non chiffré.
    signing_key: Mapped[str] = mapped_column(Text, default="")

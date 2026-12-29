import uuid
from datetime import UTC, datetime

from sqlalchemy import Float, ForeignKey, String, Uuid
from sqlalchemy.orm import Mapped, mapped_column

from app.core.db import Base, UTCDateTime


class AuraGift(Base):
    """Registre des dons : chaque don est un événement immuable (ARCHITECTURE section 4)."""

    __tablename__ = "aura_gifts"

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    giver_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    content_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("content_items.id"), index=True)
    creator_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    domain: Mapped[str] = mapped_column(String(20), index=True)
    points: Mapped[float] = mapped_column(Float)  # signé : + ou −, avant pondération
    cost: Mapped[float] = mapped_column(Float)  # points donnés, en valeur absolue (l'ancien coût de budget)
    weight: Mapped[float] = mapped_column(Float)  # poids calculé par les règles d'aura
    watched_ratio: Mapped[float] = mapped_column(Float)
    week: Mapped[str] = mapped_column(String(8), index=True)  # semaine ISO, ex. 2026-W47
    # « gift » : don d'un utilisateur ; « battle_stake » : enjeu gagné ou perdu à la clôture d'une battle.
    source: Mapped[str] = mapped_column(String(16), default="gift")
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=lambda: datetime.now(UTC))

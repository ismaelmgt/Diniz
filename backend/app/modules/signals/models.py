import uuid
from datetime import UTC, datetime

from sqlalchemy import Float, ForeignKey, Integer, String, Uuid
from sqlalchemy.orm import Mapped, mapped_column

from app.core.db import Base, UTCDateTime


def _now() -> datetime:
    return datetime.now(UTC)


class WorkView(Base):
    """Une œuvre affichée à quelqu'un : surface, position, temps passé et part regardée.

    C'est le futur jeu d'entraînement du modèle de recommandation (ARCHITECTURE section 5). Les dons d'aura, eux, sont déjà dans
    le registre de l'aura : le modèle les relie aux visionnages par l'œuvre et le compte.
    """

    __tablename__ = "signal_work_views"

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    account_id: Mapped[uuid.UUID | None] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    content_id: Mapped[uuid.UUID] = mapped_column(Uuid, index=True)
    surface: Mapped[str] = mapped_column(String(20), index=True)
    position: Mapped[int] = mapped_column(Integer)
    dwell_ms: Mapped[int] = mapped_column(Integer)
    watched_ratio: Mapped[float] = mapped_column(Float)
    seen_at: Mapped[datetime] = mapped_column(UTCDateTime(), index=True)
    received_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)

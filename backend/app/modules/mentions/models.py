import uuid
from datetime import datetime

from sqlalchemy import ForeignKey, Uuid
from sqlalchemy.orm import Mapped, mapped_column

from app.core.db import Base, UTCDateTime


class MentionView(Base):
    """Quand j'ai regardé mes Mentions pour la dernière fois : ce qui est arrivé depuis est nouveau (le point)."""

    __tablename__ = "mention_views"

    account_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), primary_key=True)
    seen_at: Mapped[datetime] = mapped_column(UTCDateTime())

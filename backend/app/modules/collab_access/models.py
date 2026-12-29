import uuid
from datetime import UTC, datetime

from sqlalchemy import ForeignKey, String, Uuid
from sqlalchemy.orm import Mapped, mapped_column

from app.core.db import Base, UTCDateTime


class CollabAccess(Base):
    """Le droit d'un compte à Collab : la fin de son abonnement en cours, et son invitation offerte.

    `until` est tenu à jour par le module store (chaque achat vérifié, chaque notification d'Apple). L'invitation
    offerte : un compte sans abonnement rejoint gratuitement un seul projet, celui où il est invité ; une fois la place
    prise (`guest_project_id`), elle ne revient plus, même s'il quitte le projet.
    """

    __tablename__ = "collab_access"

    account_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), primary_key=True)
    until: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True)
    plan: Mapped[str] = mapped_column(String(10), default="")  # mensuel | annuel
    platform: Mapped[str] = mapped_column(String(10), default="")  # apple | google
    guest_project_id: Mapped[uuid.UUID | None] = mapped_column(Uuid, nullable=True)
    guest_taken_at: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True)
    updated_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=lambda: datetime.now(UTC))

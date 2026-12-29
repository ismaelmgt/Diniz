import uuid
from datetime import UTC, datetime

from sqlalchemy import ForeignKey, String, UniqueConstraint, Uuid
from sqlalchemy.orm import Mapped, mapped_column

from app.core.db import Base, UTCDateTime


class StoreTransaction(Base):
    """Un achat vérifié (App Store ou Google Play) et le compte auquel il est rattaché.

    Une transaction ne sert qu'une fois : l'unicité (boutique, identifiant) refuse un achat rejoué. Un abonnement
    renouvelé chez Apple est une nouvelle transaction (même `original_transaction_id`) ; chez Google, le même jeton
    d'achat, relu à chaque fois. Jamais effacée : c'est la trace comptable de l'achat.
    """

    __tablename__ = "store_transactions"
    __table_args__ = (UniqueConstraint("platform", "transaction_id"),)

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    platform: Mapped[str] = mapped_column(String(10))  # apple | google
    # Apple : transactionId. Google : l'empreinte SHA-256 du jeton d'achat (le jeton lui-même n'est pas gardé).
    transaction_id: Mapped[str] = mapped_column(String(128))
    original_transaction_id: Mapped[str] = mapped_column(String(128), index=True)
    account_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    product_id: Mapped[str] = mapped_column(String(64))
    kind: Mapped[str] = mapped_column(String(12))  # subscription | licence
    environment: Mapped[str] = mapped_column(String(12))  # Production | Sandbox | Xcode
    order_id: Mapped[str] = mapped_column(String(64), default="")
    purchased_at: Mapped[datetime] = mapped_column(UTCDateTime())
    expires_at: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True)
    revoked_at: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True)
    state: Mapped[str] = mapped_column(String(10), default="active")  # active | refunded
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=lambda: datetime.now(UTC))
    updated_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=lambda: datetime.now(UTC))

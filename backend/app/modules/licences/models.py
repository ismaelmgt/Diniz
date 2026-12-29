import uuid
from datetime import UTC, datetime

from sqlalchemy import Boolean, ForeignKey, Integer, String, Text, Uuid
from sqlalchemy.orm import Mapped, mapped_column

from app.core.db import Base, UTCDateTime


def _now() -> datetime:
    return datetime.now(UTC)


class LicenceOffer(Base):
    """L'offre de licence d'une œuvre (son, film ou photo) : un palier personnel, un palier commercial. Vide : pas
    de licence de ce genre. Sans ligne : rien n'est en vente (le réglage par défaut)."""

    __tablename__ = "licence_offers"

    content_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("content_items.id"), primary_key=True)
    personal_tier: Mapped[str] = mapped_column(String(8), default="")  # p299 | p499 | p999
    commercial_tier: Mapped[str] = mapped_column(String(8), default="")  # c1999 | c4999 | c9999
    updated_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)


class LicenceConsent(Base):
    """Un co-auteur accepte la vente de l'offre en cours. Changer l'offre efface les accords : chacun la relit."""

    __tablename__ = "licence_consents"

    content_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("content_items.id"), primary_key=True)
    account_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), primary_key=True)
    consented_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)


class LicenceSeller(Base):
    """Un créateur a déclaré avoir 18 ans ou plus : il peut vendre des licences. Gardé avec sa date."""

    __tablename__ = "licence_sellers"

    account_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), primary_key=True)
    adult: Mapped[bool] = mapped_column(Boolean, default=True)
    declared_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)


class Licence(Base):
    """Une licence achetée : son numéro (DZ-AAAA-NNNNNN), l'œuvre telle qu'elle était (titre, auteurs, fichier), et
    son inscription à KHIS Rights. L'acheteur la garde même si l'œuvre est retirée ensuite : rien n'y désigne l'œuvre
    par une clé, et son fichier original reste."""

    __tablename__ = "licences"

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    number: Mapped[str] = mapped_column(String(20), unique=True)
    content_id: Mapped[uuid.UUID] = mapped_column(Uuid, index=True)
    buyer_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    kind: Mapped[str] = mapped_column(String(12))  # personal | commercial
    tier: Mapped[str] = mapped_column(String(8))
    product_id: Mapped[str] = mapped_column(String(64))
    price_cents: Mapped[int] = mapped_column(Integer)
    platform: Mapped[str] = mapped_column(String(10))  # apple | google
    store_transaction_id: Mapped[uuid.UUID] = mapped_column(Uuid, index=True)
    title: Mapped[str] = mapped_column(Text)
    work_kind: Mapped[str] = mapped_column(String(8))  # son | film | photo
    authors: Mapped[str] = mapped_column(Text)  # les noms affichés, dans l'ordre
    credit_line: Mapped[str] = mapped_column(Text)
    file_media_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("media_assets.id"))
    cover_media_id: Mapped[uuid.UUID | None] = mapped_column(Uuid, ForeignKey("media_assets.id"), nullable=True)
    sha256: Mapped[str] = mapped_column(String(64), default="")
    rights_state: Mapped[str] = mapped_column(String(12), default="off")  # off | pending | registered
    rights_attempts: Mapped[int] = mapped_column(Integer, default=0)
    rights_work_id: Mapped[str] = mapped_column(String(64), default="")
    registered_at: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True)
    tree_size: Mapped[int] = mapped_column(Integer, default=0)
    root_hash: Mapped[str] = mapped_column(String(64), default="")
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now, index=True)


class LicenceRevenue(Base):
    """Une ligne de revenus d'une vente : la part d'un créateur, celle de Diniz, celle d'Apple ou de Google.
    Les parts font exactement le prix. Jamais effacée : c'est la trace comptable de la vente."""

    __tablename__ = "licence_revenue"

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    licence_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("licences.id"), index=True)
    account_id: Mapped[uuid.UUID | None] = mapped_column(
        Uuid, ForeignKey("identity_accounts.id"), nullable=True, index=True
    )  # vide : DINIZ, ou la boutique
    role: Mapped[str] = mapped_column(String(10))  # creator | diniz | store
    amount_cents: Mapped[int] = mapped_column(Integer)
    month: Mapped[str] = mapped_column(String(7), index=True)  # AAAA-MM, à l'heure de Paris
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)

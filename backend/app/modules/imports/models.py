import uuid
from datetime import UTC, datetime

from sqlalchemy import Boolean, ForeignKey, String, Text, UniqueConstraint, Uuid
from sqlalchemy.orm import Mapped, mapped_column

from app.core.db import Base, UTCDateTime


def _now() -> datetime:
    return datetime.now(UTC)


class ImportItem(Base):
    """Un média tiré d'une archive (Instagram), en attente : le créateur choisit de le publier ou non."""

    __tablename__ = "import_items"
    # Le même fichier de la même archive n'est importé qu'une fois par compte.
    __table_args__ = (UniqueConstraint("account_id", "source", "source_key"),)

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    account_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    source: Mapped[str] = mapped_column(String(20))
    source_key: Mapped[str] = mapped_column(String(300))
    media_id: Mapped[uuid.UUID] = mapped_column(Uuid)
    # Médias suivants d'un carrousel, séparés par des virgules.
    extra_media_ids: Mapped[str] = mapped_column(Text, default="")
    # Faux quand la date est celle de l'archive (format HTML) et non celle de la publication.
    dated: Mapped[bool] = mapped_column(Boolean, default=True)
    # Œuvre créée à la publication : tant qu'elle existe, la même publication n'est pas réimportée.
    content_id: Mapped[uuid.UUID | None] = mapped_column(Uuid, nullable=True)
    caption: Mapped[str] = mapped_column(Text, default="")
    taken_at: Mapped[datetime] = mapped_column(UTCDateTime())
    # Publié ou écarté : il quitte la liste. Un nouvel envoi de l'archive le repropose s'il n'est plus sur DINIZ.
    done: Mapped[bool] = mapped_column(Boolean, default=False)
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)

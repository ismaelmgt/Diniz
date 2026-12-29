import uuid
from datetime import UTC, datetime

from sqlalchemy import ForeignKey, Integer, String, Text, Uuid
from sqlalchemy.orm import Mapped, mapped_column

from app.core.db import Base, UTCDateTime


class MediaAsset(Base):
    """Fichier envoyé par un créateur : image ou vidéo, avec ce que l'on sait en extraire."""

    __tablename__ = "media_assets"

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    owner_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    kind: Mapped[str] = mapped_column(String(10))  # image | video
    mime: Mapped[str] = mapped_column(String(40))
    storage_key: Mapped[str] = mapped_column(String(80), unique=True)
    size_bytes: Mapped[int] = mapped_column(Integer)
    width: Mapped[int] = mapped_column(Integer, default=0)
    height: Mapped[int] = mapped_column(Integer, default=0)
    dominant_color: Mapped[str] = mapped_column(String(7), default="")
    # Photos : version d'affichage (WebP réduit) ; vide pour les vidéos, les sons et les anciennes photos.
    display_key: Mapped[str] = mapped_column(String(80), default="")
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=lambda: datetime.now(UTC))


class UploadSession(Base):
    """Un envoi par morceaux : déclaré (type, taille, empreinte), rempli morceau par morceau, puis vérifié.

    On peut demander où il en est et reprendre là où il s'est arrêté. Une fois fini, il devient un média.
    """

    __tablename__ = "media_uploads"

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    owner_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    mime: Mapped[str] = mapped_column(String(40))
    size: Mapped[int] = mapped_column(Integer)
    sha256: Mapped[str] = mapped_column(String(64), index=True)
    received: Mapped[int] = mapped_column(Integer, default=0)
    state: Mapped[str] = mapped_column(String(10), default="en_envoi")  # en_envoi | pret | echec
    failure: Mapped[str] = mapped_column(String(120), default="")
    media_id: Mapped[uuid.UUID | None] = mapped_column(Uuid, ForeignKey("media_assets.id"), nullable=True)
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=lambda: datetime.now(UTC))
    updated_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=lambda: datetime.now(UTC), index=True)


class MediaExtra(Base):
    """Ce qu'on sait de plus sur un média fabriqué : sa durée et, pour une vidéo, sa couverture."""

    __tablename__ = "media_extras"

    media_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("media_assets.id"), primary_key=True)
    duration_ms: Mapped[int] = mapped_column(Integer, default=0)
    poster_key: Mapped[str] = mapped_column(String(80), default="")


class MediaTexts(Base):
    """Les textes d'une photo qui n'apparaissent qu'un temps : l'app les dessine par-dessus pendant qu'on la regarde
    (ceux qui restent tout du long sont incrustés dans l'image)."""

    __tablename__ = "media_texts"

    media_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("media_assets.id"), primary_key=True)
    texts_json: Mapped[str] = mapped_column(Text, default="[]")


class MediaRendition(Base):
    """Les versions plus légères d'un média publié (voir renditions.py), fabriquées en fond après sa création.

    Une ligne par média : « attente » (demandées pour un fichier envoyé montré tel quel, une story), « pret » (les
    clés vides manquent, l'app prend alors l'original) ou « echec » (on ne réessaie pas en boucle : l'original reste
    servi)."""

    __tablename__ = "media_renditions"

    media_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("media_assets.id"), primary_key=True)
    state: Mapped[str] = mapped_column(String(10), default="pret")  # attente | pret | echec
    eco_key: Mapped[str] = mapped_column(String(80), default="")
    standard_key: Mapped[str] = mapped_column(String(80), default="")
    # Vidéo : la liste maîtresse du flux adaptatif (HLS).
    stream_key: Mapped[str] = mapped_column(String(80), default="")
    # Tous les fichiers écrits, séparés par des espaces : ils partent avec le média.
    files: Mapped[str] = mapped_column(Text, default="")
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=lambda: datetime.now(UTC))

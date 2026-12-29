import uuid
from datetime import UTC, datetime

from sqlalchemy import ForeignKey, Integer, String, Text, Uuid
from sqlalchemy.orm import Mapped, mapped_column

from app.core.db import Base, UTCDateTime


def _now() -> datetime:
    return datetime.now(UTC)


class ProjectVersion(Base):
    """Une version déposée dans l'atelier d'un projet : l'export d'un logiciel (son, vidéo, image), tel quel.

    Chacune a son numéro dans le projet (v1, v2…), son auteur, et la version qu'elle complète (`parent_id`, vide pour
    un départ). Une version n'est jamais modifiée : c'est le fil de fabrication. Son auteur ou le porteur peut la
    retirer du fil (un mauvais fichier) ; elle reste alors inscrite au registre, et garde son numéro.
    """

    __tablename__ = "atelier_versions"

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    project_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("projects.id"), index=True)
    number: Mapped[int] = mapped_column(Integer)
    label: Mapped[str] = mapped_column(String(60))
    author_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"))
    media_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("media_assets.id"))
    # L'empreinte calculée sur l'appareil, vérifiée à l'arrivée du fichier.
    sha256: Mapped[str] = mapped_column(String(64))
    filename: Mapped[str] = mapped_column(String(120), default="")
    parent_id: Mapped[uuid.UUID | None] = mapped_column(Uuid, ForeignKey("atelier_versions.id"), nullable=True)
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now, index=True)
    withdrawn_at: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True, default=None)


class VersionNote(Base):
    """Un retour sur une version, à un instant précis (en millisecondes depuis le début)."""

    __tablename__ = "atelier_notes"

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    version_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("atelier_versions.id"), index=True)
    author_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"))
    at_ms: Mapped[int] = mapped_column(Integer, default=0)
    text: Mapped[str] = mapped_column(Text)
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)


class ValidatedVersion(Base):
    """La version que le porteur a validée : celle qui sortira. Une seule par projet ; valider une autre la remplace."""

    __tablename__ = "atelier_validations"

    project_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("projects.id"), primary_key=True)
    version_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("atelier_versions.id"))
    validated_by: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"))
    validated_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)


class Accord(Base):
    """L'accord de répartition d'un projet, tenu par le porteur. Chaque changement en fait une nouvelle révision, qui
    repasse par la signature de chacun."""

    __tablename__ = "atelier_accords"

    project_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("projects.id"), primary_key=True)
    revision: Mapped[int] = mapped_column(Integer, default=1)
    updated_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)


class AccordShare(Base):
    """Une part de l'accord : une personne de l'équipe, une rubrique (paroles, composition, master, image), un
    pourcentage entier. Les parts d'une rubrique font 100."""

    __tablename__ = "atelier_accord_shares"

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    project_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("projects.id"), index=True)
    rubric: Mapped[str] = mapped_column(String(20))
    account_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"))
    percent: Mapped[int] = mapped_column(Integer)
    position: Mapped[int] = mapped_column(Integer, default=0)


class AccordSignature(Base):
    """La signature d'une personne sur une révision précise de l'accord, avec l'empreinte du texte signé."""

    __tablename__ = "atelier_accord_signatures"

    project_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("projects.id"), primary_key=True)
    account_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), primary_key=True)
    revision: Mapped[int] = mapped_column(Integer)
    digest: Mapped[str] = mapped_column(String(64))
    signed_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)


class VersionDeposit(Base):
    """Le dépôt d'une version dans le registre de KHIS Rights : son empreinte inscrite dans un journal qu'on ne peut que
    compléter. « pending » tant que le registre n'a pas répondu (on réessaie), puis « registered »."""

    __tablename__ = "atelier_deposits"

    version_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("atelier_versions.id"), primary_key=True)
    state: Mapped[str] = mapped_column(String(12), default="pending")
    rights_work_id: Mapped[str] = mapped_column(String(36), default="")
    registered_at: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True)
    # L'état du journal juste après l'inscription : sa taille et sa racine de Merkle.
    tree_size: Mapped[int] = mapped_column(Integer, default=0)
    root_hash: Mapped[str] = mapped_column(String(64), default="")
    # La politique IA déjà déclarée au registre pour cette version (vide : pas encore).
    policy_sent: Mapped[str] = mapped_column(String(12), default="")
    attempts: Mapped[int] = mapped_column(Integer, default=0)


class AIPolicy(Base):
    """Ce que l'équipe autorise aux IA sur l'œuvre et toutes ses versions : « forbidden » (par défaut),
    « conditional » ou « allowed ». Fixée par le porteur, déclarée au registre pour chaque version."""

    __tablename__ = "atelier_ai_policies"

    project_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("projects.id"), primary_key=True)
    policy: Mapped[str] = mapped_column(String(12), default="forbidden")
    updated_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)

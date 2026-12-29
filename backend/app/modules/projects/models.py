import uuid
from datetime import UTC, datetime

from sqlalchemy import Boolean, ForeignKey, Integer, String, Text, Uuid
from sqlalchemy.orm import Mapped, mapped_column

from app.core.db import Base, UTCDateTime


def _now() -> datetime:
    return datetime.now(UTC)


class Project(Base):
    """Un projet ouvert : une œuvre à faire ensemble, qui affiche ses rôles à pourvoir."""

    __tablename__ = "projects"

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    owner_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    title: Mapped[str] = mapped_column(String(80))
    pitch: Mapped[str] = mapped_column(Text, default="")
    # Format libre : « Court métrage », « Featuring »…
    kind: Mapped[str] = mapped_column(String(40), default="")
    city: Mapped[str] = mapped_column(String(60), default="")
    # Sur place, à distance ou les deux.
    where: Mapped[str] = mapped_column(String(10), default="on_site")
    # Dates en AAAA-MM-JJ (vides si non précisées) ; la sortie visée est un mois, AAAA-MM.
    shoot_start: Mapped[str] = mapped_column(String(10), default="")
    shoot_end: Mapped[str] = mapped_column(String(10), default="")
    release: Mapped[str] = mapped_column(String(40), default="")
    apply_until: Mapped[str] = mapped_column(String(10), default="")
    # Ordre de grandeur des moyens : none, small, funded.
    means: Mapped[str] = mapped_column(String(10), default="none")
    cover_media_id: Mapped[uuid.UUID | None] = mapped_column(Uuid, ForeignKey("media_assets.id"), nullable=True)
    # Images de référence, identifiants de médias séparés par des virgules.
    references: Mapped[str] = mapped_column(Text, default="")
    is_open: Mapped[bool] = mapped_column(Boolean, default=True)
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now, index=True)
    # Supprimé par son porteur : il n'existe plus pour personne. Ses lignes restent (rien ne s'efface en cascade) ;
    # seul un projet sans version, sans œuvre publiée et sans signature peut l'être.
    deleted_at: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True, default=None)


class ProjectRole(Base):
    """Un rôle du projet : libre, ou tenu par un membre."""

    __tablename__ = "project_roles"

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    project_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("projects.id"), index=True)
    name: Mapped[str] = mapped_column(String(40))
    description: Mapped[str] = mapped_column(String(300), default="")
    # Contrepartie : paid, volunteer ou exchange ; montant en clair (« 600 € forfait »).
    compensation: Mapped[str] = mapped_column(String(10), default="volunteer")
    amount: Mapped[str] = mapped_column(String(40), default="")
    level: Mapped[str] = mapped_column(String(10), default="all")
    # Ce que le porteur demande aux candidats.
    ask_sample: Mapped[bool] = mapped_column(Boolean, default=False)
    ask_motivation: Mapped[bool] = mapped_column(Boolean, default=False)
    ask_availability: Mapped[bool] = mapped_column(Boolean, default=False)
    member_id: Mapped[uuid.UUID | None] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), nullable=True)
    position: Mapped[int] = mapped_column(Integer, default=0)


class RoleApplication(Base):
    """« Je prends » : une proposition pour un rôle, que le porteur du projet accepte ou décline."""

    __tablename__ = "project_applications"

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    role_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("project_roles.id"), index=True)
    applicant_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    message: Mapped[str] = mapped_column(Text, default="")
    # Extrait du travail du candidat (média envoyé avant) et sa disponibilité aux dates.
    sample_media_id: Mapped[uuid.UUID | None] = mapped_column(Uuid, ForeignKey("media_assets.id"), nullable=True)
    available: Mapped[bool] = mapped_column(Boolean, default=False)
    status: Mapped[str] = mapped_column(String(10), default="pending")
    # Invitation du porteur du projet : c'est alors la personne invitée qui accepte.
    invited: Mapped[bool] = mapped_column(Boolean, default=False)
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)


class ProjectMessage(Base):
    """Un message de la conversation d'équipe : seuls le porteur et les membres y écrivent et la lisent."""

    __tablename__ = "project_messages"

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    project_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("projects.id"), index=True)
    author_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"))
    text: Mapped[str] = mapped_column(Text)
    # Photo jointe (média envoyé avant) ; « system » pour un message de l'app (« a rejoint l'équipe »).
    media_id: Mapped[uuid.UUID | None] = mapped_column(Uuid, ForeignKey("media_assets.id"), nullable=True)
    kind: Mapped[str] = mapped_column(String(10), default="text")
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now, index=True)


class ProProfile(Base):
    """Profil pro d'un compte : rôles, ville, disponibilité. Les collaborations, elles, viennent des crédits."""

    __tablename__ = "pro_profiles"

    account_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), primary_key=True)
    roles: Mapped[str] = mapped_column(String(220), default="")
    city: Mapped[str] = mapped_column(String(60), default="")
    availability: Mapped[str] = mapped_column(String(80), default="")  # ancienne phrase libre, plus écrite
    # Disponibilité choisie : ouvert aux projets, dès un mois (AAAA-MM), rythmes et conditions séparés par « | ».
    available: Mapped[bool] = mapped_column(Boolean, default=False)
    available_from: Mapped[str] = mapped_column(String(7), default="")
    rhythms: Mapped[str] = mapped_column(String(40), default="")
    terms: Mapped[str] = mapped_column(String(40), default="")
    # Qui voit la face Pro : nobody, accepted (les pros acceptés) ou everyone.
    visibility: Mapped[str] = mapped_column(String(10), default="everyone")
    # Structure représentée (société, association) : son nom n'est montré qu'une fois le SIRET vérifié.
    structure_name: Mapped[str] = mapped_column(String(80), default="")
    siret: Mapped[str] = mapped_column(String(14), default="")
    structure_status: Mapped[str] = mapped_column(String(10), default="none")
    # Profil pro activé par la personne : sinon, pas de face Pro (ni pour soi ni pour les autres), pas de Talents.
    enabled: Mapped[bool] = mapped_column(Boolean, default=False)


class ProAccess(Base):
    """Demande de voir la face Pro d'un compte réglé « sur acceptation »."""

    __tablename__ = "pro_access"

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    requester_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    target_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    status: Mapped[str] = mapped_column(String(10), default="pending")
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)


class ProjectRead(Base):
    """Jusqu'où un membre a lu la discussion d'un projet (pour les non-lus)."""

    __tablename__ = "project_reads"

    account_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), primary_key=True)
    project_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("projects.id"), primary_key=True)
    read_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)


class ProjectWork(Base):
    """L'œuvre publiée d'un projet : son porteur la publie en créditant l'équipe."""

    __tablename__ = "project_works"

    project_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("projects.id"), primary_key=True)
    content_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("content_items.id"))
    published_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)

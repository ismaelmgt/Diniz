import uuid
from datetime import UTC, datetime

from sqlalchemy import Boolean, Float, ForeignKey, Integer, String, Text, Uuid, false, true
from sqlalchemy.orm import Mapped, mapped_column

from app.core.db import Base, UTCDateTime


class Draft(Base):
    """Une publication en préparation, privée : brouillon → programmé → en publication → publié, ou échec.

    `version` grandit à chaque modification : un appareil qui écrit avec une version dépassée est refusé.
    """

    __tablename__ = "drafts"

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True)
    author_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    state: Mapped[str] = mapped_column(String(16), default="brouillon", index=True)
    version: Mapped[int] = mapped_column(Integer, default=1)
    text: Mapped[str] = mapped_column(Text, default="")
    salon: Mapped[str] = mapped_column(String(20), default="")
    alt_text: Mapped[str] = mapped_column(Text, default="")
    aspect: Mapped[str] = mapped_column(String(10), default="original")
    habillage: Mapped[str] = mapped_column(String(20), default="")
    sound_upload_id: Mapped[uuid.UUID | None] = mapped_column(Uuid, nullable=True)
    credits_json: Mapped[str] = mapped_column(Text, default="[]")
    scheduled_at: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True, index=True)
    # La clé de la demande de publication : la même clé ne publie jamais deux fois.
    publish_key: Mapped[str] = mapped_column(String(64), default="")
    failure: Mapped[str] = mapped_column(String(200), default="")
    content_id: Mapped[uuid.UUID | None] = mapped_column(Uuid, nullable=True)
    # « La remixer » : les autres pourront la reprendre dans une œuvre à eux.
    remix_open: Mapped[bool] = mapped_column(Boolean, default=False, server_default=false())
    # Ouverte aux battles (une œuvre d'un salon) : DINIZ pourra la mettre en duel dans l'arène.
    battle_open: Mapped[bool] = mapped_column(Boolean, default=True, server_default=true())
    # Un brouillon de remix : l'œuvre d'un autre qu'il reprend (son crédit partira avec la publication).
    remix_of_id: Mapped[uuid.UUID | None] = mapped_column(Uuid, nullable=True)
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=lambda: datetime.now(UTC))
    updated_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=lambda: datetime.now(UTC), index=True)


class DraftPage(Base):
    """La forme « Un texte » : la page en préparation (mise en page, papier, titre, texte)."""

    __tablename__ = "draft_pages"

    draft_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("drafts.id"), primary_key=True)
    page_json: Mapped[str] = mapped_column(Text)


class DraftMedia(Base):
    """Un média du brouillon, dans l'ordre : l'envoi de son original et ses retouches (des réglages)."""

    __tablename__ = "draft_media"

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    draft_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("drafts.id"), index=True)
    position: Mapped[int] = mapped_column(Integer)
    upload_id: Mapped[uuid.UUID] = mapped_column(Uuid)
    edit_json: Mapped[str] = mapped_column(Text, default="{}")


class DraftContinuation(Base):
    """Un brouillon qui continue une de mes œuvres dans l'infini : l'œuvre dont il est la suite."""

    __tablename__ = "draft_continuations"

    draft_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("drafts.id"), primary_key=True)
    parent_id: Mapped[uuid.UUID] = mapped_column(Uuid)


class DraftBattle(Base):
    """Ma participation à un duel (version D des battles), faite dans le studio : liée au duel jusqu'à la
    publication, qui la rend anonyme jusqu'à la fin du vote."""

    __tablename__ = "draft_battles"

    draft_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("drafts.id"), primary_key=True)
    battle_id: Mapped[uuid.UUID] = mapped_column(Uuid)


class DraftProject(Base):
    """L'œuvre d'un projet : le brouillon de son porteur, lié au projet jusqu'à la publication."""

    __tablename__ = "draft_projects"

    draft_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("drafts.id"), primary_key=True)
    project_id: Mapped[uuid.UUID] = mapped_column(Uuid)


class DraftSound(Base):
    """Le son posé sur un brouillon : un morceau de la bibliothèque libre (`track_id`) ou l'envoi du brouillon, et où
    commence le passage joué en boucle sur les photos (en secondes dans le morceau)."""

    __tablename__ = "draft_sounds"

    draft_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("drafts.id"), primary_key=True)
    track_id: Mapped[uuid.UUID | None] = mapped_column(Uuid, nullable=True)
    start: Mapped[float] = mapped_column(Float, default=0)


class DraftSoundName(Base):
    """Le nom de mon son (ma voix, ma musique…) et s'il est ouvert à la reprise, quand ce n'est pas « Son original »,
    ouvert."""

    __tablename__ = "draft_sound_names"

    draft_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("drafts.id"), primary_key=True)
    name: Mapped[str] = mapped_column(String(80), default="")
    is_open: Mapped[bool] = mapped_column(Boolean, default=True)


class DraftSoundLength(Base):
    """La durée du passage joué en boucle sur les photos (15, 30 ou 60 s), quand elle n'est pas d'une minute."""

    __tablename__ = "draft_sound_lengths"

    draft_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("drafts.id"), primary_key=True)
    length: Mapped[float] = mapped_column(Float)


class DraftMontage(Base):
    """Le montage d'un brouillon (une seule vidéo montée sur des pistes), en JSON ; absent : un carrousel."""

    __tablename__ = "draft_montages"

    draft_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("drafts.id"), primary_key=True)
    montage_json: Mapped[str] = mapped_column(Text, default="{}")

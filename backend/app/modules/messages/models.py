import uuid
from datetime import UTC, datetime

from sqlalchemy import Boolean, ForeignKey, Integer, String, Text, UniqueConstraint, Uuid
from sqlalchemy.orm import Mapped, mapped_column

from app.core.db import Base, UTCDateTime


def _now() -> datetime:
    return datetime.now(UTC)


class Conversation(Base):
    """Une conversation : à deux (`direct`), en groupe (`group`), ou l'équipe d'un projet (`project`)."""

    __tablename__ = "msg_conversations"

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    kind: Mapped[str] = mapped_column(String(10))
    # À deux : les deux comptes, dans l'ordre, pour retrouver la conversation qui existe déjà entre eux.
    pair_key: Mapped[str | None] = mapped_column(String(65), unique=True, nullable=True)
    project_id: Mapped[uuid.UUID | None] = mapped_column(Uuid, ForeignKey("projects.id"), unique=True, nullable=True)
    title: Mapped[str] = mapped_column(String(80), default="")
    created_by: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"))
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)
    last_message_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now, index=True)
    theme: Mapped[str] = mapped_column(String(20), default="")
    # Messages éphémères : 0 (désactivés) ou leur durée de vie, en secondes.
    ephemeral_seconds: Mapped[int] = mapped_column(Integer, default=0)
    # Projet : les messages de l'ancienne discussion d'équipe sont repris jusqu'à cette date.
    imported_until: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True)
    # Groupe : qui écrit (rules.WRITE_MODES). `created_by` est son créateur, celui qui l'anime.
    write_mode: Mapped[str] = mapped_column(String(10), default="everyone")
    # Groupe : quelques mots sur lui, et sa photo (un média envoyé par son créateur ; sans clé étrangère).
    description: Mapped[str] = mapped_column(String(300), default="")
    photo_id: Mapped[uuid.UUID | None] = mapped_column(Uuid, nullable=True)
    # Groupe : le code du lien d'invitation ; vide : pas de lien.
    invite_code: Mapped[str | None] = mapped_column(String(24), unique=True, nullable=True)


class Member(Base):
    """Une personne dans une conversation, et ce qu'elle en a fait de son côté."""

    __tablename__ = "msg_members"
    __table_args__ = (UniqueConstraint("conversation_id", "account_id"),)

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    conversation_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("msg_conversations.id"), index=True)
    account_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    # active ; request (une demande que je n'ai pas encore acceptée) ; refused ; left (sorti d'un groupe).
    status: Mapped[str] = mapped_column(String(10), default="active")
    joined_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)
    # « Supprimer la conversation » de mon côté : je ne vois plus rien d'avant cette date.
    cleared_at: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True)
    # Supprimée de mon côté : elle revient au message suivant.
    hidden: Mapped[bool] = mapped_column(Boolean, default=False)
    muted: Mapped[bool] = mapped_column(Boolean, default=False)
    # Le surnom donné à cette personne dans la conversation ; vide : son nom.
    nickname: Mapped[str] = mapped_column(String(40), default="")
    last_read_at: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True)
    # Groupe où seuls certains écrivent : le créateur lui a donné la parole.
    can_write: Mapped[bool] = mapped_column(Boolean, default=False)


class WriteRequest(Base):
    """« Demander à écrire » dans un groupe animé : une phrase, que seul son créateur lit."""

    __tablename__ = "msg_write_requests"
    __table_args__ = (UniqueConstraint("conversation_id", "account_id"),)

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    conversation_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("msg_conversations.id"), index=True)
    account_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    sentence: Mapped[str] = mapped_column(String(140), default="")
    # pending ; accepted ; refused (elle peut revenir une semaine plus tard).
    status: Mapped[str] = mapped_column(String(10), default="pending")
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)
    decided_at: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True)


class MessageAura(Base):
    """L'aura qu'un membre donne à un message (de −5 à +5) : elle reste dans le groupe, hors paliers et hors fil."""

    __tablename__ = "msg_message_auras"
    __table_args__ = (UniqueConstraint("message_id", "account_id"),)

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    message_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("msg_messages.id"), index=True)
    account_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    points: Mapped[int] = mapped_column(Integer)
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)


class Message(Base):
    """Un message. Supprimé pour tout le monde, il disparaît sans laisser de trace."""

    __tablename__ = "msg_messages"

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    conversation_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("msg_conversations.id"), index=True)
    # Vide pour un message de l'app (« Lina a rejoint l'équipe »).
    author_id: Mapped[uuid.UUID | None] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), nullable=True)
    # text, media (photos ou vidéos), voice (message vocal), work (une œuvre partagée), system.
    kind: Mapped[str] = mapped_column(String(10), default="text")
    text: Mapped[str] = mapped_column(Text, default="")
    # Sans clé étrangère : une œuvre effacée ailleurs n'empêche rien, le message la dit indisponible.
    content_id: Mapped[uuid.UUID | None] = mapped_column(Uuid, nullable=True)
    reply_to_id: Mapped[uuid.UUID | None] = mapped_column(Uuid, nullable=True)
    forwarded: Mapped[bool] = mapped_column(Boolean, default=False)
    edited_at: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True)
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now, index=True)
    expires_at: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True, index=True)
    # Repris de l'ancienne discussion d'équipe d'un projet.
    legacy_id: Mapped[uuid.UUID | None] = mapped_column(Uuid, unique=True, nullable=True)


class MessageMedia(Base):
    """Une photo, une vidéo ou le son d'un message vocal ; un message peut porter plusieurs photos."""

    __tablename__ = "msg_message_media"

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    message_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("msg_messages.id"), index=True)
    # Sans clé étrangère : un média effacé ailleurs n'empêche rien, le message le dit indisponible.
    media_id: Mapped[uuid.UUID] = mapped_column(Uuid, index=True)
    position: Mapped[int] = mapped_column(Integer, default=0)
    # Floutée chez les autres tant qu'on ne l'ouvre pas (examen automatique).
    sensitive: Mapped[bool] = mapped_column(Boolean, default=False)


class Reaction(Base):
    """Ma réaction à un message : une seule par personne, visible des seuls membres de la conversation."""

    __tablename__ = "msg_reactions"
    __table_args__ = (UniqueConstraint("message_id", "account_id"),)

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    message_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("msg_messages.id"), index=True)
    account_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"))
    emoji: Mapped[str] = mapped_column(String(16))
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)


class MessagePrefs(Base):
    """« Qui peut m'écrire », accusés de lecture, photos des inconnus floutées."""

    __tablename__ = "msg_prefs"

    account_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), primary_key=True)
    # everyone (les autres arrivent dans Demandes), following (les comptes que je suis), nobody.
    who_can_write: Mapped[str] = mapped_column(String(10), default="everyone")
    read_receipts: Mapped[bool] = mapped_column(Boolean, default=True)
    blur_unknown: Mapped[bool] = mapped_column(Boolean, default=True)


class Restriction(Base):
    """Je restreins quelqu'un : ses messages arrivent dans mes demandes, il ne voit pas quand je les lis."""

    __tablename__ = "msg_restrictions"
    __table_args__ = (UniqueConstraint("account_id", "restricted_id"),)

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    account_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    restricted_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"))
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)


class Pin(Base):
    """Une conversation que j'épingle en haut de ma boîte (trois au plus)."""

    __tablename__ = "msg_pins"

    account_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), primary_key=True)
    conversation_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("msg_conversations.id"), primary_key=True)
    pinned_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)

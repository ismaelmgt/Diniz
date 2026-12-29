import uuid
from datetime import UTC, datetime

from sqlalchemy import JSON, Boolean, ForeignKey, Index, Integer, String, Uuid, text
from sqlalchemy.orm import Mapped, mapped_column

from app.core.db import Base, UTCDateTime


def _now() -> datetime:
    return datetime.now(UTC)


class Account(Base):
    __tablename__ = "identity_accounts"
    __table_args__ = (
        Index(
            "uq_identity_accounts_email_key",
            "email_key",
            unique=True,
            postgresql_where=text("email_key <> ''"),
            sqlite_where=text("email_key <> ''"),
        ),
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    handle: Mapped[str] = mapped_column(String(30), unique=True, index=True)
    display_name: Mapped[str] = mapped_column(String(60))
    # « Une personne = un compte » : un compte non vérifié peut regarder, mais ses dons pèsent 0.
    verified: Mapped[bool] = mapped_column(Boolean, default=False)
    # Empreinte scrypt du mot de passe (jamais le mot de passe). Vide pour les comptes créés avant les mots de passe.
    password_hash: Mapped[str | None] = mapped_column(String(200), nullable=True)
    # Protection contre les essais en série : échecs consécutifs, puis verrou temporaire.
    failed_logins: Mapped[int] = mapped_column(Integer, default=0)
    locked_until: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True)
    # Profil privé : œuvres toujours dans le fil, mais profil complet réservé aux abonnés acceptés.
    is_private: Mapped[bool] = mapped_column(Boolean, default=False)
    # Qui peut me défier en battle : everyone, close (mes abonnés) ou nobody.
    challenge_policy: Mapped[str] = mapped_column(String(10), default="everyone")
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)
    # Son adresse e-mail (minuscules), vérifiée par un code : elle freine les faux comptes et sert à retrouver le
    # compte. Jamais montrée aux autres. Vide : aucune (comptes d'avant l'e-mail).
    email: Mapped[str] = mapped_column(String(254), default="", server_default="", index=True)
    email_verified_at: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True)
    # La même boîte, quelle que soit la variante écrite (pre.nom+essai@gmail.com = prenom@gmail.com) : une boîte, un
    # compte. L'adresse écrite reste celle où partent les mails.
    # La langue de l'app au dernier passage (« ar », « pt-BR ») : les mails partis hors d'une requête (le résumé de la
    # semaine) la suivent. Vide : le français.
    language: Mapped[str] = mapped_column(String(16), default="", server_default="")
    # Unique quand elle existe (base 0025) : deux inscriptions au même instant avec la même boîte ne passent pas.
    email_key: Mapped[str] = mapped_column(String(254), default="", server_default="")
    # Suppression demandée : le compte disparaît pendant 30 jours, se reconnecter l'annule.
    deletion_requested_at: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True)
    # Compte effacé au bout des 30 jours : il ne reste qu'une coquille anonyme pour les dons déjà faits.
    erased_at: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True)
    # Personnalisation du profil, publique : photo (vide : initiales), présentation, pronoms, liens,
    # et œuvres épinglées en tête de l'atelier (identifiants, dans l'ordre).
    avatar_url: Mapped[str] = mapped_column(String(200), default="")
    bio: Mapped[str] = mapped_column(String(150), default="")
    pronouns: Mapped[str] = mapped_column(String(30), default="")
    links: Mapped[list[str]] = mapped_column(JSON, default=list)
    pinned: Mapped[list[str]] = mapped_column(JSON, default=list)
    # En tête de l'onglet Infinite : mes fils épinglés (leur œuvre de départ) ; de l'onglet Collab : mes collaborations.
    pinned_threads: Mapped[list[str]] = mapped_column(JSON, default=list, server_default=text("'[]'"))
    pinned_collabs: Mapped[list[str]] = mapped_column(JSON, default=list, server_default=text("'[]'"))


class AccessToken(Base):
    """Jeton d'accès : seule son empreinte SHA-256 est stockée, jamais le jeton lui-même."""

    __tablename__ = "identity_access_tokens"

    token_hash: Mapped[str] = mapped_column(String(64), primary_key=True)
    account_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)


class SessionInfo(Base):
    """Ce qu'on sait d'une connexion (un appareil) : son nom et sa dernière activité. Le jeton reste dans
    identity_access_tokens ; une connexion restée inactive trop longtemps expire."""

    __tablename__ = "identity_sessions"

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    token_hash: Mapped[str] = mapped_column(String(64), unique=True, index=True)
    account_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    device: Mapped[str] = mapped_column(String(80), default="")
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)
    last_used_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)


class RecoveryCode(Base):
    """Un code de secours : il remplace le mot de passe oublié, une seule fois. Seule son empreinte est gardée."""

    __tablename__ = "identity_recovery_codes"

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    account_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    code_hash: Mapped[str] = mapped_column(String(64), index=True)
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)


class StaffRole(Base):
    """Rôle d'équipe (modérateur, admin). Il ne s'accorde qu'en ligne de commande sur le serveur, jamais par l'API."""

    __tablename__ = "identity_staff"

    account_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), primary_key=True)
    role: Mapped[str] = mapped_column(String(10))
    granted_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)


class Suspension(Base):
    """Compte suspendu par une décision de modération jusqu'à `until` : il peut lire, plus agir ; ses œuvres
    ne s'affichent plus. Table à part : la levée efface la ligne, rien d'autre ne change sur le compte."""

    __tablename__ = "identity_suspensions"

    account_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), primary_key=True)
    until: Mapped[datetime] = mapped_column(UTCDateTime())


class EmailCode(Base):
    """Un code à 6 chiffres envoyé par e-mail : vérifier l'adresse à l'inscription (« signup »), en ajouter une à un
    compte (« add ») ou retrouver son compte (« reset »). Seule son empreinte est gardée ; il vaut 15 minutes, et
    cinq essais."""

    __tablename__ = "identity_email_codes"

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    email: Mapped[str] = mapped_column(String(254), index=True)
    purpose: Mapped[str] = mapped_column(String(10))
    account_id: Mapped[uuid.UUID | None] = mapped_column(
        Uuid, ForeignKey("identity_accounts.id"), nullable=True, index=True
    )
    code_hash: Mapped[str] = mapped_column(String(64))
    attempts: Mapped[int] = mapped_column(Integer, default=0)
    expires_at: Mapped[datetime] = mapped_column(UTCDateTime())
    used_at: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True)
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)

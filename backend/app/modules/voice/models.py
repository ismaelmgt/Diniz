import uuid
from datetime import UTC, datetime

from sqlalchemy import Boolean, ForeignKey, String, Text, Uuid
from sqlalchemy.orm import Mapped, mapped_column

from app.core.db import Base, UTCDateTime


def _now() -> datetime:
    return datetime.now(UTC)


class Device(Base):
    """Le jeton push d'un téléphone, rattaché au compte et à la connexion qui l'ont donné : à la déconnexion, il part
    avec elle. Un même jeton donné par un autre compte change de compte."""

    __tablename__ = "voice_devices"

    token: Mapped[str] = mapped_column(String(200), primary_key=True)
    account_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    # L'empreinte du jeton de connexion (IdentityService.session_key), jamais le jeton lui-même.
    session_key: Mapped[str] = mapped_column(String(64), index=True)
    platform: Mapped[str] = mapped_column(String(10))  # ios, android
    kind: Mapped[str] = mapped_column(String(10))  # alert, voip
    sandbox: Mapped[bool] = mapped_column(Boolean, default=False)
    # La langue de l'app quand elle a donné le jeton : celle des textes poussés (« Nouveau message »).
    language: Mapped[str] = mapped_column(String(10), default="fr")
    # Le fuseau du téléphone (« Europe/Paris ») : le résumé du soir part à son heure. Vide : Paris.
    time_zone: Mapped[str] = mapped_column(String(64), default="")
    # Le dernier résumé (aura reçue, œuvres des comptes suivis) fait pour ce téléphone.
    digest_at: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True)
    updated_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)


class Call(Base):
    """Un appel audio à deux. Le serveur ne fait que la mise en relation : la voix passe de téléphone à téléphone,
    chiffrée de bout en bout ; il ne garde que les clés publiques de l'appelant, le temps que l'appel sonne."""

    __tablename__ = "voice_calls"

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    caller_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    callee_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    # ringing, active, ended, declined, missed, busy, canceled.
    state: Mapped[str] = mapped_column(String(10), index=True)
    caller_x25519: Mapped[str] = mapped_column(Text, default="")
    caller_mlkem: Mapped[str] = mapped_column(Text, default="")
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now, index=True)
    answered_at: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True)
    ended_at: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True)

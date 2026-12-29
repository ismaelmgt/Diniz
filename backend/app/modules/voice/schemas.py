import uuid
from datetime import datetime
from enum import StrEnum

from pydantic import BaseModel, Field, field_validator

from app.core.i18n import N_
from app.modules.projects.schemas import PersonOut
from app.modules.voice import rules

# Une clé ou une charge qui n'a pas la forme du protocole commun (base64 standard, taille exacte).
MALFORMED = N_("Clé ou charge mal formée.")


class DevicePlatform(StrEnum):
    IOS = "ios"
    ANDROID = "android"


class DeviceKind(StrEnum):
    ALERT = "alert"  # notifications ordinaires (message reçu, appel manqué)
    VOIP = "voip"  # PushKit : l'appel entrant, qui sonne même app fermée


class DeviceIn(BaseModel):
    platform: DevicePlatform
    kind: DeviceKind
    token: str = Field(min_length=1, max_length=200, pattern=r"^[A-Za-z0-9_:\-.]+$")
    sandbox: bool = False
    time_zone: str = Field(
        default="",
        max_length=64,
        pattern=r"^[A-Za-z0-9_+\-/]*$",
        description="Le fuseau du téléphone (« Europe/Paris ») : le résumé du soir part à son heure",
    )


class BadgeOut(BaseModel):
    count: int = Field(
        description="La pastille de l'icône : lignes d'activité pas lues et conversations qui ont du nouveau"
    )


class VoiceCallState(StrEnum):
    RINGING = "ringing"
    ACTIVE = "active"
    ENDED = "ended"
    DECLINED = "declined"
    MISSED = "missed"  # aucune réponse en 45 s
    BUSY = "busy"  # l'appelé était déjà en appel
    CANCELED = "canceled"  # l'appelant a raccroché avant la réponse


def _key(value: str, size: int) -> str:
    if rules.decoded_size(value) != size:
        raise ValueError(MALFORMED)
    return value


class VoiceCallIn(BaseModel):
    callee: str = Field(min_length=1, max_length=40, description="L'identifiant de la personne appelée")
    x25519: str = Field(max_length=64, description="Clé publique X25519 de l'appelant, 32 octets en base64")
    mlkem: str = Field(max_length=1600, description="Clé publique ML-KEM-768 de l'appelant, 1184 octets en base64")

    @field_validator("x25519")
    @classmethod
    def _x25519(cls, value: str) -> str:
        return _key(value, rules.X25519_SIZE)

    @field_validator("mlkem")
    @classmethod
    def _mlkem(cls, value: str) -> str:
        return _key(value, rules.MLKEM_PUBLIC_SIZE)


class VoiceAcceptIn(BaseModel):
    x25519: str = Field(max_length=64, description="Clé publique X25519 de l'appelé, 32 octets en base64")
    kem_ct: str = Field(max_length=1500, description="Chiffré ML-KEM-768 vers l'appelant, 1088 octets en base64")

    @field_validator("x25519")
    @classmethod
    def _x25519(cls, value: str) -> str:
        return _key(value, rules.X25519_SIZE)

    @field_validator("kem_ct")
    @classmethod
    def _kem_ct(cls, value: str) -> str:
        return _key(value, rules.MLKEM_CIPHERTEXT_SIZE)


class VoiceSignalIn(BaseModel):
    payload: str = Field(
        min_length=1, max_length=22000, description="Message chiffré (AES-256-GCM) en base64, 16 Ko au plus"
    )

    @field_validator("payload")
    @classmethod
    def _payload(cls, value: str) -> str:
        size = rules.decoded_size(value)
        if size is None or size > rules.MAX_SIGNAL:
            raise ValueError(MALFORMED)
        return value


class VoiceCallOut(BaseModel):
    id: uuid.UUID
    state: VoiceCallState
    caller: PersonOut
    callee: PersonOut
    created_at: datetime


class IceServerOut(BaseModel):
    urls: list[str]
    username: str
    credential: str


class IceOut(BaseModel):
    ice_servers: list[IceServerOut] = Field(description="Vide sans relais configuré : l'appel ne passe qu'en local")
    ttl: int = Field(description="Durée de validité des identifiants, en secondes")

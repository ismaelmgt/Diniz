import uuid
from enum import StrEnum

from pydantic import BaseModel, Field


class MatchKind(StrEnum):
    """Comment le fichier suspect a été reconnu."""

    SOUND = "sound"  # par son son
    IMAGE = "image"  # par son image


class MatchVariant(StrEnum):
    """Ce qu'il a fallu défaire pour le reconnaître ; `none` : tel quel."""

    NONE = "none"
    TEMPO = "tempo"  # ralenti ou accéléré
    PITCH = "pitch"  # transposé
    SPEED = "speed"  # joué plus vite ou plus lentement (« sped up », « slowed »)
    MIRROR = "mirror"  # retourné en miroir


class MatchOut(BaseModel):
    """Un fichier suspect reconnu dans une œuvre de référence."""

    media_id: uuid.UUID = Field(description="Le média de référence reconnu")
    kind: MatchKind
    score: int = Field(description="Codes du son alignés, ou points clés de l'image cohérents")
    suspect_from: float = Field(description="Début du passage repris dans le fichier suspect (secondes)")
    suspect_to: float = Field(
        description="Fin du passage repris dans le fichier suspect (secondes) ; = début pour une image"
    )
    work_at: float = Field(description="Où commence ce passage dans l'œuvre de référence (secondes)")
    variant: MatchVariant = MatchVariant.NONE

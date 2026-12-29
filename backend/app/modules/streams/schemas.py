import uuid
from datetime import datetime

from pydantic import BaseModel, Field

from app.modules.feed.schemas import CreatorOut


class StreamIn(BaseModel):
    genesis_id: str = Field(default="", description="L'œuvre en cours dont il parle ; vide : aucune")
    new_title: str = Field(
        default="", max_length=80, description="Une nouvelle œuvre en cours, à ce nom ; vide : aucune"
    )
    signing_key: str = Field(
        default="",
        max_length=4000,
        description="Chiffré de bout en bout : ma clé publique ML-DSA-65 (base64), qui signe la clé du direct",
    )


class StreamOut(BaseModel):
    id: uuid.UUID
    creator: CreatorOut
    title: str = Field(description="L'œuvre dont il parle ; vide : aucune")
    started_at: datetime
    is_mine: bool
    signing_key: str = Field(
        default="",
        description="La clé publique ML-DSA-65 de l'artiste (base64) : vérifier la clé du direct ; vide : non chiffré",
    )
    snapshot_url: str = Field(
        default="", description="Une image du direct, renouvelée toutes les dix secondes par l'artiste ; vide : aucune"
    )


class ReplayIn(BaseModel):
    """L'enregistrement du direct, envoyé par l'artiste une fois le direct terminé."""

    media_id: uuid.UUID = Field(description="La vidéo enregistrée par l'iPhone de l'artiste pendant le direct")


class StreamAccessOut(BaseModel):
    """De quoi entrer dans la salle du direct : l'adresse de LiveKit et le jeton de la personne."""

    stream: StreamOut
    url: str
    token: str

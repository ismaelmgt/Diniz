import uuid
from datetime import datetime
from enum import StrEnum

from pydantic import BaseModel, Field


class MentionKind(StrEnum):
    SOUND = "son"  # une œuvre reprend un de mes sons (une voix, un morceau…)
    CREDIT = "credit"  # une œuvre me crédite
    REMIX = "remix"  # une œuvre remixe une des miennes


class MentionOut(BaseModel):
    """Une œuvre d'un autre qui mentionne quelqu'un : elle reprend un de ses sons, le crédite, ou le remixe."""

    id: str
    kind: MentionKind
    content_id: uuid.UUID
    title: str = Field(description="Le début du texte de l'œuvre")
    thumbnail_url: str
    by_handle: str = Field(description="Qui a publié l'œuvre")
    by_name: str
    detail: str = Field(description="Le nom du son repris, ou le rôle crédité")
    sound_id: str = Field(default="", description="Le son repris ; vide pour un crédit")
    sound_open: bool = Field(default=True, description="Le son repris est encore ouvert à la reprise")
    pending: bool = Field(default=False, description="Un crédit pas encore confirmé")
    is_new: bool = Field(default=False, description="Arrivée depuis ma dernière visite")
    created_at: datetime


class MentionsOut(BaseModel):
    items: list[MentionOut]
    unseen: int = Field(description="Combien sont arrivées depuis ma dernière visite (le point sur le profil)")


class MentionDetach(BaseModel):
    """Retirer mon nom d'une œuvre d'un autre : elle reste en ligne, sans lien vers moi."""

    kind: MentionKind
    content_id: uuid.UUID

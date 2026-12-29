import uuid
from enum import StrEnum

from pydantic import BaseModel, Field

from app.modules.content.schemas import ContentOut

SOUND_NAME_MAX = 80
DEFAULT_SOUND_NAME = "Son original"


class SoundSort(StrEnum):
    POPULAR = "populaires"  # les plus repris d'abord
    RECENT = "recents"
    FOLLOWING = "abonnements"  # les sons des comptes que je suis


class SoundCardOut(BaseModel):
    """Un son ouvert à la reprise, dans la liste « Sons Diniz »."""

    id: uuid.UUID
    name: str
    author_handle: str
    author_avatar_url: str = Field(default="", description="Photo de profil ; vide : les initiales")
    url: str = Field(description="Le son, à joindre à l'adresse du serveur")
    duration: float = Field(default=0, description="Sa durée, en secondes (0 : inconnue)")
    uses: int = Field(default=0, description="Combien d'œuvres le reprennent")
    cover_url: str = Field(default="", description="La pochette : l'image de son œuvre d'origine")
    is_track: bool = Field(default=False, description="Un morceau publié seul (pas un son posé sur des photos)")


class SoundWorkOut(BaseModel):
    """Une œuvre qui porte le son, avec qui l'a publiée."""

    content: ContentOut
    creator_handle: str
    creator_name: str


class SoundOut(BaseModel):
    """La page d'un son : l'écouter, voir les œuvres qui le portent (l'originale d'abord), l'utiliser."""

    id: uuid.UUID
    name: str
    author_handle: str
    author_name: str
    author_avatar_url: str = Field(default="", description="Photo de profil ; vide : les initiales")
    url: str = Field(description="Le son, à joindre à l'adresse du serveur")
    duration: float = Field(default=0, description="Sa durée, en secondes (0 : inconnue)")
    is_open: bool = Field(description="Les autres peuvent le reprendre")
    is_mine: bool
    origin_id: uuid.UUID = Field(description="L'œuvre où il a été publié la première fois")
    works: list[SoundWorkOut] = Field(description="Les œuvres qui le portent, l'originale d'abord")
    works_count: int
    uses: int = Field(default=0, description="Combien d'œuvres le reprennent (l'originale non comprise)")
    cover_url: str = Field(default="", description="La pochette : l'image de son œuvre d'origine")
    is_track: bool = Field(default=False, description="Un morceau publié seul")


class SoundUpdate(BaseModel):
    is_open: bool = Field(description="Ouvert : les autres peuvent le reprendre ; fermé : pour la suite seulement")
    name: str = Field(default="", max_length=SOUND_NAME_MAX, description="Son nouveau nom ; vide : inchangé")

import uuid
from datetime import datetime
from typing import Literal

from pydantic import BaseModel, Field, field_validator
from pydantic.json_schema import SkipJsonSchema

from app.modules.content.schemas import CAPTION_MAX, HABILLAGES, CreditIn, PageIn, RemixOfOut, Salon
from app.modules.media.schemas import Aspect, MediaEdit, Montage

DraftState = Literal["brouillon", "programme", "en_publication", "publie", "echec"]
MAX_MEDIA = 10


class DraftMediaIn(BaseModel):
    upload_id: uuid.UUID = Field(description="L'envoi de l'original (POST /v1/uploads), même s'il n'est pas fini")
    edit: MediaEdit = Field(default_factory=MediaEdit, description="Les retouches, en réglages")


class DraftIn(BaseModel):
    """Le brouillon tel que l'app le voit : chaque changement part, avec la version lue."""

    version: int = Field(default=0, ge=0, description="La version lue ; 0 pour créer le brouillon")
    text: str = Field(default="", max_length=CAPTION_MAX, description="Le texte (exigé seulement pour publier)")
    salon: Salon
    alt_text: str = Field(default="", max_length=1000)
    aspect: Aspect = Field(default="original", description="Le format du carrousel : il vaut pour tous ses médias")
    media: list[DraftMediaIn] = Field(default_factory=list, max_length=MAX_MEDIA)
    sound_upload_id: str = Field(
        default="", max_length=36, description="L'envoi du son posé sur la publication ; vide : aucun"
    )
    sound_track_id: str = Field(
        default="",
        max_length=36,
        description="Un morceau de la bibliothèque libre posé sur la publication ; vide : aucun",
    )
    sound_start: float = Field(
        default=0,
        ge=0,
        description="Où commence le passage du son joué en boucle sur les photos (une minute à partir de là)",
    )
    sound_length: float = Field(
        default=60,
        ge=1,
        le=900,
        description=(
            "La durée du son, en secondes : le passage joué en boucle sur les photos (60 s au plus), ou celle des "
            "pistes Son d'un morceau publié seul (un quart d'heure au plus)"
        ),
    )
    sound_name: str = Field(
        default="", max_length=80, description="Le nom de mon son (s'il est à moi) ; vide : « Son original »"
    )
    sound_open: bool = Field(default=True, description="Mon son est ouvert à la reprise par les autres")
    habillage: str = Field(default="", description="Morceau seul : platine, magneto, pochette ou onde")
    credits: list[CreditIn] = Field(default_factory=list, max_length=10)
    reply_to: str = Field(
        default="",
        max_length=36,
        description="Une suite dans l'infini : celle de mes œuvres qu'elle continue ; vide sinon",
    )
    project_id: str = Field(
        default="", max_length=36, description="L'œuvre d'un de mes projets : l'équipe créditée est confirmée d'office"
    )
    battle_id: str = Field(
        default="",
        max_length=36,
        description="Ma participation à ce duel (battles, version D) : anonyme jusqu'à la fin du vote ; vide sinon",
    )
    montage: Montage = Field(
        default_factory=Montage,
        description="Une seule vidéo montée sur des pistes, faite des médias du brouillon ; sans prise : un carrousel",
    )
    page: PageIn | SkipJsonSchema[None] = Field(
        default=None, description="La forme « Un texte » : une page mise en forme, sans média ; vide : aucune"
    )
    pages: list[PageIn] = Field(
        default_factory=list,
        max_length=MAX_MEDIA,
        description="La forme « Un texte » en plusieurs pages (un carrousel) ; si elle est donnée, `page` est ignoré",
    )
    remix_open: bool = Field(default=True, description="« La remixer » : les autres pourront la reprendre")
    battle_open: bool = Field(default=True, description="Ouverte aux battles : Diniz pourra la mettre en duel")

    @field_validator("habillage")
    @classmethod
    def _known_habillage(cls, value: str) -> str:
        if value and value not in HABILLAGES:
            raise ValueError("Habillage inconnu.")
        return value

    @field_validator("sound_upload_id", "sound_track_id", "reply_to", "project_id", "battle_id")
    @classmethod
    def _uuid(cls, value: str) -> str:
        if value:
            uuid.UUID(value)
        return value


class DraftMediaOut(BaseModel):
    upload_id: uuid.UUID
    edit: MediaEdit
    ready: bool = Field(description="L'original est arrivé")
    url: str = Field(description="L'original, une fois arrivé ; vide avant")
    kind: str = Field(description="image, video ou audio ; vide tant qu'il n'est pas arrivé")


class DraftSoundOut(BaseModel):
    """Un son envoyé pour les pistes Son du montage, et où l'écouter une fois arrivé."""

    upload_id: str
    url: str = Field(description="Le son, une fois arrivé ; vide avant")


class DraftOut(BaseModel):
    id: uuid.UUID
    state: DraftState
    version: int
    text: str
    salon: str
    alt_text: str
    aspect: str
    media: list[DraftMediaOut]
    sound_upload_id: str = Field(description="Le son posé ; vide : aucun")
    sound_track_id: str = Field(default="", description="Le morceau de la bibliothèque libre posé ; vide : aucun")
    sound_start: float = Field(default=0, description="Où commence le passage du son, en secondes")
    sound_length: float = Field(default=60, description="La durée du son (passage ou pistes Son), en secondes")
    sound_name: str = Field(default="", description="Le nom de mon son ; vide : « Son original »")
    sound_open: bool = Field(default=True, description="Mon son est ouvert à la reprise")
    habillage: str
    credits: list[CreditIn]
    scheduled_at: str = Field(description="Date de publication programmée (ISO 8601) ; vide : aucune")
    failure: str = Field(description="Pourquoi la publication a échoué ; vide sinon")
    content_id: str = Field(description="L'œuvre créée, une fois publiée ; vide avant")
    reply_to: str = Field(description="Une suite dans l'infini : celle de mes œuvres qu'elle continue ; vide sinon")
    montage: Montage = Field(default_factory=Montage, description="Le montage ; sans prise : un carrousel")
    project_id: str = Field(default="", description="Le projet dont c'est l'œuvre ; vide sinon")
    battle_id: str = Field(default="", description="Le duel dont c'est la participation ; vide sinon")
    page: PageIn | SkipJsonSchema[None] = Field(
        default=None, description="La page (forme « Un texte ») ; la première, s'il y en a plusieurs ; vide : aucune"
    )
    pages: list[PageIn] = Field(default_factory=list, description="Toutes les pages, dans l'ordre ; vide : aucune")
    sound_files: list[DraftSoundOut] = Field(
        default_factory=list,
        description="Les sons envoyés des pistes Son et leur adresse : rouvert, le brouillon s'écoute",
    )
    remix_open: bool = Field(default=False, description="« La remixer » : les autres pourront la reprendre")
    remix_of: RemixOfOut | SkipJsonSchema[None] = Field(
        default=None, description="Un brouillon de remix : l'œuvre d'origine"
    )
    battle_open: bool = Field(default=True, description="Ouverte aux battles : Diniz pourra la mettre en duel")
    created_at: datetime
    updated_at: datetime


class RemixIn(BaseModel):
    content_id: uuid.UUID = Field(description="L'œuvre d'un autre à remixer (ouverte au remix)")


class PublishIn(BaseModel):
    key: str = Field(
        min_length=8, max_length=64, description="Clé unique de la demande : la répéter ne publie pas deux fois"
    )


class ScheduleIn(BaseModel):
    at: datetime = Field(description="Entre 5 minutes et 30 jours à partir de maintenant, avec son fuseau")

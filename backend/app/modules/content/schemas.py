import uuid
from datetime import datetime
from enum import StrEnum
from typing import Annotated, Literal

from pydantic import AfterValidator, BaseModel, Field, field_validator, model_validator
from pydantic.json_schema import SkipJsonSchema

from app.modules.content.models import CAPTION_MAX as CAPTION_MAX
from app.modules.content.models import HABILLAGES as HABILLAGES
from app.modules.media.schemas import MediaOut
from app.modules.music.schemas import MusicCreditOut
from app.shared.domains import ArtDomain

MAX_MEDIA = 10


def _salon(value: str) -> str:
    """Salon du Créatif, ou vide pour une publication libre (poème, pensée, moment de vie…)."""
    value = str(value.value) if isinstance(value, ArtDomain) else value
    if value and value not in {d.value for d in ArtDomain}:
        raise ValueError("Salon inconnu.")
    return value


Salon = Annotated[
    str,
    AfterValidator(_salon),
    Field(
        default="", max_length=20, description="Salon du Créatif (cinema, musique, photo…) ; vide : publication libre"
    ),
]


class CreditIn(BaseModel):
    handle: str = Field(min_length=1, max_length=30)
    role: str = Field(min_length=1, max_length=40, description="« au son », « à l'image »…")


PageLayout = Literal["page", "titre", "citation", "manuscrit"]
# Les papiers d'une page : ivoire, encre, nuit, bordeaux, olive, kraft.
PAPERS = ("#F2EEE6", "#0A0A0B", "#1E2A44", "#6B2E2E", "#2F3B2A", "#E8D9C0")
PAGE_BODY_MAX = 3000
# Un texte a autant de pages qu'un carrousel a de médias.
PAGES_MAX = MAX_MEDIA


class PageIn(BaseModel):
    """La forme « Un texte » : un poème, une page, mis en forme. Il reste un vrai texte (lisible par tous, cherchable,
    traduisible) : l'app le dessine ; l'image de l'œuvre n'en est que la couverture."""

    layout: PageLayout = Field(default="page", description="page, titre (grand titre), citation ou manuscrit")
    paper: str = Field(default=PAPERS[0], description="La couleur du papier, parmi les six de Diniz")
    heading: str = Field(default="", max_length=120, description="Le titre de la page ; vide : aucun")
    body: str = Field(default="", max_length=PAGE_BODY_MAX, description="Le texte de la page")

    @field_validator("paper")
    @classmethod
    def _known_paper(cls, value: str) -> str:
        if value.upper() not in PAPERS:
            raise ValueError("Papier inconnu.")
        return value.upper()

    @model_validator(mode="after")
    def _written(self) -> "PageIn":
        if not (self.heading.strip() or self.body.strip()):
            raise ValueError("Une page a un titre ou un texte.")
        return self


class ContentCreate(BaseModel):
    domain: Salon
    title: str = Field(
        default="", max_length=CAPTION_MAX, description="Texte de la publication, facultatif ; vide : aucun texte"
    )
    media_id: uuid.UUID = Field(description="Premier média, envoyé au préalable par POST /v1/media")
    extra_media_ids: list[uuid.UUID] = Field(
        default_factory=list, max_length=MAX_MEDIA - 1, description="Médias suivants du carrousel, dans l'ordre"
    )
    credits: list[CreditIn] = Field(
        default_factory=list, max_length=10, description="Personnes créditées (« au son »…)"
    )
    sound_media_id: str = Field(
        default="", max_length=36, description="Son posé sur la publication (média audio envoyé avant) ; vide : aucun"
    )
    alt_text: str = Field(
        default="", max_length=1000, description="Description de l'image pour les lecteurs d'écran ; vide : aucune"
    )
    habillage: str = Field(
        default="",
        description="Morceau publié seul : platine, magneto, pochette ou onde ; le son est `sound_media_id`, "
        "la photo (ou l'étiquette au titre) le premier média. Vide : publication ordinaire.",
    )
    page: PageIn | SkipJsonSchema[None] = Field(
        default=None, description="Un texte mis en page ; le premier média en est la couverture. Vide : aucun"
    )
    pages: list[PageIn] = Field(
        default_factory=list,
        max_length=PAGES_MAX,
        description="Un texte en plusieurs pages (un carrousel de pages) ; s'il est donné, `page` est ignoré",
    )
    remix_open: bool = Field(default=False, description="Les autres peuvent la reprendre dans une œuvre à eux")
    remix_of: uuid.UUID | SkipJsonSchema[None] = Field(
        default=None, description="Un remix : l'œuvre d'un autre qu'elle reprend (posé par un brouillon de remix)"
    )
    battle_open: bool = Field(
        default=True, description="Ouverte aux battles : Diniz peut la mettre en duel dans son salon"
    )

    def all_pages(self) -> list[PageIn]:
        """Les pages de l'œuvre : `pages`, ou la seule `page` d'une app plus ancienne."""
        return list(self.pages) or ([self.page] if self.page is not None else [])

    @field_validator("habillage")
    @classmethod
    def _known_habillage(cls, value: str) -> str:
        if value and value not in HABILLAGES:
            raise ValueError("Habillage inconnu.")
        return value


class ReplyCreate(ContentCreate):
    """Une suite dans l'infini : une œuvre comme une autre (texte facultatif, crédits, son), dans l'art de son choix."""


class BattleOpenIn(BaseModel):
    open: bool = Field(description="Vrai : Diniz peut mettre l'œuvre en duel dans son salon ; faux : jamais")


class ContentUpdate(BaseModel):
    """Modifier une œuvre publiée : son texte, la description de son image et ses crédits (le salon et les médias
    restent)."""

    title: str = Field(default="", max_length=CAPTION_MAX, description="Texte, facultatif")
    credits: list[CreditIn] = Field(max_length=10)
    alt_text: str | SkipJsonSchema[None] = Field(
        default=None, max_length=1000, description="La description de l'image ; absente : inchangée"
    )


class SalonIn(BaseModel):
    """Proposer une œuvre au Créatif (un salon) ou l'en retirer (vide)."""

    domain: Salon


class RemixOfOut(BaseModel):
    """L'œuvre d'origine d'un remix, telle que son crédit l'affiche : « Remix de @artiste · titre »."""

    content_id: uuid.UUID
    handle: str = Field(description="L'artiste d'origine ; vide si son compte n'est plus là")
    display_name: str
    title: str = Field(description="Le début du texte de l'œuvre d'origine")


class RemixLineOut(BaseModel):
    """Un remix sous l'œuvre d'origine (« Remixée par ») : son titre, sa vignette, son auteur."""

    content_id: uuid.UUID
    title: str = Field(description="Le début de son texte")
    thumbnail_url: str
    handle: str
    display_name: str
    created_at: datetime


class RemixOpenIn(BaseModel):
    open: bool = Field(description="Vrai : les autres peuvent la remixer (toujours avec mon nom dessus)")


class CreditOut(BaseModel):
    handle: str
    display_name: str
    avatar_url: str = Field(default="", description="Photo de profil ; vide : les initiales")
    role: str
    confirmed: bool = Field(description="La personne créditée a confirmé ; sinon le crédit est en attente")


class PendingCreditOut(BaseModel):
    """Un crédit reçu, à confirmer avant qu'il compte sur la face Pro."""

    id: uuid.UUID
    content_id: uuid.UUID
    title: str
    thumbnail_url: str
    role: str
    by_handle: str = Field(description="Qui a publié l'œuvre et crédite")
    by_name: str


class SoundStampOut(BaseModel):
    """Le cachet du son que porte une œuvre (« ♪ Nom · @auteur ») : un son à quelqu'un, l'original ou une reprise.
    `id` vide : aucun (un morceau de la bibliothèque a sa ligne de crédit à part)."""

    id: str = ""
    name: str = ""
    author_handle: str = Field(default="", description="Vide : l'auteur du son en a retiré son nom")
    is_original: bool = Field(default=False, description="Cette œuvre est celle où le son est né")
    cover_url: str = Field(default="", description="La pochette du son : l'image de son œuvre d'origine")


class ContentBrief(BaseModel):
    """Une œuvre en quelques champs : de quoi la classer dans un fil sans la construire."""

    id: uuid.UUID
    creator_id: uuid.UUID
    domain: str
    created_at: datetime
    battle_id: uuid.UUID | None = None


class WorkDigest(BaseModel):
    """Une œuvre en quelques champs, lue par lots : sa vignette et ses crédits (non refusés, dans l'ordre), sans
    construire toute l'œuvre. Pour les cartes de talents."""

    id: uuid.UUID
    creator_id: uuid.UUID
    domain: str
    created_at: datetime
    media_url: str
    media_kind: str
    credit_ids: list[uuid.UUID] = Field(default_factory=list)


class ContentOut(BaseModel):
    id: uuid.UUID
    creator_id: uuid.UUID
    domain: str = Field(description="Salon du Créatif ; vide : publication libre")
    title: str = Field(description="Texte de la publication (2 200 caractères au plus)")
    media: MediaOut = Field(description="Premier média")
    gallery: list[MediaOut] = Field(description="Tous les médias du carrousel, le premier compris")
    sound_url: str = Field(
        description="Son joué en boucle sur la publication, à joindre à l'adresse du serveur ; vide : aucun"
    )
    credits: list[CreditOut]
    alt_text: str = Field(description="Description de l'image pour les lecteurs d'écran ; vide si non renseignée")
    imported_from: str = Field(description="« instagram » pour une œuvre importée, vide sinon")
    original_date: str = Field(
        description="Date de publication d'origine (AAAA-MM-JJ) d'une œuvre importée, vide sinon"
    )
    battle_id: str = Field(description="Battle à laquelle l'œuvre participe, vide sinon")
    habillage: str = Field(
        default="", description="Morceau seul : platine, magneto, pochette ou onde (dessiné par l'app) ; vide sinon"
    )
    continued: bool = Field(
        default=False,
        description="Elle fait partie d'un fil de l'infini (continuée, ou suite) : l'app montre ∞, qui ouvre le fil",
    )
    music_credits: list[MusicCreditOut] = Field(
        default_factory=list, description="Les morceaux de la bibliothèque libre qu'elle utilise, à créditer"
    )
    sound: SoundStampOut = Field(
        default_factory=SoundStampOut, description="Le cachet du son qu'elle porte (le premier, s'il y en a plusieurs)"
    )
    warning: str = Field(
        default="",
        description="Avertissement avant de la voir, floutée (« nudite », « violence », « sensible ») ; vide : aucun",
    )
    sounds: list[SoundStampOut] = Field(
        default_factory=list,
        description="Tous les sons qu'elle porte, dans l'ordre où ils sont posés : chacun garde le nom de son auteur",
    )
    page: PageIn | SkipJsonSchema[None] = Field(
        default=None, description="Un texte mis en page, que l'app dessine (sa première page) ; vide : aucun"
    )
    pages: list[PageIn] = Field(
        default_factory=list, description="Toutes ses pages, dans l'ordre (un carrousel de pages) ; vide : aucun texte"
    )
    remix_open: bool = Field(default=False, description="Les autres peuvent la reprendre dans une œuvre à eux")
    remix_of: "RemixOfOut | SkipJsonSchema[None]" = Field(
        default=None,
        description="Un remix : l'œuvre d'origine et son artiste (crédit qui ne se retire pas) ; absent sinon",
    )
    battle_open: bool = Field(
        default=True, description="Ouverte aux battles : Diniz peut la mettre en duel dans son salon"
    )
    created_at: datetime


class ModerationState(StrEnum):
    """Masquée : retirée de la vue le temps de l'examen. Retirée : contraire aux règles, après examen."""

    MASKED = "masked"
    REMOVED = "removed"
    # En attente de l'examen automatique : invisible tant qu'il n'est pas passé (rien ne paraît sans examen).
    PENDING = "pending"

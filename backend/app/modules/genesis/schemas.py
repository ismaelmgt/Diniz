import uuid

from pydantic import BaseModel, Field
from pydantic.json_schema import SkipJsonSchema

from app.modules.feed.schemas import CreatorOut
from app.modules.media.schemas import MediaOut


class GenesisIn(BaseModel):
    title: str = Field(min_length=1, max_length=80, description="Le nom de l'œuvre en train de naître")


class FragmentIn(BaseModel):
    media_id: uuid.UUID = Field(description="Une photo ou une vidéo d'une minute au plus, envoyée par moi")
    note: str = Field(default="", max_length=140, description="Un mot sur ce moment ; vide : aucun")
    sound_track_id: str = Field(
        default="", description="Un morceau de la bibliothèque libre joué dessus ; vide : aucun"
    )
    sound_start: float = Field(default=0.0, ge=0, description="Où le morceau commence, en secondes")


class StorySoundOut(BaseModel):
    """Le morceau joué sur une story, avec son crédit (affiché, comme sur une œuvre)."""

    title: str
    artist: str
    credit: str
    url: str = Field(description="Le fichier son, chez sa source")
    start: float = Field(description="Où il commence, en secondes")


class AttachIn(BaseModel):
    content_id: uuid.UUID = Field(description="L'œuvre publiée née de cette Genèse (la mienne)")


class GenesisOut(BaseModel):
    """Une de mes Genèses : pour choisir où ranger un fragment, et pour l'attacher à une œuvre."""

    id: uuid.UUID
    title: str
    fragments: int
    content_id: str = Field(description="L'œuvre à laquelle elle est attachée ; vide tant qu'elle est en cours")
    created_at: str
    last_fragment_at: str = Field(description="Dernier fragment (ISO 8601) ; vide : aucun")


class FragmentOut(BaseModel):
    id: uuid.UUID
    genesis_id: uuid.UUID
    genesis_title: str
    media: MediaOut
    note: str
    created_at: str
    day: int = Field(description="Jour de la Genèse où il a été posé (1 : le jour du premier fragment)")
    index: int = Field(description="Sa place dans la Genèse, à partir de 1")
    total: int = Field(description="Nombre de fragments de la Genèse")
    sealed: bool = Field(description="Empreinte inscrite sur KHIS Rights")
    sealed_at: str = Field(description="Date du sceau (ISO 8601) ; vide sinon")
    seen: bool = Field(description="Déjà vu par moi")
    sound: StorySoundOut | SkipJsonSchema[None] = Field(
        default=None, description="Le morceau joué dessus ; absent sinon"
    )


class RailEntryOut(BaseModel):
    """Une vignette de la rangée en haut de Messages : un artiste qui a posé des fragments ces dernières 24 h."""

    creator: CreatorOut
    cover: MediaOut = Field(description="Son dernier fragment")
    fragments: int = Field(description="Fragments visibles (les dernières 24 h)")
    unseen: int = Field(description="Ceux que je n'ai pas encore vus")
    is_me: bool
    last_at: str


class WorkGenesisOut(BaseModel):
    """La naissance d'une œuvre publiée, sous l'œuvre : tous ses fragments, dans l'ordre."""

    genesis_id: uuid.UUID
    title: str
    fragments: list[FragmentOut]
    first_at: str = Field(description="Premier fragment (ISO 8601)")
    last_at: str = Field(description="Dernier fragment (ISO 8601)")
    first_sealed_at: str = Field(description="Premier sceau KHIS Rights : l'antériorité prouvée ; vide sinon")

import uuid

from pydantic import BaseModel, Field

from app.modules.aura.schemas import AuraSummary
from app.modules.feed.schemas import CreatorOut, FeedItem
from app.modules.media.schemas import MediaOut


class EchoCardOut(BaseModel):
    """Une œuvre en vignette : dans le portefeuille, une pile ou les échos enregistrés."""

    id: uuid.UUID
    media: MediaOut = Field(description="Premier média, pour la vignette")
    domain: str = Field(description="Son art (salon) ; vide : non précisé")
    creator: CreatorOut


class EchoStepOut(BaseModel):
    """Une étape du fil d'Ariane : une œuvre du fil et son nom (« Départ », « Suite 2 », « Suite 2 · B »)."""

    id: uuid.UUID
    label: str


class EchoNodeOut(BaseModel):
    """Une œuvre dans le plan du fil, dans l'ordre de lecture (chaque chemin jusqu'au bout, le plus ancien d'abord)."""

    card: EchoCardOut
    parent_id: str = Field(description="L'œuvre qu'elle continue ; vide pour le départ")
    depth: int = Field(description="0 pour le départ, puis 1, 2…")
    label: str = Field(description="« Départ », « Suite 2 », « Suite 2 · B » quand le niveau a plusieurs variantes")


class EchoTreeOut(BaseModel):
    """Le plan d'un fil : toutes ses suites et leurs variantes, comme des histoires alternatives."""

    root_id: uuid.UUID
    nodes: list[EchoNodeOut]


class EchoWorkOut(BaseModel):
    """Une œuvre dans l'infini : en grand, avec son portefeuille (celle qu'elle continue, puis ses suites)."""

    work: FeedItem
    mother: list[EchoCardOut] = Field(description="L'œuvre qu'elle continue : un élément, sinon vide (œuvre de départ)")
    replies: list[EchoCardOut] = Field(
        description="Ses suites (les chemins ouverts par l'artiste), la plus récente d'abord"
    )
    saved: bool = Field(description="Le lecteur connecté l'a enregistrée dans ses échos")
    path: list[EchoStepOut] = Field(default_factory=list, description="Le fil d'Ariane, du départ jusqu'à elle")
    continue_block: str = Field(
        default="",
        description="À son auteur : pourquoi elle ne peut plus être continuée (plafond du fil) ; vide sinon",
    )


class EchoGalleryItemOut(BaseModel):
    """Une pile de l'infini : l'œuvre de départ dessus, ses suites qui dépassent derrière."""

    card: EchoCardOut = Field(description="L'œuvre de départ du fil")
    title: str = Field(description="La première ligne de son texte ; vide si elle n'en a pas")
    echoes: int = Field(description="Le nombre de suites du fil, toutes variantes comprises")
    arts: list[str] = Field(
        description="Le chemin des arts, du départ à la suite la plus récente de chaque niveau (vide : non précisé)"
    )
    under: list[MediaOut] = Field(description="Jusqu'à trois de ses suites, sous la pile")
    aura: AuraSummary = Field(description="L'aura de l'œuvre de départ")
    branches: int = Field(
        default=0, description="Le nombre de variantes : chaque chemin de plus ouvert depuis une œuvre"
    )
    depth: int = Field(default=0, description="La profondeur du fil : le nombre de suites du plus long chemin")
    last_at: str = Field(default="", description="La date de la suite la plus récente (ISO 8601) ; vide : aucune")
    following: bool = Field(default=False, description="Le lecteur suit l'auteur du fil")

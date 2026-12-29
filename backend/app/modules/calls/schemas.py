import uuid
from datetime import datetime
from enum import StrEnum

from pydantic import BaseModel, Field

from app.modules.aura.schemas import AuraSummary
from app.modules.content.schemas import ContentOut
from app.modules.feed.schemas import CreatorOut
from app.shared.domains import ArtDomain


class CallListing(StrEnum):
    OPEN = "open"
    SPOTLIGHT = "spotlight"  # clôturés depuis moins de 14 jours : podium mis en avant dans le salon
    CLOSED = "closed"


class CallIn(BaseModel):
    domain: ArtDomain
    theme: str = Field(min_length=2, max_length=80)
    duration_days: int = Field(description="3, 7 ou 14 jours")


class CallEntryIn(BaseModel):
    title: str = Field(min_length=1, max_length=2200, description="Texte de la publication")
    media_id: uuid.UUID = Field(description="Média envoyé au préalable par POST /v1/media")


class CallVoteIn(BaseModel):
    content_id: uuid.UUID
    points: int = Field(ge=1, le=2)


class PodiumOut(BaseModel):
    """Place d'un créateur sur le podium d'un appel clôturé."""

    call_id: str
    theme: str
    domain: ArtDomain
    rank: int
    entries_count: int
    ended_at: datetime
    content_id: uuid.UUID


class CallEntryOut(BaseModel):
    content: ContentOut
    author: CreatorOut
    aura: AuraSummary
    my_points: int = Field(description="Points de réserve que j'ai donnés à cette œuvre")
    is_mine: bool = Field(description="C'est mon œuvre : je ne peux pas voter pour elle")
    score: float = Field(description="Points pondérés reçus, révélés à la clôture (0 avant)")
    rank: int = Field(description="Rang à la clôture (0 avant)")


class CallOut(BaseModel):
    id: str
    domain: ArtDomain
    theme: str
    organizer: CreatorOut
    status: str = Field(description="open | closed")
    ends_at: datetime
    entries_count: int
    reserve: int = Field(description="Points de réserve offerts à chaque visiteur")
    reserve_left: int = Field(description="Ce qu'il me reste à donner (0 sans connexion)")
    can_vote: bool = Field(description="Je peux voter : connecté et appel ouvert")
    my_entry_sent: bool
    can_enter: bool = Field(description="Je peux envoyer une œuvre : connecté, pas organisateur, pas déjà inscrit")
    entries: list[CallEntryOut] = Field(description="Ordre tournant pendant l'appel, classement après la clôture")

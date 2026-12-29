import uuid
from datetime import datetime
from enum import StrEnum

from pydantic import BaseModel, Field

from app.modules.aura.schemas import DomainAuraOut
from app.modules.feed.schemas import CreatorOut, FeedItem
from app.shared.domains import ArtDomain


class PalmaresKind(StrEnum):
    CALL = "call"
    BATTLE = "battle"


class PalmaresOut(BaseModel):
    """Une ligne du palmarès : podium d'un appel à œuvres ou résultat de battle."""

    kind: PalmaresKind
    event_id: str
    theme: str
    domain: ArtDomain
    rank: int
    entries_count: int
    ended_at: datetime


BIO_MAX, PRONOUNS_MAX, LINKS_MAX, PINS_MAX = 150, 30, 3, 3


class ProfileUpdateIn(BaseModel):
    """Ce que je personnalise sur mon profil ; l'identifiant, lui, ne change pas."""

    display_name: str = Field(min_length=1, max_length=60)
    bio: str = Field(default="", max_length=BIO_MAX, description="Présentation, 150 signes au plus")
    pronouns: str = Field(default="", max_length=PRONOUNS_MAX, description="Facultatifs")
    links: list[str] = Field(
        default_factory=list, max_length=LINKS_MAX, description="3 au plus ; https:// ajouté si besoin"
    )
    avatar_media_id: str = Field(
        default="",
        max_length=36,
        description="Nouvelle photo : une image envoyée avant (POST /v1/media) ; vide : inchangée",
    )
    remove_avatar: bool = Field(default=False, description="Retirer la photo : les initiales reviennent")


class PinsIn(BaseModel):
    work_ids: list[uuid.UUID] = Field(max_length=PINS_MAX, description="Mes œuvres épinglées, dans l'ordre (3 au plus)")


class CreatorProfileOut(BaseModel):
    """Profil public, vitrine d'un créateur. Le nombre d'abonnés n'est pas mis en avant."""

    creator: CreatorOut
    is_following: bool = Field(description="Vrai quand le lecteur connecté suit ce créateur")
    is_me: bool = Field(description="Vrai quand c'est le profil du lecteur connecté")
    is_private: bool = Field(description="Profil privé")
    is_locked: bool = Field(
        description="Vitrine masquée : profil privé et lecteur non accepté ; œuvres et palmarès vides"
    )
    is_requested: bool = Field(description="Vrai quand ma demande d'abonnement attend la réponse")
    is_blocked: bool = Field(description="Vrai quand j'ai bloqué ce compte : vitrine masquée, Débloquer proposé")
    bio: str = Field(default="", description="Présentation")
    pronouns: str = Field(default="", description="Pronoms, facultatifs")
    links: list[str] = Field(default_factory=list, description="Liens, 3 au plus")
    pinned: list[str] = Field(
        default_factory=list, description="Œuvres épinglées ; elles ouvrent la liste des œuvres, dans cet ordre"
    )
    pinned_threads: list[str] = Field(default_factory=list, description="Fils épinglés en tête de l'onglet Infinite")
    pinned_collabs: list[str] = Field(
        default_factory=list, description="Collaborations épinglées en tête de l'onglet Collab"
    )
    auras: list[DomainAuraOut] = Field(description="Aura par salon, distinction pairs / public")
    works: list[FeedItem] = Field(
        description="Œuvres récentes ; les participations de battle en cours restent anonymes"
    )
    palmares: list[PalmaresOut] = Field(
        description="Podiums d'appels et résultats de battles, du plus récent au plus ancien"
    )

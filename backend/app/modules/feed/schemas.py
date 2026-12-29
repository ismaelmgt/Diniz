from datetime import datetime

from pydantic import BaseModel, Field
from pydantic.json_schema import SkipJsonSchema

from app.modules.aura.schemas import AuraSummary
from app.modules.content.schemas import ContentOut


class CreatorOut(BaseModel):
    handle: str
    display_name: str
    avatar_url: str = Field(default="", description="Photo de profil ; vide : les initiales")


class FeedBattleTag(BaseModel):
    battle_id: str
    theme: str
    entries_count: int
    ends_at: datetime


class FeedItem(BaseModel):
    content: ContentOut
    creator: CreatorOut = Field(description="« Participation anonyme » pour une battle en cours")
    aura: AuraSummary
    battle: list[FeedBattleTag] = Field(description="Bandeau de battle : un élément si l'œuvre y participe, sinon vide")
    palier: int = Field(ge=0, le=12, description="Palier du créateur dans le salon de l'œuvre (0 si anonyme)")
    is_following: bool = Field(description="Vrai quand le lecteur connecté suit ce créateur")
    why: str = Field(default="", description="Pourquoi elle est là, dans les fils (DSA, art. 27) ; vide ailleurs")
    genesis_fragments: int = Field(
        default=0, description="Stories qui racontent la naissance de l'œuvre (sous l'œuvre) ; 0 : aucune"
    )
    relayed_by: CreatorOut | SkipJsonSchema[None] = Field(
        default=None, description="Pour toi : quelqu'un que tu suis l'a relayée (« relayé par ») ; absent sinon"
    )
    aura_by: CreatorOut | SkipJsonSchema[None] = Field(
        default=None,
        description="Pour toi : quelqu'un que tu suis lui a donné de l'aura (personne ne l'a relayée) ; absent sinon",
    )

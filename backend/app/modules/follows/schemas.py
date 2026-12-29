from datetime import datetime

from pydantic import BaseModel, Field

from app.modules.feed.schemas import CreatorOut


class FollowOut(BaseModel):
    following: bool = Field(description="Vrai quand je suis abonné à ce créateur")
    requested: bool = Field(description="Vrai quand ma demande attend la réponse d'un profil privé")


class FollowRequestOut(BaseModel):
    """Une demande d'abonnement reçue."""

    requester: CreatorOut
    requested_at: datetime


class PrivacyIn(BaseModel):
    is_private: bool = Field(description="Vrai pour réserver la vitrine aux abonnés acceptés")


class BlockedOut(BaseModel):
    account: CreatorOut
    blocked_at: datetime


class FollowingOut(BaseModel):
    """Un artiste que je suis, et depuis quand (visible par moi seul)."""

    account: CreatorOut
    since: datetime


class FollowerOut(BaseModel):
    """Un compte abonné à moi, et depuis quand (visible par moi seul)."""

    account: CreatorOut
    since: datetime


class MutedOut(BaseModel):
    account: CreatorOut
    muted_at: datetime

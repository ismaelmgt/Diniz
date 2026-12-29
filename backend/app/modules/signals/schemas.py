import uuid
from datetime import datetime
from enum import StrEnum

from pydantic import BaseModel, Field


class Surface(StrEnum):
    """Où l'œuvre a été vue."""

    FEED_RECENT = "feed_recent"
    FEED_FOR_YOU = "feed_for_you"
    FEED_FOLLOWING = "feed_following"
    SALON_LIBRARY = "salon_library"
    BATTLE = "battle"
    CALL = "call"
    PROFILE = "profile"


class WorkViewIn(BaseModel):
    content_id: uuid.UUID
    surface: Surface
    position: int = Field(ge=0, description="Rang de l'œuvre dans la liste affichée")
    dwell_ms: int = Field(ge=0, le=3_600_000, description="Temps passé sur l'œuvre")
    watched_ratio: float = Field(ge=0, le=1, description="Part regardée (1 pour une image affichée)")
    seen_at: datetime


class SignalBatchIn(BaseModel):
    views: list[WorkViewIn] = Field(max_length=100)


class SignalBatchOut(BaseModel):
    accepted: int


class ViewRecord(BaseModel):
    """Un visionnage, pour les statistiques du créateur de l'œuvre (jamais l'identité de qui a vu)."""

    content_id: uuid.UUID
    surface: Surface
    watched_ratio: float
    seen_at: datetime

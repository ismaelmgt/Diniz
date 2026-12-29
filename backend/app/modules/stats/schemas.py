from datetime import datetime
from enum import StrEnum

from pydantic import BaseModel, Field

from app.modules.content.schemas import ContentOut
from app.modules.feed.schemas import CreatorOut


class Period(StrEnum):
    WEEK = "7d"
    MONTH = "30d"
    ALL = "all"


class MyStatsOut(BaseModel):
    """Mes statistiques, visibles par moi seul. L'aura compte les points pondérés, comme sur les œuvres."""

    period: Period
    followers_count: int = Field(description="Abonnés acceptés ; jamais montré aux autres")
    aura_received: float = Field(description="Aura positive reçue sur la période")
    aura_negative: float = Field(description="Aura négative reçue sur la période (valeur négative ou nulle)")
    has_trend: bool = Field(description="Faux pour « tout », ou sans aura sur la période précédente")
    trend_pct: float = Field(description="Évolution de l'aura reçue par rapport à la période précédente, en %")
    donors_count: int
    views: int
    completion_rate: float = Field(description="Part des vues regardées jusqu'au bout (0 à 1)")
    aura_given: float = Field(description="Points d'aura que j'ai donnés sur la période")
    creators_supported: int


class DonorOut(BaseModel):
    """Ce qu'une personne m'a donné sur la période. Les dons sont publics : rien de caché n'est révélé."""

    giver: CreatorOut
    aura: float = Field(description="Aura nette donnée (positive moins négative)")
    gifts_count: int
    is_close: bool = Field(description="Vrai quand cette personne est abonnée à moi : un « proche »")
    last_given_at: datetime


class ViewSources(BaseModel):
    feed: float = Field(description="Part des vues venues du fil (0 à 1)")
    salon: float = Field(description="Part venue des salons, battles et appels")
    profile: float = Field(description="Part venue des profils")


class WorkStatsOut(BaseModel):
    """Métriques d'une de mes œuvres, visibles par moi seul."""

    content: ContentOut
    aura_positive: float
    aura_negative: float
    has_trend: bool = Field(description="Faux s'il n'y avait aucune aura avant aujourd'hui")
    trend_today_pct: float = Field(description="Aura gagnée aujourd'hui par rapport à l'aura d'avant, en %")
    donors_count: int
    views: int
    completion_rate: float
    sources: ViewSources

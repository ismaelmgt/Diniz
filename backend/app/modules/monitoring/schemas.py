import uuid
from datetime import date, datetime
from typing import Literal

from pydantic import BaseModel, Field

from app.modules.moderation.schemas import ModerationAction


class AutomatedOut(BaseModel):
    """Une décision de l'examen automatique, avec ce qu'il a vu : de quoi la revoir, et la corriger au besoin."""

    decision_id: uuid.UUID
    content_id: str
    action: ModerationAction
    reason: str
    statement: str
    created_at: datetime
    title: str = Field(description="Première ligne du texte de l'œuvre ; vide sans texte")
    author_handle: str
    thumbnail_url: str = Field(description="L'image de l'œuvre (ou la couverture d'une vidéo)")
    media_kind: str
    scores: dict[str, float] = Field(description="sexual, nudity, gore, graphic : de 0 à 1, au plus haut")
    superseded: bool = Field(description="Une décision plus récente l'a remplacée (une personne l'a corrigée)")
    checked: bool = Field(default=False, description="Une personne l'a revue et laissée telle quelle")


class MeterOut(BaseModel):
    key: str = Field(description="day, month, disk")
    used: int
    limit: int


class ServiceOut(BaseModel):
    key: str = Field(description="sightengine, openai, registry, disk, pending")
    state: Literal["ok", "warn", "down", "off"] = Field(
        description="ok ; warn : approche d'une limite ; down : ne répond pas ou limite atteinte ; off : pas branché"
    )
    count: int = Field(default=0, description="pending : œuvres en attente d'examen")
    meters: list[MeterOut]


class HealthOut(BaseModel):
    services: list[ServiceOut]
    checked_at: datetime


# ── la section DINIZ du Moniteur : des nombres, jamais une personne (monitoring/audience.py)


class DayCount(BaseModel):
    day: date
    count: int


class ShareCount(BaseModel):
    key: str
    count: int


class CohortOut(BaseModel):
    week: date = Field(description="Le lundi de la semaine de création des comptes")
    size: int
    retained: dict[str, float | None] = Field(
        description="J+1, J+7, J+14, J+30 → part des comptes revenus ; vide si pas encore atteint"
    )


class FunnelStep(BaseModel):
    key: str
    label: str
    count: int


class AudienceOut(BaseModel):
    days: int
    generated_at: datetime
    accounts_total: int
    new_accounts: list[DayCount]
    active: list[DayCount] = Field(
        description="Comptes actifs par jour : regardé, publié, donné de l'aura, suivi, ou utilisé l'app"
    )
    publications: list[DayCount]
    aura_gifts: list[DayCount]
    dau: int
    wau: int
    mau: int
    retention_d7: float | None
    retention_d30: float | None
    cohorts: list[CohortOut]
    funnel: list[FunnelStep]
    surfaces: list[ShareCount] = Field(description="Vues d'œuvres par écran (fil, salon, profil…)")
    domains: list[ShareCount] = Field(description="Publications par domaine")
    devices: list[ShareCount] = Field(description="Appareils utilisés ces 30 jours, par famille")


class TrafficMinute(BaseModel):
    minute: datetime
    requests: int
    errors: int
    p95_ms: float
    bytes: int


class RouteOut(BaseModel):
    route: str
    requests: int
    p50_ms: float
    p95_ms: float
    error_rate: float


class TrafficOut(BaseModel):
    minutes: int
    generated_at: datetime
    readable: bool = Field(description="Le journal de Caddy a pu être lu")
    error: str = ""
    requests: int = 0
    per_second: float = 0.0
    peak_per_minute: int = 0
    peak_at: datetime | None = None
    p50_ms: float = 0.0
    p95_ms: float = 0.0
    error_rate: float = 0.0
    bytes_out: int = 0
    codes: list[ShareCount] = []
    clients: list[ShareCount] = []
    routes: list[RouteOut] = []
    series: list[TrafficMinute] = []


class StoreRevenueOut(BaseModel):
    days: int
    generated_at: datetime
    production_transactions: int
    sandbox_transactions: int
    licences_cents: list[DayCount] = Field(description="Licences vendues par jour, en centimes d'euro (prix public)")
    new_subscriptions: list[DayCount]
    active_subscriptions: int
    refunds: int
    refund_rate: float | None
    by_product: list[ShareCount]

import uuid
from typing import Annotated

from fastapi import APIRouter, Depends, Query, status

from app.core.deps import SessionDep, SettingsDep
from app.core.errors import error_responses
from app.modules.identity.api import CurrentModerator
from app.modules.moderation.api import TEAM
from app.modules.monitoring import audience as mesures
from app.modules.monitoring.schemas import AudienceOut, AutomatedOut, HealthOut, StoreRevenueOut, TrafficOut
from app.modules.monitoring.service import MonitoringService

router = APIRouter(prefix="/v1/moderation", tags=["moderation"])


def _service(session: SessionDep, settings: SettingsDep) -> MonitoringService:
    return MonitoringService.for_session(session, settings)


Service = Annotated[MonitoringService, Depends(_service)]


@router.get(
    "/automated",
    operation_id="listAutomatedDecisions",
    openapi_extra=TEAM,
    summary="Ce que l'examen automatique a décidé ces derniers jours, avec ses scores (équipe de modération)",
    responses=error_responses(401, 403),
)
async def automated(
    moderator: CurrentModerator, service: Service, days: int = Query(default=7, ge=1, le=90)
) -> list[AutomatedOut]:
    return await service.automated(days)


@router.get(
    "/health",
    operation_id="getServicesHealth",
    openapi_extra=TEAM,
    summary="L'état des services dont Diniz dépend : quotas, registre, disque, examen (équipe de modération)",
    responses=error_responses(401, 403),
)
async def health(moderator: CurrentModerator, service: Service) -> HealthOut:
    return await service.health()


@router.post(
    "/automated/{decision_id}/check",
    operation_id="checkAutomatedDecision",
    openapi_extra=TEAM,
    summary="Une décision automatique revue et laissée telle quelle (elle sort de ce qui reste à revoir)",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401, 403, 404),
)
async def check(decision_id: uuid.UUID, moderator: CurrentModerator, service: Service) -> None:
    await service.check(moderator, decision_id)


# ── la section DINIZ du Moniteur : l'audience, le trafic public, les revenus — des nombres, jamais une personne


@router.get(
    "/audience",
    operation_id="getAudience",
    openapi_extra=TEAM,
    summary="Actifs par jour, rétention par cohorte, parcours des nouveaux, écrans vus, appareils (équipe)",
    responses=error_responses(401, 403),
)
async def audience(
    moderator: CurrentModerator, session: SessionDep, days: int = Query(default=30, ge=1, le=90)
) -> AudienceOut:
    return await mesures.audience(session, days)


@router.get(
    "/traffic",
    operation_id="getTraffic",
    openapi_extra=TEAM,
    summary="Le trafic public, lu dans le journal de Caddy : requêtes, latence, erreurs, routes (équipe)",
    responses=error_responses(401, 403),
)
async def traffic(
    moderator: CurrentModerator, settings: SettingsDep, minutes: int = Query(default=60, ge=5, le=1440)
) -> TrafficOut:
    return mesures.trafic(settings.caddy_access_log, minutes)


@router.get(
    "/revenue",
    operation_id="getRevenue",
    openapi_extra=TEAM,
    summary="Les achats vérifiés (App Store, Google Play) : licences, abonnements, remboursements (équipe)",
    responses=error_responses(401, 403),
)
async def revenue(
    moderator: CurrentModerator, session: SessionDep, days: int = Query(default=30, ge=1, le=365)
) -> StoreRevenueOut:
    return await mesures.revenus(session, days)

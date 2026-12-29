import uuid
from typing import Annotated

from fastapi import APIRouter, Depends, Query
from fastapi.responses import Response

from app.core.deps import SessionDep, SettingsDep
from app.core.errors import error_responses
from app.modules.identity.api import CurrentAccount
from app.modules.stats.schemas import DonorOut, MyStatsOut, Period, WorkStatsOut
from app.modules.stats.service import StatsService

router = APIRouter(prefix="/v1/me/stats", tags=["statistiques"])


def _service(session: SessionDep, settings: SettingsDep) -> StatsService:
    return StatsService.for_session(session, settings)


Service = Annotated[StatsService, Depends(_service)]
PeriodQuery = Annotated[Period, Query(description="7d, 30d ou all")]


@router.get(
    "", operation_id="getMyStats", summary="Mes statistiques (visibles par moi seul)", responses=error_responses(401)
)
async def overview(account: CurrentAccount, service: Service, period: PeriodQuery = Period.MONTH) -> MyStatsOut:
    return await service.overview(account, period)


@router.get(
    "/donors",
    operation_id="listMyDonors",
    summary="Qui m'a donné de l'aura, et combien",
    responses=error_responses(401),
)
async def donors(account: CurrentAccount, service: Service, period: PeriodQuery = Period.MONTH) -> list[DonorOut]:
    return await service.donors(account, period)


@router.get("/works", operation_id="listMyWorkStats", summary="Métriques de mes œuvres", responses=error_responses(401))
async def works(account: CurrentAccount, service: Service, period: PeriodQuery = Period.ALL) -> list[WorkStatsOut]:
    return await service.works(account, period)


@router.get(
    "/works/{content_id}",
    operation_id="getMyWorkStats",
    summary="Métriques d'une de mes œuvres",
    responses=error_responses(401, 404),
)
async def work(
    content_id: uuid.UUID, account: CurrentAccount, service: Service, period: PeriodQuery = Period.ALL
) -> WorkStatsOut:
    return await service.work(account, content_id, period)


@router.get(
    "/export.csv",
    operation_id="exportMyStats",
    summary="Exporter mes statistiques en CSV (Excel, Numbers, Sheets)",
    responses={200: {"content": {"text/csv": {"schema": {"type": "string"}}}}, **error_responses(401)},
    response_class=Response,
)
async def export(account: CurrentAccount, service: Service, period: PeriodQuery = Period.ALL) -> Response:
    # BOM UTF-8 : Excel reconnaît alors les accents.
    body = "\ufeff" + await service.export_csv(account, period)
    return Response(
        content=body.encode("utf-8"),
        media_type="text/csv; charset=utf-8",
        headers={"Content-Disposition": 'attachment; filename="diniz-statistiques.csv"'},
    )

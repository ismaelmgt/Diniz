from typing import Annotated

from fastapi import APIRouter, Depends, status

from app.core.deps import SessionDep, SettingsDep
from app.core.errors import error_responses
from app.modules.identity.api import REPORTS, CurrentAccount, per_account
from app.modules.reports.schemas import ReportIn, ReportOut
from app.modules.reports.service import ReportService

router = APIRouter(prefix="/v1/reports", tags=["signalements"])


def _service(session: SessionDep, settings: SettingsDep) -> ReportService:
    return ReportService.for_session(session, settings)


Service = Annotated[ReportService, Depends(_service)]


@router.post(
    "",
    operation_id="createReport",
    summary="Signaler une œuvre, un compte ou un problème",
    status_code=status.HTTP_201_CREATED,
    responses=error_responses(401, 403, 404, 429),
    dependencies=[per_account("report", REPORTS)],
)
async def create_report(data: ReportIn, account: CurrentAccount, service: Service) -> ReportOut:
    return await service.report(account, data)


@router.get("/mine", operation_id="listMyReports", summary="Mes signalements", responses=error_responses(401))
async def my_reports(account: CurrentAccount, service: Service) -> list[ReportOut]:
    return await service.mine(account)

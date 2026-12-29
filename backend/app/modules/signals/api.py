from typing import Annotated

from fastapi import APIRouter, Depends, status

from app.core.deps import SessionDep
from app.modules.identity.api import OptionalAccount
from app.modules.signals.schemas import SignalBatchIn, SignalBatchOut
from app.modules.signals.service import SignalService

router = APIRouter(prefix="/v1/signals", tags=["signaux"])


def _service(session: SessionDep) -> SignalService:
    return SignalService.for_session(session)


@router.post(
    "/views",
    status_code=status.HTTP_202_ACCEPTED,
    operation_id="recordViews",
    summary="Journaliser des visionnages (entraînement futur de la recommandation)",
)
async def record_views(
    batch: SignalBatchIn, viewer: OptionalAccount, service: Annotated[SignalService, Depends(_service)]
) -> SignalBatchOut:
    return await service.record(viewer, batch)

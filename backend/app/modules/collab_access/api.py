from typing import Annotated

from fastapi import APIRouter, Depends

from app.core.deps import SessionDep, SettingsDep
from app.core.errors import error_responses
from app.modules.collab_access.schemas import CollabOut
from app.modules.collab_access.service import CollabAccessService
from app.modules.identity.api import CurrentAccount

router = APIRouter(prefix="/v1/me", tags=["collab"])


def _service(session: SessionDep, settings: SettingsDep) -> CollabAccessService:
    return CollabAccessService.for_session(session, settings)


Service = Annotated[CollabAccessService, Depends(_service)]


@router.get(
    "/collab",
    operation_id="getMyCollab",
    summary="Mon droit à Collab : abonnement en cours, invitation offerte",
    responses=error_responses(401),
)
async def my_collab(account: CurrentAccount, service: Service) -> CollabOut:
    return await service.status(account.id)

import uuid
from typing import Annotated

from fastapi import APIRouter, Depends, status

from app.core.deps import SessionDep, SettingsDep
from app.core.errors import error_responses
from app.modules.content.schemas import ContentOut, SalonIn
from app.modules.identity.api import CurrentAccount
from app.modules.works.service import WorkService

router = APIRouter(prefix="/v1/contents", tags=["oeuvres"])


def _service(session: SessionDep, settings: SettingsDep) -> WorkService:
    return WorkService.for_session(session, settings)


@router.delete(
    "/{content_id}",
    operation_id="deleteContent",
    summary="Supprimer mon œuvre (impossible pendant une battle ou un appel en cours)",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401, 404, 409),
)
async def delete_content(
    content_id: uuid.UUID, account: CurrentAccount, service: Annotated[WorkService, Depends(_service)]
) -> None:
    await service.delete(account, content_id)


@router.put(
    "/{content_id}/salon",
    operation_id="setContentSalon",
    summary="Proposer mon œuvre au Créatif (un salon) ou l'en retirer (vide)",
    responses=error_responses(401, 404, 409),
)
async def set_salon(
    content_id: uuid.UUID, data: SalonIn, account: CurrentAccount, service: Annotated[WorkService, Depends(_service)]
) -> ContentOut:
    return await service.set_salon(account, content_id, data.domain)

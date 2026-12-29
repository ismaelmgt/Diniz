from typing import Annotated

from fastapi import APIRouter, Depends, status

from app.core.deps import SessionDep, SettingsDep
from app.core.errors import error_responses
from app.modules.identity.api import CurrentAccount
from app.modules.mentions.schemas import MentionDetach, MentionsOut
from app.modules.mentions.service import MentionService

router = APIRouter(prefix="/v1/mentions", tags=["mentions"])


def _service(session: SessionDep, settings: SettingsDep) -> MentionService:
    return MentionService.for_session(session, settings)


Service = Annotated[MentionService, Depends(_service)]


@router.get(
    "",
    operation_id="listMentions",
    summary="Mes Mentions (moi seul les vois) : les œuvres qui reprennent mes sons ou me créditent",
    responses=error_responses(401),
)
async def mentions(me: CurrentAccount, service: Service) -> MentionsOut:
    return await service.mine(me)


@router.post(
    "/seen",
    operation_id="markMentionsSeen",
    summary="J'ai regardé mes Mentions : le point disparaît",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401),
)
async def seen(me: CurrentAccount, service: Service) -> None:
    await service.seen(me)


@router.post(
    "/detach",
    operation_id="detachMention",
    summary="Retirer mon nom d'une œuvre qui reprend mon son ou me crédite (elle reste en ligne, sans lien vers moi)",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(403, 401, 404),
)
async def detach(data: MentionDetach, me: CurrentAccount, service: Service) -> None:
    await service.detach(me, data)

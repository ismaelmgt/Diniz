import uuid
from typing import Annotated

from fastapi import APIRouter, Depends, status

from app.core.deps import SessionDep, SettingsDep
from app.core.errors import error_responses
from app.modules.content.schemas import (
    BattleOpenIn,
    ContentCreate,
    ContentOut,
    ContentUpdate,
    PendingCreditOut,
    RemixLineOut,
    RemixOpenIn,
)
from app.modules.content.service import ContentService
from app.modules.identity.api import PUBLICATIONS, CurrentAccount, OptionalAccount, per_account

router = APIRouter(prefix="/v1/contents", tags=["oeuvres"])
credits_router = APIRouter(prefix="/v1/credits", tags=["oeuvres"])


def _service(session: SessionDep, settings: SettingsDep) -> ContentService:
    return ContentService.for_session(session, settings)


Service = Annotated[ContentService, Depends(_service)]


@router.post(
    "",
    status_code=status.HTTP_201_CREATED,
    operation_id="publishContent",
    summary="Publier une œuvre",
    responses=error_responses(401, 404, 429),
    dependencies=[per_account("publication", PUBLICATIONS)],
)
async def publish(data: ContentCreate, account: CurrentAccount, service: Service) -> ContentOut:
    return await service.publish(account.id, data)


@router.get("/{content_id}", operation_id="getContent", summary="Lire une œuvre")
async def get_content(content_id: uuid.UUID, viewer: OptionalAccount, service: Service) -> ContentOut:
    return await service.get_for(viewer, content_id)


@router.patch(
    "/{content_id}",
    operation_id="updateContent",
    summary="Modifier le texte, la description de l'image et les crédits de mon œuvre",
    responses=error_responses(401, 403, 404),
)
async def update_content(
    content_id: uuid.UUID, data: ContentUpdate, account: CurrentAccount, service: Service
) -> ContentOut:
    return await service.update(account, content_id, data)


@router.put(
    "/{content_id}/remix-open",
    operation_id="setContentRemixOpen",
    summary="Ouvrir ou fermer mon œuvre au remix (les remix publiés restent, avec mon nom)",
    responses=error_responses(401, 403, 404),
)
async def set_remix_open(
    content_id: uuid.UUID, data: RemixOpenIn, account: CurrentAccount, service: Service
) -> ContentOut:
    return await service.set_remix_open(account, content_id, data.open)


@router.get(
    "/{content_id}/remixes",
    operation_id="listContentRemixes",
    summary="« Remixée par » : les remix de cette œuvre, les plus récents d'abord",
    responses=error_responses(404),
)
async def remixes(content_id: uuid.UUID, viewer: OptionalAccount, service: Service) -> list[RemixLineOut]:
    return await service.remixes(viewer, content_id)


@router.put(
    "/{content_id}/battle-open",
    operation_id="setContentBattleOpen",
    summary="Ouvrir ou fermer mon œuvre aux battles (Diniz la met en duel dans son salon)",
    responses=error_responses(401, 403, 404),
)
async def set_battle_open(
    content_id: uuid.UUID, data: BattleOpenIn, account: CurrentAccount, service: Service
) -> ContentOut:
    return await service.set_battle_open(account, content_id, data.open)


@credits_router.get(
    "/pending",
    operation_id="listPendingCredits",
    summary="Crédits reçus à confirmer",
    responses=error_responses(401),
)
async def pending_credits(account: CurrentAccount, service: Service) -> list[PendingCreditOut]:
    return await service.pending_credits(account)


@credits_router.post(
    "/{credit_id}/confirm",
    operation_id="confirmCredit",
    summary="Confirmer un crédit : la collaboration compte sur ma face Pro",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401, 404),
)
async def confirm_credit(credit_id: uuid.UUID, account: CurrentAccount, service: Service) -> None:
    await service.answer_credit(account, credit_id, accept=True)


@credits_router.post(
    "/{credit_id}/decline",
    operation_id="declineCredit",
    summary="Refuser un crédit : il disparaît de l'œuvre",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401, 404),
)
async def decline_credit(credit_id: uuid.UUID, account: CurrentAccount, service: Service) -> None:
    await service.answer_credit(account, credit_id, accept=False)

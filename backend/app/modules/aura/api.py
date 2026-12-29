import uuid
from typing import Annotated

from fastapi import APIRouter, Depends

from app.core.deps import SessionDep, SettingsDep
from app.core.errors import error_responses
from app.modules.aura.schemas import (
    AuraSummary,
    CreatorAuraOut,
    GiftIn,
    GiftOut,
    MyGiftOut,
    SetAuraIn,
    WithdrawOut,
    WorkDonorsOut,
)
from app.modules.aura.service import AuraService
from app.modules.identity.api import CurrentAccount, OptionalAccount

router = APIRouter(tags=["aura"])


def _service(session: SessionDep, settings: SettingsDep) -> AuraService:
    return AuraService.for_session(session, settings)


Service = Annotated[AuraService, Depends(_service)]


@router.post(
    "/v1/contents/{content_id}/aura",
    operation_id="giveAura",
    summary="Donner de l'aura à une œuvre",
    responses=error_responses(401, 403, 404),
)
async def give_aura(content_id: uuid.UUID, gift: GiftIn, account: CurrentAccount, service: Service) -> GiftOut:
    return await service.give(account, content_id, gift)


@router.put(
    "/v1/contents/{content_id}/aura/mine",
    operation_id="setMyWorkAura",
    summary="Régler mon don sur une œuvre (−5 à +5 ; 0 le reprend)",
    responses=error_responses(401, 403, 404),
)
async def set_my_work_aura(
    content_id: uuid.UUID, wanted: SetAuraIn, account: CurrentAccount, service: Service
) -> GiftOut:
    return await service.set_mine(account, content_id, wanted)


@router.get("/v1/contents/{content_id}/aura", operation_id="getContentAura", summary="Aura d'une œuvre")
async def content_aura(content_id: uuid.UUID, service: Service) -> AuraSummary:
    return (await service.summaries([content_id]))[content_id]


@router.get(
    "/v1/contents/{content_id}/aura/mine",
    operation_id="getMyWorkAura",
    summary="Mon don sur une œuvre (au plus 5 points, dans un seul sens)",
    responses=error_responses(401),
)
async def my_work_aura(content_id: uuid.UUID, account: CurrentAccount, service: Service) -> MyGiftOut:
    return await service.my_gift(account, content_id)


@router.get("/v1/accounts/{account_id}/aura", operation_id="getCreatorAura", summary="Aura d'un créateur, par domaine")
async def creator_aura(account_id: uuid.UUID, service: Service) -> CreatorAuraOut:
    return await service.creator_aura(account_id)


@router.delete(
    "/v1/contents/{content_id}/aura",
    operation_id="withdrawAura",
    summary="Reprendre mon don d'aura sur une œuvre (je peux ensuite redonner)",
    responses=error_responses(401, 403),
)
async def withdraw_aura(content_id: uuid.UUID, account: CurrentAccount, service: Service) -> WithdrawOut:
    return await service.withdraw(account, content_id)


@router.get(
    "/v1/contents/{content_id}/donors",
    operation_id="listWorkDonors",
    summary="Qui a donné ou retiré de l'aura à une œuvre (les dons sont publics)",
)
async def donors(content_id: uuid.UUID, viewer: OptionalAccount, service: Service) -> WorkDonorsOut:
    return await service.donors(content_id, viewer)

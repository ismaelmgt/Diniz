from typing import Annotated, Literal

from fastapi import APIRouter, Depends, Query

from app.core.deps import SessionDep, SettingsDep
from app.core.errors import error_responses
from app.modules.feed.schemas import CreatorOut
from app.modules.identity.api import CurrentAccount, OptionalAccount
from app.modules.identity.schemas import AccountOut
from app.modules.profiles.schemas import CreatorProfileOut, PinsIn, ProfileUpdateIn
from app.modules.profiles.service import ProfileService

router = APIRouter(prefix="/v1/creators", tags=["profils"])
# Mon profil : ce que je personnalise.
me_router = APIRouter(prefix="/v1/me", tags=["profils"])


def _service(session: SessionDep, settings: SettingsDep) -> ProfileService:
    return ProfileService.for_session(session, settings)


@router.get(
    "/search",
    operation_id="searchCreators",
    summary="Suggestions de comptes pendant la saisie d'un nom ou d'un @identifiant",
    responses=error_responses(401),
)
async def search_creators(
    account: CurrentAccount,
    service: Annotated[ProfileService, Depends(_service)],
    q: Annotated[str, Query(max_length=40)] = "",
) -> list[CreatorOut]:
    return await service.search(account, q)


@router.get(
    "/{handle}",
    operation_id="getCreatorProfile",
    summary="Profil public d'un créateur : aura, œuvres, palmarès",
    responses=error_responses(404),
)
async def creator_profile(
    handle: str, viewer: OptionalAccount, service: Annotated[ProfileService, Depends(_service)]
) -> CreatorProfileOut:
    return await service.by_handle(handle, viewer)


@me_router.put(
    "/profile",
    operation_id="updateMyProfile",
    summary="Personnaliser mon profil : photo, nom, présentation, pronoms, liens",
    responses=error_responses(401, 403, 404, 415, 422),
)
async def update_my_profile(
    data: ProfileUpdateIn, account: CurrentAccount, service: Annotated[ProfileService, Depends(_service)]
) -> AccountOut:
    return await service.update_mine(account, data)


@me_router.put(
    "/pins",
    operation_id="setMyPins",
    summary="Mes œuvres épinglées en tête de l'atelier (3 au plus, dans l'ordre)",
    responses=error_responses(401, 403, 404, 422),
)
async def set_my_pins(
    data: PinsIn, account: CurrentAccount, service: Annotated[ProfileService, Depends(_service)]
) -> AccountOut:
    return await service.pin(account, data)


@me_router.put(
    "/pins/{tab}",
    operation_id="setMyTabPins",
    summary="Épingler en tête de l'onglet Infinite (mes fils) ou Collab (mes collaborations), 3 au plus",
    responses=error_responses(401, 403, 404, 422),
)
async def set_my_tab_pins(
    tab: Literal["infinite", "collab"],
    data: PinsIn,
    account: CurrentAccount,
    service: Annotated[ProfileService, Depends(_service)],
) -> AccountOut:
    return await service.pin_tab(account, tab, data)

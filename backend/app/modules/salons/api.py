from typing import Annotated

from fastapi import APIRouter, Depends, Query

from app.core.deps import SessionDep, SettingsDep
from app.core.errors import error_responses
from app.modules.feed.schemas import FeedItem
from app.modules.identity.api import OptionalAccount
from app.modules.salons.schemas import LibrarySort, SalonCoverOut, TalentOut
from app.modules.salons.service import SalonService
from app.shared.domains import ArtDomain

router = APIRouter(prefix="/v1/salons", tags=["salons"])


def _service(session: SessionDep, settings: SettingsDep) -> SalonService:
    return SalonService.for_session(session, settings)


Service = Annotated[SalonService, Depends(_service)]


@router.get(
    "/covers",
    operation_id="getSalonCovers",
    summary="L'image de chaque salon ouvert : la première photo de ses œuvres les mieux placées en aura",
)
async def covers(service: Service) -> list[SalonCoverOut]:
    return await service.covers()


@router.get(
    "/library",
    operation_id="getAllSalonsLibrary",
    summary="Bibliothèque de tous les salons : leurs œuvres classées (aura, +, −, notées, disputées, fils…)",
)
async def library_all(
    service: Service,
    viewer: OptionalAccount,
    sort: LibrarySort = LibrarySort.AURA,
    limit: Annotated[int, Query(ge=1, le=100)] = 30,
) -> list[FeedItem]:
    return await service.library_all(sort, limit, viewer)


@router.get(
    "/talents",
    operation_id="getAllSalonsTalents",
    summary="Nouveaux talents de tous les salons, chacun avec son salon",
)
async def talents_all(service: Service, limit: Annotated[int, Query(ge=1, le=20)] = 10) -> list[TalentOut]:
    return await service.talents_all(limit)


@router.get(
    "/{domain}/library",
    operation_id="getSalonLibrary",
    summary="Bibliothèque d'un salon : œuvres classées (aura, +, −, notées, disputées, en hausse, fils, date)",
    responses=error_responses(404),
)
async def library(
    domain: ArtDomain,
    service: Service,
    viewer: OptionalAccount,
    sort: LibrarySort = LibrarySort.AURA,
    limit: Annotated[int, Query(ge=1, le=100)] = 30,
) -> list[FeedItem]:
    return await service.library(domain, sort, limit, viewer)


@router.get(
    "/{domain}/talents",
    operation_id="getSalonTalents",
    summary="Nouveaux talents d'un salon : reconnus par leurs pairs plus que par le public",
    responses=error_responses(404),
)
async def talents(
    domain: ArtDomain, service: Service, limit: Annotated[int, Query(ge=1, le=20)] = 10
) -> list[TalentOut]:
    return await service.talents(domain, limit)

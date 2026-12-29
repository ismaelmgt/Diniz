import uuid
from typing import Annotated

from fastapi import APIRouter, Depends, status

from app.core.deps import SessionDep, SettingsDep
from app.core.errors import error_responses
from app.modules.calls.schemas import CallEntryIn, CallIn, CallListing, CallOut, CallVoteIn
from app.modules.calls.service import CallService
from app.modules.identity.api import CurrentAccount, OptionalAccount
from app.shared.domains import ArtDomain

router = APIRouter(prefix="/v1/calls", tags=["appels"])


def _service(session: SessionDep, settings: SettingsDep) -> CallService:
    return CallService.for_session(session, settings)


Service = Annotated[CallService, Depends(_service)]


@router.post(
    "",
    status_code=status.HTTP_201_CREATED,
    operation_id="launchCall",
    summary="Lancer un appel à œuvres (palier 8 dans le domaine)",
    responses=error_responses(401, 403),
)
async def launch(data: CallIn, account: CurrentAccount, service: Service) -> CallOut:
    return await service.launch(account, data)


@router.get("", operation_id="listCalls", summary="Appels à œuvres ouverts, mis en avant ou clôturés")
async def listing(
    listing: CallListing, viewer: OptionalAccount, service: Service, domain: ArtDomain | None = None
) -> list[CallOut]:
    return await service.listing(listing, domain, viewer)


@router.get("/{call_id}", operation_id="getCall", summary="Détail d'un appel à œuvres", responses=error_responses(404))
async def detail(call_id: uuid.UUID, viewer: OptionalAccount, service: Service) -> CallOut:
    return await service.detail(call_id, viewer)


@router.post(
    "/{call_id}/entries",
    operation_id="enterCall",
    summary="Envoyer son œuvre à un appel",
    responses=error_responses(401, 403, 404, 409),
)
async def enter(call_id: uuid.UUID, data: CallEntryIn, account: CurrentAccount, service: Service) -> CallOut:
    return await service.enter(account, call_id, data)


@router.post(
    "/{call_id}/votes",
    operation_id="voteInCall",
    summary="Donner des points de réserve à une œuvre (2 au plus par œuvre, 5 en tout)",
    responses=error_responses(401, 403, 404),
)
async def vote(call_id: uuid.UUID, data: CallVoteIn, account: CurrentAccount, service: Service) -> CallOut:
    return await service.vote(account, call_id, data)

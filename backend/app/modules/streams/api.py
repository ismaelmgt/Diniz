import uuid
from typing import Annotated

from fastapi import APIRouter, Depends, Request, status

from app.core.deps import SessionDep, SettingsDep
from app.core.errors import error_responses
from app.modules.genesis.schemas import FragmentOut
from app.modules.identity.api import FRAGMENTS, STREAMS, CurrentAccount, per_account
from app.modules.streams.schemas import ReplayIn, StreamAccessOut, StreamIn, StreamOut
from app.modules.streams.service import StreamService

router = APIRouter(prefix="/v1", tags=["directs"])


def _service(session: SessionDep, settings: SettingsDep) -> StreamService:
    return StreamService.for_session(session, settings)


Service = Annotated[StreamService, Depends(_service)]


@router.post(
    "/me/streams",
    operation_id="startStream",
    summary="Lancer un direct : ses abonnés sont prévenus ; renvoie l'adresse et le jeton pour publier",
    status_code=status.HTTP_201_CREATED,
    dependencies=[per_account("direct", STREAMS)],
    responses=error_responses(401, 403, 404, 429),
)
async def start(data: StreamIn, account: CurrentAccount, service: Service) -> StreamAccessOut:
    return await service.start(account, data)


@router.post(
    "/me/streams/{stream_id}/end",
    operation_id="endStream",
    summary="Terminer mon direct",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401, 404),
)
async def end(stream_id: uuid.UUID, account: CurrentAccount, service: Service) -> None:
    await service.end(account, stream_id)


@router.get(
    "/streams",
    operation_id="listStreams",
    summary="Les directs en cours de ceux que je suis (et le mien)",
    responses=error_responses(401),
)
async def live(account: CurrentAccount, service: Service) -> list[StreamOut]:
    return await service.live(account)


@router.post(
    "/streams/{stream_id}/join",
    operation_id="joinStream",
    summary="Regarder un direct (ses abonnés seulement) : l'adresse et le jeton pour entrer",
    responses=error_responses(401, 403, 404),
)
async def join(stream_id: uuid.UUID, account: CurrentAccount, service: Service) -> StreamAccessOut:
    return await service.join(account, stream_id)


@router.post(
    "/me/streams/{stream_id}/replay",
    operation_id="replayStream",
    summary="Le revoir en story : l'enregistrement de mon direct devient une story",
    status_code=status.HTTP_201_CREATED,
    # Une rediffusion est une story : elle compte dans la même limite par jour.
    dependencies=[per_account("fragment", FRAGMENTS)],
    responses=error_responses(401, 403, 404, 409, 422),
)
async def replay(stream_id: uuid.UUID, data: ReplayIn, account: CurrentAccount, service: Service) -> FragmentOut:
    return await service.replay(account, stream_id, data)


@router.put(
    "/me/streams/{stream_id}/snapshot",
    operation_id="sendStreamSnapshot",
    summary="Une image de mon direct en cours (JPEG), pour sa vignette ; à renvoyer toutes les dix secondes",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401, 403, 404),
    openapi_extra={
        "requestBody": {"required": True, "content": {"image/jpeg": {"schema": {"type": "string", "format": "binary"}}}}
    },
)
async def snapshot(stream_id: uuid.UUID, request: Request, account: CurrentAccount, service: Service) -> None:
    data = bytearray()
    async for part in request.stream():
        data.extend(part)
        if len(data) > 1024 * 1024:
            break
    await service.snapshot(account, stream_id, bytes(data))

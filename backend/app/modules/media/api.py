import mimetypes
import uuid
from typing import Annotated

from fastapi import APIRouter, Depends, Query, Request, UploadFile, status

from app.core.deps import SessionDep, SettingsDep
from app.core.errors import error_responses
from app.modules.identity.api import CurrentAccount
from app.modules.media.schemas import FilterOut, MediaOut, UploadIn, UploadOut
from app.modules.media.service import CHUNK_SIZE, MediaRuleError, MediaService

router = APIRouter(prefix="/v1/media", tags=["medias"])
uploads_router = APIRouter(prefix="/v1/uploads", tags=["medias"])


def _service(session: SessionDep, settings: SettingsDep) -> MediaService:
    return MediaService.for_session(session, settings)


Service = Annotated[MediaService, Depends(_service)]


@router.post(
    "",
    status_code=status.HTTP_201_CREATED,
    operation_id="uploadMedia",
    summary="Envoyer une image ou une vidéo",
    responses=error_responses(401, 413, 415),
)
async def upload(file: UploadFile, account: CurrentAccount, service: Service) -> MediaOut:
    mime = file.content_type or ""
    if mime in ("", "application/octet-stream") and file.filename:
        # Certains clients générés envoient un type générique : on se fie alors à l'extension.
        mime = mimetypes.guess_type(file.filename)[0] or mime
    return await service.upload(account.id, mime, file.file)


@router.get(
    "/filters",
    operation_id="listFilters",
    summary="Le catalogue des filtres et de leurs réglages",
    responses=error_responses(401),
)
async def filters(_: CurrentAccount) -> list[FilterOut]:
    return MediaService.filters()


@uploads_router.post(
    "",
    status_code=status.HTTP_201_CREATED,
    operation_id="startUpload",
    summary="Déclarer un fichier à envoyer par morceaux",
    responses=error_responses(401, 413, 415),
)
async def start_upload(data: UploadIn, account: CurrentAccount, service: Service) -> UploadOut:
    return await service.start_upload(account.id, data)


@uploads_router.get(
    "/{upload_id}", operation_id="getUpload", summary="Où en est un envoi", responses=error_responses(401, 404)
)
async def get_upload(upload_id: uuid.UUID, account: CurrentAccount, service: Service) -> UploadOut:
    return await service.upload_status(account.id, upload_id)


@uploads_router.put(
    "/{upload_id}/chunk",
    operation_id="sendUploadChunk",
    summary="Envoyer un morceau, à partir de l'octet `offset`",
    responses=error_responses(401, 404, 409, 422),
    openapi_extra={
        "requestBody": {
            "required": True,
            "content": {"application/octet-stream": {"schema": {"type": "string", "format": "binary"}}},
        }
    },
)
async def send_chunk(
    upload_id: uuid.UUID,
    request: Request,
    account: CurrentAccount,
    service: Service,
    offset: Annotated[int, Query(ge=0)],
) -> UploadOut:
    chunk = bytearray()
    async for part in request.stream():
        chunk.extend(part)
        if len(chunk) > 2 * CHUNK_SIZE:
            raise MediaRuleError("Morceau trop gros : 8 Mo au maximum.")
    return await service.write_chunk(account.id, upload_id, offset, bytes(chunk))


@uploads_router.post(
    "/{upload_id}/complete",
    operation_id="completeUpload",
    summary="Terminer un envoi : vérifier l'empreinte et créer le média",
    responses=error_responses(401, 404, 415, 422),
)
async def complete_upload(upload_id: uuid.UUID, account: CurrentAccount, service: Service) -> UploadOut:
    return await service.finish_upload(account.id, upload_id)

import uuid
from typing import Annotated

from fastapi import APIRouter, Depends, UploadFile, status

from app.core.deps import SessionDep, SettingsDep
from app.core.errors import error_responses
from app.modules.identity.api import CurrentAccount
from app.modules.imports.schemas import ImportItemOut, ImportPublishIn, ImportPublishOut, ImportSummaryOut
from app.modules.imports.service import ImportService

router = APIRouter(prefix="/v1/me/imports/instagram", tags=["import"])


def _service(session: SessionDep, settings: SettingsDep) -> ImportService:
    return ImportService.for_session(session, settings)


Service = Annotated[ImportService, Depends(_service)]


@router.post(
    "",
    operation_id="importInstagramArchive",
    summary="Envoyer l'archive Instagram (.zip au format JSON) : ses publications rejoignent la liste d'import",
    responses=error_responses(401, 422),
)
async def import_archive(file: UploadFile, account: CurrentAccount, service: Service) -> ImportSummaryOut:
    return await service.import_instagram(account, file.file)


@router.get(
    "/items", operation_id="listImportItems", summary="Publications en attente d'import", responses=error_responses(401)
)
async def items(account: CurrentAccount, service: Service) -> list[ImportItemOut]:
    return await service.pending(account)


@router.post(
    "/publish",
    operation_id="publishImportItems",
    summary="Publier les publications choisies, chacune dans son salon",
    responses=error_responses(401, 403, 404),
)
async def publish(data: ImportPublishIn, account: CurrentAccount, service: Service) -> ImportPublishOut:
    return await service.publish(account, data)


@router.delete(
    "/items/{item_id}",
    operation_id="discardImportItem",
    summary="Écarter une publication de la liste d'import",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401, 404),
)
async def discard(item_id: uuid.UUID, account: CurrentAccount, service: Service) -> None:
    await service.discard(account, item_id)

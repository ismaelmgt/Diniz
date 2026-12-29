from typing import Annotated

from fastapi import APIRouter, Depends
from fastapi.responses import FileResponse
from starlette.background import BackgroundTask

from app.core.deps import SessionDep, SettingsDep
from app.core.errors import error_responses
from app.modules.account.schemas import DeletionIn, DeletionOut
from app.modules.account.service import AccountService
from app.modules.identity.api import CurrentAccount

router = APIRouter(prefix="/v1/me", tags=["compte"])


def _service(session: SessionDep, settings: SettingsDep) -> AccountService:
    return AccountService.for_session(session, settings)


Service = Annotated[AccountService, Depends(_service)]


@router.get(
    "/archive.zip",
    operation_id="downloadMyArchive",
    summary="Télécharger toutes mes données (œuvres d'origine, textes, auras)",
    responses={
        200: {"content": {"application/zip": {"schema": {"type": "string", "format": "binary"}}}},
        **error_responses(401),
    },
    response_class=FileResponse,
)
async def download_archive(account: CurrentAccount, service: Service) -> FileResponse:
    path = await service.archive(account)
    return FileResponse(
        path,
        media_type="application/zip",
        filename=f"diniz-{account.handle}.zip",
        background=BackgroundTask(path.unlink, missing_ok=True),
    )


@router.post(
    "/deletion",
    operation_id="requestAccountDeletion",
    summary="Supprimer mon compte (effacé dans 30 jours, sauf reconnexion)",
    responses=error_responses(401, 403),
)
async def request_deletion(data: DeletionIn, account: CurrentAccount, service: Service) -> DeletionOut:
    return await service.request_deletion(account, data)

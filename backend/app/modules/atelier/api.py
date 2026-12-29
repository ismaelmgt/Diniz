import uuid
from typing import Annotated

from fastapi import APIRouter, Depends, Path, Response, status

from app.core.deps import SessionDep, SettingsDep
from app.core.errors import error_responses
from app.modules.atelier.schemas import (
    AccordIn,
    AccordOut,
    CompareIn,
    CompareOut,
    NoteIn,
    NoteOut,
    PolicyIn,
    ProjectProtectionOut,
    ReadyWorksOut,
    SignIn,
    VerifyOut,
    VersionIn,
    VersionOut,
    VersionsOut,
)
from app.modules.atelier.service import AtelierService
from app.modules.identity.api import CurrentAccount

router = APIRouter(prefix="/v1/projects", tags=["atelier"])
# Ce qui ne vise pas un projet en particulier.
ready_router = APIRouter(prefix="/v1/atelier", tags=["atelier"])


def _service(session: SessionDep, settings: SettingsDep) -> AtelierService:
    return AtelierService.for_session(session, settings)


Service = Annotated[AtelierService, Depends(_service)]


@router.get(
    "/{project_id}/versions",
    operation_id="listProjectVersions",
    summary="Le fil des versions de l'atelier (équipe seulement)",
    responses=error_responses(401, 404),
)
async def versions(project_id: uuid.UUID, account: CurrentAccount, service: Service) -> VersionsOut:
    return await service.versions(account, project_id)


@router.post(
    "/{project_id}/versions",
    operation_id="depositProjectVersion",
    summary="Déposer une version (un envoi déjà fini)",
    status_code=status.HTTP_201_CREATED,
    responses=error_responses(401, 404, 409, 422),
)
async def deposit(project_id: uuid.UUID, data: VersionIn, account: CurrentAccount, service: Service) -> VersionOut:
    return await service.deposit(account, project_id, data)


@router.delete(
    "/{project_id}/versions/{version_id}",
    operation_id="withdrawProjectVersion",
    summary="Retirer une version du fil (elle reste inscrite au registre)",
    responses=error_responses(401, 403, 404),
)
async def withdraw_version(
    project_id: uuid.UUID, version_id: uuid.UUID, account: CurrentAccount, service: Service
) -> VersionsOut:
    return await service.withdraw_version(account, project_id, version_id)


@router.post(
    "/{project_id}/leave",
    operation_id="leaveProject",
    summary="Quitter l'équipe d'un projet",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401, 403, 404),
)
async def leave(project_id: uuid.UUID, account: CurrentAccount, service: Service) -> None:
    await service.leave(account, project_id)


@router.post(
    "/{project_id}/members/{handle}/remove",
    operation_id="removeProjectMember",
    summary="Retirer quelqu'un de l'équipe de mon projet",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401, 403, 404),
)
async def remove_member(project_id: uuid.UUID, handle: str, account: CurrentAccount, service: Service) -> None:
    await service.remove_member(account, project_id, handle)


@router.delete(
    "/{project_id}",
    operation_id="deleteProject",
    summary="Supprimer mon projet (sans version ni accord signé)",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401, 403, 404, 409),
)
async def delete_project(project_id: uuid.UUID, account: CurrentAccount, service: Service) -> None:
    await service.delete_project(account, project_id)


@router.post(
    "/{project_id}/versions/{version_id}/validate",
    operation_id="validateProjectVersion",
    summary="Valider la version qui sortira (porteur seulement)",
    responses=error_responses(401, 403, 404),
)
async def validate(
    project_id: uuid.UUID, version_id: uuid.UUID, account: CurrentAccount, service: Service
) -> VersionsOut:
    return await service.validate(account, project_id, version_id)


@router.get(
    "/{project_id}/versions/{version_id}/notes",
    operation_id="listVersionNotes",
    summary="Les notes d'une version, dans l'ordre du morceau",
    responses=error_responses(401, 404),
)
async def notes(
    project_id: uuid.UUID, version_id: uuid.UUID, account: CurrentAccount, service: Service
) -> list[NoteOut]:
    return await service.notes(account, project_id, version_id)


@router.post(
    "/{project_id}/versions/{version_id}/notes",
    operation_id="addVersionNote",
    summary="Laisser une note à un instant précis",
    status_code=status.HTTP_201_CREATED,
    responses=error_responses(401, 404, 409, 422),
)
async def add_note(
    project_id: uuid.UUID, version_id: uuid.UUID, data: NoteIn, account: CurrentAccount, service: Service
) -> NoteOut:
    return await service.add_note(account, project_id, version_id, data)


@router.delete(
    "/{project_id}/versions/{version_id}/notes/{note_id}",
    operation_id="deleteVersionNote",
    summary="Retirer une de mes notes",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401, 403, 404),
)
async def delete_note(
    project_id: uuid.UUID, version_id: uuid.UUID, note_id: uuid.UUID, account: CurrentAccount, service: Service
) -> None:
    await service.delete_note(account, project_id, version_id, note_id)


@router.get(
    "/{project_id}/accord",
    operation_id="getProjectAccord",
    summary="L'accord de répartition (équipe seulement)",
    responses=error_responses(401, 404),
)
async def accord(project_id: uuid.UUID, account: CurrentAccount, service: Service) -> AccordOut:
    return await service.accord(account, project_id)


@router.put(
    "/{project_id}/accord",
    operation_id="setProjectAccord",
    summary="Fixer les parts (porteur seulement) : une nouvelle révision, à signer à nouveau",
    responses=error_responses(401, 403, 404, 409, 422),
)
async def set_accord(project_id: uuid.UUID, data: AccordIn, account: CurrentAccount, service: Service) -> AccordOut:
    return await service.set_accord(account, project_id, data)


@router.post(
    "/{project_id}/accord/sign",
    operation_id="signProjectAccord",
    summary="Signer la révision lue de l'accord",
    responses=error_responses(401, 403, 404, 409, 422),
)
async def sign_accord(project_id: uuid.UUID, data: SignIn, account: CurrentAccount, service: Service) -> AccordOut:
    return await service.sign_accord(account, project_id, data)


@router.get(
    "/{project_id}/accord/sheet",
    operation_id="getProjectAccordSheet",
    summary="La feuille de répartition en PDF (pour la déclaration de l'œuvre)",
    response_class=Response,
    responses={
        200: {"content": {"application/pdf": {"schema": {"type": "string", "format": "binary"}}}},
        **error_responses(401, 404),
    },
)
async def accord_sheet(project_id: uuid.UUID, account: CurrentAccount, service: Service) -> Response:
    pdf, filename = await service.accord_sheet(account, project_id)
    return Response(
        content=pdf, media_type="application/pdf", headers={"Content-Disposition": f'attachment; filename="{filename}"'}
    )


@router.get(
    "/{project_id}/protection",
    operation_id="getProjectProtection",
    summary="Les dépôts au registre et la politique IA (équipe seulement)",
    responses=error_responses(401, 404),
)
async def protection(project_id: uuid.UUID, account: CurrentAccount, service: Service) -> ProjectProtectionOut:
    return await service.protection(account, project_id)


@router.put(
    "/{project_id}/protection/policy",
    operation_id="setProjectAIPolicy",
    summary="Fixer ce qui est permis aux IA (porteur seulement)",
    responses=error_responses(401, 403, 404, 422),
)
async def set_policy(
    project_id: uuid.UUID, data: PolicyIn, account: CurrentAccount, service: Service
) -> ProjectProtectionOut:
    return await service.set_policy(account, project_id, data)


@router.get(
    "/{project_id}/protection/verify/{sha256}",
    operation_id="verifyProjectFile",
    summary="Comparer un fichier au fil des versions et au registre, par son empreinte",
    responses=error_responses(401, 404, 422),
)
async def verify(
    project_id: uuid.UUID,
    account: CurrentAccount,
    service: Service,
    sha256: str = Path(min_length=64, max_length=64, pattern="^[0-9a-fA-F]{64}$"),
) -> VerifyOut:
    return await service.verify(account, project_id, sha256)


@router.post(
    "/{project_id}/protection/compare",
    operation_id="compareProjectFile",
    summary="Comparer un fichier suspect au fil des versions, par ce qu'on entend et ce qu'on voit (puis l'effacer)",
    responses=error_responses(401, 404, 409, 422),
)
async def compare(project_id: uuid.UUID, data: CompareIn, account: CurrentAccount, service: Service) -> CompareOut:
    return await service.compare(account, project_id, data)


@ready_router.get(
    "/ready",
    operation_id="listReadyProjectWorks",
    summary="Mes projets dont la version validée attend d'être publiée",
    responses=error_responses(401),
)
async def ready(account: CurrentAccount, service: Service) -> ReadyWorksOut:
    return await service.ready(account)

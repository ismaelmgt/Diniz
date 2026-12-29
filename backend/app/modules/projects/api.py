import uuid
from typing import Annotated

from fastapi import APIRouter, Depends, status

from app.core.deps import SessionDep, SettingsDep
from app.core.errors import error_responses
from app.modules.identity.api import PROJECT_PROPOSALS, CurrentAccount, per_account
from app.modules.projects.schemas import (
    AccessRequestOut,
    ApplicationOut,
    ApplyIn,
    InboxItemOut,
    InviteIn,
    MessageIn,
    MessageOut,
    ProjectEditIn,
    ProjectIn,
    ProjectOut,
    ProjectScope,
    ProProfileIn,
    ProProfileOut,
    ProStatusIn,
    RoleSuggestionOut,
    TalentOut,
)
from app.modules.projects.service import ProjectService

router = APIRouter(prefix="/v1/projects", tags=["projets"])
pro_router = APIRouter(prefix="/v1/pro", tags=["projets"])


def _service(session: SessionDep, settings: SettingsDep) -> ProjectService:
    return ProjectService.for_session(session, settings)


Service = Annotated[ProjectService, Depends(_service)]


@router.get("", operation_id="listProjects", summary="Projets ouverts, ou les miens", responses=error_responses(401))
async def list_projects(
    account: CurrentAccount, service: Service, scope: ProjectScope = ProjectScope.OPEN
) -> list[ProjectOut]:
    return await service.projects(account, scope)


@router.post(
    "",
    operation_id="createProject",
    summary="Lancer un projet",
    status_code=status.HTTP_201_CREATED,
    responses=error_responses(401, 403),
)
async def create_project(data: ProjectIn, account: CurrentAccount, service: Service) -> ProjectOut:
    return await service.create(account, data)


@router.get(
    "/inbox", operation_id="listProjectInbox", summary="Discussions de mes projets", responses=error_responses(401)
)
async def inbox(account: CurrentAccount, service: Service) -> list[InboxItemOut]:
    return await service.inbox(account)


@router.get(
    "/invitations", operation_id="listMyInvitations", summary="Invitations reçues", responses=error_responses(401)
)
async def invitations(account: CurrentAccount, service: Service) -> list[ApplicationOut]:
    return await service.invitations(account)


@router.get(
    "/{project_id}", operation_id="getProject", summary="Un projet et ses rôles", responses=error_responses(401, 404)
)
async def get_project(project_id: uuid.UUID, account: CurrentAccount, service: Service) -> ProjectOut:
    return await service.get(account, project_id)


@router.put(
    "/{project_id}",
    operation_id="editProject",
    summary="Corriger mon projet (texte, lieu, dates)",
    responses=error_responses(401, 403, 404),
)
async def edit_project(
    project_id: uuid.UUID, data: ProjectEditIn, account: CurrentAccount, service: Service
) -> ProjectOut:
    return await service.edit(account, project_id, data)


@router.post(
    "/{project_id}/reopen",
    operation_id="reopenProject",
    summary="Rouvrir mon projet fermé",
    responses=error_responses(401, 404),
)
async def reopen_project(project_id: uuid.UUID, account: CurrentAccount, service: Service) -> ProjectOut:
    return await service.reopen(account, project_id)


@router.post(
    "/{project_id}/close", operation_id="closeProject", summary="Fermer mon projet", responses=error_responses(401, 404)
)
async def close_project(project_id: uuid.UUID, account: CurrentAccount, service: Service) -> ProjectOut:
    return await service.close(account, project_id)


@router.post(
    "/{project_id}/roles/{role_id}/apply",
    operation_id="applyToRole",
    summary="« Je prends » : proposer ma candidature pour un rôle",
    responses=error_responses(401, 403, 404, 409, 429),
    dependencies=[per_account("project", PROJECT_PROPOSALS)],
)
async def apply(
    project_id: uuid.UUID, role_id: uuid.UUID, data: ApplyIn, account: CurrentAccount, service: Service
) -> ProjectOut:
    return await service.apply(account, project_id, role_id, data)


@router.post(
    "/{project_id}/roles/{role_id}/invite",
    operation_id="inviteToRole",
    summary="Inviter quelqu'un sur un rôle libre de mon projet",
    responses=error_responses(401, 403, 404, 409, 429),
    dependencies=[per_account("project", PROJECT_PROPOSALS)],
)
async def invite(
    project_id: uuid.UUID, role_id: uuid.UUID, data: InviteIn, account: CurrentAccount, service: Service
) -> ProjectOut:
    return await service.invite(account, project_id, role_id, data)


@router.get(
    "/{project_id}/applications",
    operation_id="listProjectApplications",
    summary="Candidatures en attente (porteur du projet)",
    responses=error_responses(401, 404),
)
async def applications(project_id: uuid.UUID, account: CurrentAccount, service: Service) -> list[ApplicationOut]:
    return await service.applications(account, project_id)


@router.post(
    "/applications/{application_id}/accept",
    operation_id="acceptApplication",
    summary="Accepter une candidature ou une invitation",
    responses=error_responses(401, 404, 409),
)
async def accept(application_id: uuid.UUID, account: CurrentAccount, service: Service) -> ApplicationOut:
    return await service.answer(account, application_id, accept=True)


@router.post(
    "/applications/{application_id}/decline",
    operation_id="declineApplication",
    summary="Décliner une candidature ou une invitation",
    responses=error_responses(401, 404, 409),
)
async def decline(application_id: uuid.UUID, account: CurrentAccount, service: Service) -> ApplicationOut:
    return await service.answer(account, application_id, accept=False)


@router.post(
    "/applications/{application_id}/withdraw",
    operation_id="withdrawApplication",
    summary="Retirer une invitation envoyée, ou sa propre candidature",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401, 404),
)
async def withdraw(application_id: uuid.UUID, account: CurrentAccount, service: Service) -> None:
    await service.withdraw(account, application_id)


@router.get(
    "/{project_id}/messages",
    operation_id="listProjectMessages",
    summary="Conversation de l'équipe",
    responses=error_responses(401, 404),
)
async def messages(project_id: uuid.UUID, account: CurrentAccount, service: Service) -> list[MessageOut]:
    return await service.messages(account, project_id)


@router.post(
    "/{project_id}/messages",
    operation_id="postProjectMessage",
    summary="Écrire à l'équipe",
    status_code=status.HTTP_201_CREATED,
    responses=error_responses(401, 404),
)
async def post_message(project_id: uuid.UUID, data: MessageIn, account: CurrentAccount, service: Service) -> MessageOut:
    return await service.post(account, project_id, data)


@pro_router.get(
    "/suggestions",
    operation_id="listTalentSuggestions",
    summary="Talents pour les rôles libres de mes projets",
    responses=error_responses(401),
)
async def talent_suggestions(account: CurrentAccount, service: Service) -> list[RoleSuggestionOut]:
    return await service.suggestions(account)


@pro_router.get(
    "/search", operation_id="searchTalents", summary="Talents : profils pro visibles", responses=error_responses(401)
)
async def search_talents(
    account: CurrentAccount,
    service: Service,
    q: str = "",
    city: str = "",
    available: bool = False,
    common: bool = False,
) -> list[TalentOut]:
    return await service.talents(account, q, city, available, common)


@pro_router.get(
    "/access/requests",
    operation_id="listProAccessRequests",
    summary="Demandes d'accès à ma face Pro",
    responses=error_responses(401),
)
async def access_requests(account: CurrentAccount, service: Service) -> list[AccessRequestOut]:
    return await service.access_requests(account)


@pro_router.post(
    "/access/{access_id}/accept",
    operation_id="acceptProAccess",
    status_code=status.HTTP_204_NO_CONTENT,
    summary="Accepter une demande d'accès",
    responses=error_responses(401, 404),
)
async def accept_access(access_id: uuid.UUID, account: CurrentAccount, service: Service) -> None:
    await service.answer_access(account, access_id, accept=True)


@pro_router.post(
    "/access/{access_id}/decline",
    operation_id="declineProAccess",
    status_code=status.HTTP_204_NO_CONTENT,
    summary="Refuser une demande d'accès",
    responses=error_responses(401, 404),
)
async def decline_access(access_id: uuid.UUID, account: CurrentAccount, service: Service) -> None:
    await service.answer_access(account, access_id, accept=False)


@pro_router.post(
    "/{handle}/access",
    operation_id="requestProAccess",
    summary="Demander à voir une face Pro",
    responses=error_responses(401, 404),
)
async def request_access(handle: str, account: CurrentAccount, service: Service) -> ProProfileOut:
    return await service.request_access(account, handle)


@pro_router.get(
    "/{handle}",
    operation_id="getProProfile",
    summary="Profil pro et collaborations vérifiées",
    responses=error_responses(401, 404),
)
async def pro_profile(handle: str, account: CurrentAccount, service: Service) -> ProProfileOut:
    return await service.profile(account, handle)


@pro_router.get(
    "", operation_id="getMyProProfile", summary="Mon profil pro (activé ou non)", responses=error_responses(401)
)
async def my_pro_profile(account: CurrentAccount, service: Service) -> ProProfileOut:
    return await service.profile(account, account.handle)


@pro_router.put(
    "/status",
    operation_id="setProStatus",
    summary="Activer ou désactiver mon profil pro",
    responses=error_responses(401),
)
async def set_pro_status(data: ProStatusIn, account: CurrentAccount, service: Service) -> ProProfileOut:
    return await service.set_enabled(account, data.enabled)


@pro_router.put("", operation_id="updateMyProProfile", summary="Mon profil pro", responses=error_responses(401, 403))
async def update_pro_profile(data: ProProfileIn, account: CurrentAccount, service: Service) -> ProProfileOut:
    return await service.update_profile(account, data)

import uuid
from datetime import UTC, datetime
from typing import Annotated

from fastapi import APIRouter, BackgroundTasks, Depends, Request, status

from app.core.deps import SessionDep, SettingsDep
from app.core.errors import error_responses
from app.modules.drafts.schemas import DraftIn, DraftOut, PublishIn, RemixIn, ScheduleIn
from app.modules.drafts.service import DraftService
from app.modules.drafts.worker import process_soon
from app.modules.identity.api import PUBLICATIONS, CurrentAccount, per_account

router = APIRouter(prefix="/v1/drafts", tags=["brouillons"])
me_router = APIRouter(prefix="/v1/me", tags=["brouillons"])


def _service(session: SessionDep, settings: SettingsDep) -> DraftService:
    return DraftService.for_session(session, settings)


Service = Annotated[DraftService, Depends(_service)]


@me_router.get(
    "/drafts",
    operation_id="listMyDrafts",
    summary="Mes brouillons, programmées, publications en cours ou en échec",
    responses=error_responses(401),
)
async def mine(account: CurrentAccount, service: Service) -> list[DraftOut]:
    return await service.mine(account.id)


@me_router.post(
    "/remixes",
    status_code=status.HTTP_201_CREATED,
    operation_id="startRemix",
    summary="Remixer l'œuvre d'un autre : un brouillon à moi, garni de ses médias, qui portera son crédit",
    dependencies=[per_account("publication", PUBLICATIONS)],
    responses=error_responses(401, 403, 404, 413, 429),
)
async def start_remix(data: RemixIn, account: CurrentAccount, service: Service) -> DraftOut:
    return await service.start_remix(account, data.content_id)


@router.get("/{draft_id}", operation_id="getDraft", summary="Un brouillon", responses=error_responses(401, 404))
async def get_draft(draft_id: uuid.UUID, account: CurrentAccount, service: Service) -> DraftOut:
    return await service.get(account.id, draft_id)


@router.put(
    "/{draft_id}",
    operation_id="saveDraft",
    summary="Créer (version 0) ou enregistrer un brouillon ; refusé si un autre appareil l'a modifié",
    responses=error_responses(401, 404, 409),
)
async def save_draft(draft_id: uuid.UUID, data: DraftIn, account: CurrentAccount, service: Service) -> DraftOut:
    return await service.save(account.id, draft_id, data)


@router.delete(
    "/{draft_id}",
    status_code=status.HTTP_204_NO_CONTENT,
    operation_id="deleteDraft",
    summary="Supprimer un brouillon et ses médias jamais publiés",
    responses=error_responses(401, 404, 409),
)
async def delete_draft(draft_id: uuid.UUID, account: CurrentAccount, service: Service) -> None:
    await service.delete(account.id, draft_id)


@router.post(
    "/{draft_id}/publish",
    operation_id="publishDraft",
    summary="Publier : la même clé ne publie jamais deux fois",
    responses=error_responses(401, 404, 422, 429),
    dependencies=[per_account("publication", PUBLICATIONS)],
)
async def publish_draft(
    draft_id: uuid.UUID,
    data: PublishIn,
    account: CurrentAccount,
    service: Service,
    request: Request,
    background: BackgroundTasks,
) -> DraftOut:
    draft = await service.publish(account.id, draft_id, data.key)
    if draft.state == "en_publication":
        background.add_task(process_soon, request.app, draft_id)
    return draft


@router.post(
    "/{draft_id}/schedule",
    operation_id="scheduleDraft",
    summary="Programmer la publication (entre 5 minutes et 30 jours)",
    responses=error_responses(401, 404, 409, 422),
)
async def schedule_draft(draft_id: uuid.UUID, data: ScheduleIn, account: CurrentAccount, service: Service) -> DraftOut:
    return await service.schedule(account.id, draft_id, data.at, datetime.now(UTC))


@router.delete(
    "/{draft_id}/schedule",
    operation_id="unscheduleDraft",
    summary="Annuler la programmation : le brouillon revient",
    responses=error_responses(401, 404),
)
async def unschedule_draft(draft_id: uuid.UUID, account: CurrentAccount, service: Service) -> DraftOut:
    return await service.unschedule(account.id, draft_id)


@router.post(
    "/{draft_id}/retry",
    operation_id="retryDraft",
    summary="Réessayer une publication en échec",
    responses=error_responses(401, 404, 422),
)
async def retry_draft(
    draft_id: uuid.UUID, account: CurrentAccount, service: Service, request: Request, background: BackgroundTasks
) -> DraftOut:
    draft = await service.retry(account.id, draft_id)
    if draft.state == "en_publication":
        background.add_task(process_soon, request.app, draft_id)
    return draft

import uuid
from typing import Annotated

from fastapi import APIRouter, Depends, Query, status

from app.core.deps import SessionDep, SettingsDep
from app.core.errors import error_responses
from app.modules.content.schemas import ReplyCreate
from app.modules.echo.schemas import EchoCardOut, EchoGalleryItemOut, EchoTreeOut, EchoWorkOut
from app.modules.echo.service import EchoService
from app.modules.identity.api import CurrentAccount, OptionalAccount

router = APIRouter(prefix="/v1/echo", tags=["echo"])
me_router = APIRouter(prefix="/v1/me", tags=["echo"])
creators_router = APIRouter(prefix="/v1/creators", tags=["echo"])


def _service(session: SessionDep, settings: SettingsDep) -> EchoService:
    return EchoService.for_session(session, settings)


Service = Annotated[EchoService, Depends(_service)]


@router.get("", operation_id="listEchoMothers", summary="L'infini : les œuvres de départ des fils")
async def mothers(
    service: Service, viewer: OptionalAccount, limit: Annotated[int, Query(ge=1, le=50)] = 20
) -> list[EchoWorkOut]:
    return await service.mothers(viewer, limit)


@router.get(
    "/gallery",
    operation_id="listEchoGallery",
    summary="La galerie de l'infini : une pile par fil, ses suites derrière",
)
async def gallery(
    service: Service, viewer: OptionalAccount, limit: Annotated[int, Query(ge=1, le=50)] = 50
) -> list[EchoGalleryItemOut]:
    return await service.gallery(viewer, limit)


@router.get(
    "/{content_id}/tree",
    operation_id="getEchoTree",
    summary="Le plan du fil : toutes les suites et leurs variantes, du départ à chaque bout",
    responses=error_responses(404),
)
async def tree(content_id: uuid.UUID, service: Service, viewer: OptionalAccount) -> EchoTreeOut:
    return await service.tree(content_id, viewer)


@router.get(
    "/{content_id}",
    operation_id="getEchoWork",
    summary="Une œuvre dans l'infini, avec celle qu'elle continue et ses suites",
    responses=error_responses(404),
)
async def work(content_id: uuid.UUID, service: Service, viewer: OptionalAccount) -> EchoWorkOut:
    return await service.work(content_id, viewer)


@router.post(
    "/{content_id}/replies",
    status_code=status.HTTP_201_CREATED,
    operation_id="replyInEcho",
    summary="Continuer une de mes œuvres : une suite sans texte (seul l'auteur continue)",
    responses=error_responses(401, 403, 404),
)
async def reply(content_id: uuid.UUID, data: ReplyCreate, account: CurrentAccount, service: Service) -> EchoWorkOut:
    return await service.reply(account, content_id, data)


@router.put(
    "/{content_id}/save",
    status_code=status.HTTP_204_NO_CONTENT,
    operation_id="saveEcho",
    summary="Enregistrer un écho (catégorie Échos de mes enregistrements)",
    responses=error_responses(401, 404),
)
async def save(content_id: uuid.UUID, account: CurrentAccount, service: Service) -> None:
    await service.save(account, content_id)


@router.delete(
    "/{content_id}/save",
    status_code=status.HTTP_204_NO_CONTENT,
    operation_id="unsaveEcho",
    summary="Retirer un écho de mes enregistrements",
    responses=error_responses(401),
)
async def unsave(content_id: uuid.UUID, account: CurrentAccount, service: Service) -> None:
    await service.unsave(account, content_id)


@me_router.get(
    "/echo-saves",
    operation_id="listMyEchoSaves",
    summary="Mes échos enregistrés (privés)",
    responses=error_responses(401),
)
async def my_saves(account: CurrentAccount, service: Service) -> list[EchoCardOut]:
    return await service.saved(account)


@creators_router.get(
    "/{handle}/echoes",
    operation_id="listCreatorEchoes",
    summary="La section Échos d'un profil : ses fils, une pile par œuvre de départ",
    responses=error_responses(404),
)
async def creator_echoes(handle: str, service: Service, viewer: OptionalAccount) -> list[EchoGalleryItemOut]:
    return await service.of_creator(handle, viewer)

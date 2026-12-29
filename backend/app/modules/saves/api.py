import uuid
from typing import Annotated

from fastapi import APIRouter, Depends, status

from app.core.deps import SessionDep, SettingsDep
from app.core.errors import error_responses
from app.modules.feed.schemas import FeedItem
from app.modules.identity.api import CurrentAccount
from app.modules.saves.schemas import CollectionIn, CollectionOut, SavedOverviewOut, SaveStateOut
from app.modules.saves.service import SaveService

router = APIRouter(prefix="/v1/me", tags=["enregistrements"])


def _service(session: SessionDep, settings: SettingsDep) -> SaveService:
    return SaveService.for_session(session, settings)


Service = Annotated[SaveService, Depends(_service)]


@router.get(
    "/saves/ids",
    operation_id="listSavedIds",
    summary="Œuvres enregistrées (identifiants)",
    responses=error_responses(401),
)
async def saved_ids(account: CurrentAccount, service: Service) -> list[uuid.UUID]:
    return await service.saved_ids(account)


@router.get("/saves", operation_id="listSavedWorks", summary="Tous mes enregistrements", responses=error_responses(401))
async def saved_works(account: CurrentAccount, service: Service) -> list[FeedItem]:
    return await service.saved_works(account)


@router.get(
    "/saves/overview", operation_id="getSavedOverview", summary="Onglet Enregistrés", responses=error_responses(401)
)
async def overview(account: CurrentAccount, service: Service) -> SavedOverviewOut:
    return await service.overview(account)


@router.get(
    "/saves/{content_id}",
    operation_id="getSaveState",
    summary="Où est cette œuvre dans mes enregistrements",
    responses=error_responses(401),
)
async def state(content_id: uuid.UUID, account: CurrentAccount, service: Service) -> SaveStateOut:
    return await service.state(account, content_id)


@router.put(
    "/saves/{content_id}",
    operation_id="saveWork",
    summary="Enregistrer une œuvre",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401, 404),
)
async def save(content_id: uuid.UUID, account: CurrentAccount, service: Service) -> None:
    await service.save(account, content_id)


@router.delete(
    "/saves/{content_id}",
    operation_id="unsaveWork",
    summary="Retirer une œuvre de mes enregistrements",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401),
)
async def unsave(content_id: uuid.UUID, account: CurrentAccount, service: Service) -> None:
    await service.unsave(account, content_id)


@router.post(
    "/collections",
    operation_id="createCollection",
    summary="Nouvelle collection",
    status_code=status.HTTP_201_CREATED,
    responses=error_responses(401, 403),
)
async def create(data: CollectionIn, account: CurrentAccount, service: Service) -> CollectionOut:
    return await service.create(account, data)


@router.patch(
    "/collections/{collection_id}",
    operation_id="renameCollection",
    summary="Renommer une collection",
    responses=error_responses(401, 404),
)
async def rename(
    collection_id: uuid.UUID, data: CollectionIn, account: CurrentAccount, service: Service
) -> CollectionOut:
    return await service.rename(account, collection_id, data)


@router.delete(
    "/collections/{collection_id}",
    operation_id="deleteCollection",
    summary="Supprimer une collection",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401, 404),
)
async def delete(collection_id: uuid.UUID, account: CurrentAccount, service: Service) -> None:
    await service.delete(account, collection_id)


@router.get(
    "/collections/{collection_id}/works",
    operation_id="listCollectionWorks",
    summary="Œuvres d'une collection",
    responses=error_responses(401, 404),
)
async def works(collection_id: uuid.UUID, account: CurrentAccount, service: Service) -> list[FeedItem]:
    return await service.collection_works(account, collection_id)


@router.put(
    "/collections/{collection_id}/works/{content_id}",
    operation_id="addToCollection",
    summary="Ranger une œuvre dans une collection",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401, 404),
)
async def add(collection_id: uuid.UUID, content_id: uuid.UUID, account: CurrentAccount, service: Service) -> None:
    await service.add(account, collection_id, content_id)


@router.delete(
    "/collections/{collection_id}/works/{content_id}",
    operation_id="removeFromCollection",
    summary="Retirer une œuvre d'une collection",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401, 404),
)
async def remove(collection_id: uuid.UUID, content_id: uuid.UUID, account: CurrentAccount, service: Service) -> None:
    await service.remove(account, collection_id, content_id)

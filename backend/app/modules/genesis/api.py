import uuid
from typing import Annotated

from fastapi import APIRouter, Depends, status

from app.core.deps import SessionDep, SettingsDep
from app.core.errors import error_responses
from app.modules.genesis.schemas import (
    AttachIn,
    FragmentIn,
    FragmentOut,
    GenesisIn,
    GenesisOut,
    RailEntryOut,
    WorkGenesisOut,
)
from app.modules.genesis.service import GenesisService
from app.modules.identity.api import FRAGMENTS, CurrentAccount, OptionalAccount, per_account

router = APIRouter(prefix="/v1", tags=["genèse"])


def _service(session: SessionDep, settings: SettingsDep) -> GenesisService:
    return GenesisService.for_session(session, settings)


Service = Annotated[GenesisService, Depends(_service)]


# ─── Mes Genèses ───


@router.get(
    "/me/geneses",
    operation_id="listMyGeneses",
    summary="Mes Genèses, en cours et publiées",
    responses=error_responses(401),
)
async def mine(account: CurrentAccount, service: Service) -> list[GenesisOut]:
    return await service.mine(account)


@router.post(
    "/me/geneses",
    operation_id="createGenesis",
    summary="Commencer une Genèse (une œuvre en train de naître)",
    status_code=status.HTTP_201_CREATED,
    responses=error_responses(401, 403, 422),
)
async def create(data: GenesisIn, account: CurrentAccount, service: Service) -> GenesisOut:
    return await service.create(account, data)


@router.delete(
    "/me/geneses/{genesis_id}",
    operation_id="deleteGenesis",
    summary="Retirer une Genèse en cours et ses fragments",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401, 404, 409),
)
async def delete(genesis_id: uuid.UUID, account: CurrentAccount, service: Service) -> None:
    await service.delete(account, genesis_id)


@router.post(
    "/me/geneses/{genesis_id}/fragments",
    operation_id="addGenesisFragment",
    summary="Publier une story : visible 24 h par ceux qui me suivent, puis gardée avec l'œuvre",
    status_code=status.HTTP_201_CREATED,
    dependencies=[per_account("fragment", FRAGMENTS)],
    responses=error_responses(401, 403, 404, 409, 422, 429),
)
async def add_fragment(
    genesis_id: uuid.UUID, data: FragmentIn, account: CurrentAccount, service: Service
) -> FragmentOut:
    return await service.add_fragment(account, genesis_id, data)


@router.post(
    "/me/stories",
    operation_id="addSimpleStory",
    summary="Publier une story simple (sans œuvre) : visible 24 h par ceux qui me suivent, puis effacée",
    status_code=status.HTTP_201_CREATED,
    dependencies=[per_account("fragment", FRAGMENTS)],
    responses=error_responses(401, 403, 404, 422, 429),
)
async def add_simple(data: FragmentIn, account: CurrentAccount, service: Service) -> FragmentOut:
    return await service.add_simple(account, data)


@router.delete(
    "/me/geneses/fragments/{fragment_id}",
    operation_id="deleteGenesisFragment",
    summary="Retirer un de mes fragments (tant que l'œuvre n'est pas publiée)",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401, 404, 409),
)
async def delete_fragment(fragment_id: uuid.UUID, account: CurrentAccount, service: Service) -> None:
    await service.delete_fragment(account, fragment_id)


@router.put(
    "/me/geneses/{genesis_id}/work",
    operation_id="attachGenesis",
    summary="Attacher la Genèse à l'œuvre publiée qui en est née",
    responses=error_responses(401, 403, 404, 409, 422),
)
async def attach(genesis_id: uuid.UUID, data: AttachIn, account: CurrentAccount, service: Service) -> GenesisOut:
    return await service.attach(account, genesis_id, data.content_id)


# ─── La rangée de Messages et le lecteur ───


@router.get(
    "/geneses/rail",
    operation_id="genesisRail",
    summary="La rangée en haut de Messages : qui a posé des fragments ces dernières 24 h",
    responses=error_responses(401),
)
async def rail(account: CurrentAccount, service: Service) -> list[RailEntryOut]:
    return await service.rail(account)


@router.get(
    "/geneses/creators/{handle}",
    operation_id="creatorGenesisFragments",
    summary="Les fragments d'un artiste des dernières 24 h, dans l'ordre",
    responses=error_responses(401, 404),
)
async def recent_of(handle: str, account: CurrentAccount, service: Service) -> list[FragmentOut]:
    return await service.recent_of(account, handle)


@router.post(
    "/geneses/fragments/{fragment_id}/seen",
    operation_id="markGenesisFragmentSeen",
    summary="Fragment vu",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401, 404),
)
async def seen(fragment_id: uuid.UUID, account: CurrentAccount, service: Service) -> None:
    await service.seen(account, fragment_id)


# ─── Sous l'œuvre publiée ───


@router.get(
    "/contents/{content_id}/genesis",
    operation_id="workGenesis",
    summary="La naissance d'une œuvre publiée : ses stories datées et son antériorité",
    responses=error_responses(404),
)
async def of_work(content_id: uuid.UUID, account: OptionalAccount, service: Service) -> WorkGenesisOut:
    return await service.of_work(account, content_id)

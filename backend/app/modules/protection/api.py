import uuid
from typing import Annotated

from fastapi import APIRouter, Depends, Path

from app.core.deps import SessionDep, SettingsDep
from app.core.errors import error_responses
from app.modules.identity.api import CurrentAccount
from app.modules.protection.schemas import (
    FileCheckOut,
    ProtectedWorkOut,
    ProtectedWorksOut,
    ProtectionOut,
    ProtectionSettingIn,
)
from app.modules.protection.service import ProtectionService

router = APIRouter(prefix="/v1/protection", tags=["protection"])


def _service(session: SessionDep, settings: SettingsDep) -> ProtectionService:
    return ProtectionService.for_session(session, settings)


Service = Annotated[ProtectionService, Depends(_service)]
Digest = Annotated[str, Path(pattern="^[0-9a-fA-F]{64}$", description="Empreinte SHA-256 du fichier")]


@router.get(
    "",
    operation_id="getWorkProtection",
    summary="Protection des œuvres : le réglage et où en sont mes œuvres",
    responses=error_responses(401),
)
async def overview(account: CurrentAccount, service: Service) -> ProtectionOut:
    return await service.overview(account)


@router.put(
    "",
    operation_id="setWorkProtection",
    summary="Activer ou désactiver la protection de chaque publication",
    responses=error_responses(401, 422),
)
async def set_enabled(data: ProtectionSettingIn, account: CurrentAccount, service: Service) -> ProtectionOut:
    return await service.set_enabled(account, data.enabled)


@router.post(
    "/backfill",
    operation_id="protectPublishedWorks",
    summary="Protéger aussi mes œuvres déjà en ligne",
    responses=error_responses(401),
)
async def backfill(account: CurrentAccount, service: Service) -> ProtectionOut:
    return await service.backfill(account)


@router.get(
    "/works",
    operation_id="listProtectedWorks",
    summary="Mes œuvres protégées",
    responses=error_responses(401),
)
async def works(account: CurrentAccount, service: Service) -> ProtectedWorksOut:
    return await service.works(account)


@router.get(
    "/works/{content_id}",
    operation_id="getWorkProtectionState",
    summary="La protection d'une de mes œuvres",
    responses=error_responses(401, 404),
)
async def work(content_id: uuid.UUID, account: CurrentAccount, service: Service) -> ProtectedWorkOut:
    return await service.work(account, content_id)


@router.get(
    "/check/{sha256}",
    operation_id="checkProtectedFile",
    summary="Vérifier un fichier : à qui il appartient (son empreinte, calculée sur l'appareil)",
    responses=error_responses(401, 422),
)
async def check(sha256: Digest, account: CurrentAccount, service: Service) -> FileCheckOut:
    return await service.check(account, sha256)

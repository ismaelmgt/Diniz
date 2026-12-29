from typing import Annotated

from fastapi import APIRouter, Depends, Request, status

from app.core.deps import SessionDep, SettingsDep
from app.core.errors import error_responses
from app.modules.identity.api import CurrentAccount, CurrentToken
from app.modules.voice.schemas import (
    BadgeOut,
    DeviceIn,
    IceOut,
    VoiceAcceptIn,
    VoiceCallIn,
    VoiceCallOut,
    VoiceSignalIn,
)
from app.modules.voice.service import VoiceService

router = APIRouter(prefix="/v1/voice", tags=["appels"])
devices_router = APIRouter(prefix="/v1/me/devices", tags=["appels"])
badge_router = APIRouter(prefix="/v1/me", tags=["notifications"])


def _service(session: SessionDep, settings: SettingsDep, request: Request) -> VoiceService:
    return VoiceService.for_session(session, settings, request.app.state.live, request.app.state.push)


Service = Annotated[VoiceService, Depends(_service)]


# Appareils


@devices_router.put(
    "",
    operation_id="registerDevice",
    summary="Donner le jeton push de ce téléphone (alertes, ou VoIP pour les appels) ; il part à la déconnexion",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401),
)
async def register_device(data: DeviceIn, account: CurrentAccount, token: CurrentToken, service: Service) -> None:
    await service.register_device(account, token, data)


@devices_router.delete(
    "/{token}",
    operation_id="removeDevice",
    summary="Retirer le jeton push de ce téléphone",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401),
)
async def remove_device(token: str, account: CurrentAccount, service: Service) -> None:
    await service.remove_device(account, token)


@badge_router.get(
    "/badge",
    operation_id="getBadge",
    summary="La pastille de l'icône : ce qui reste à lire (activité et conversations)",
    responses=error_responses(401),
)
async def badge(account: CurrentAccount, service: Service) -> BadgeOut:
    return await service.badge(account)


# Appels


@router.get(
    "/ice",
    operation_id="voiceIceServers",
    summary="Les serveurs ICE (relais TURN de Diniz), avec des identifiants valables une heure",
    responses=error_responses(401),
)
async def ice(account: CurrentAccount, service: Service) -> IceOut:
    return service.ice(account)


@router.post(
    "/calls",
    operation_id="startVoiceCall",
    summary="Appeler quelqu'un : l'appel sonne chez lui (ou `busy` s'il est déjà en appel)",
    responses=error_responses(401, 403, 404),
)
async def start(data: VoiceCallIn, account: CurrentAccount, service: Service) -> VoiceCallOut:
    return await service.start(account, data)


@router.get(
    "/calls/{call_id}",
    operation_id="getVoiceCall",
    summary="L'état d'un appel, pour reprendre après une coupure",
    responses=error_responses(401, 404),
)
async def get(call_id: str, account: CurrentAccount, service: Service) -> VoiceCallOut:
    return await service.get(account, call_id)


@router.post(
    "/calls/{call_id}/accept",
    operation_id="acceptVoiceCall",
    summary="Répondre (la personne appelée, pendant que l'appel sonne)",
    responses=error_responses(401, 403, 404, 409),
)
async def accept(call_id: str, data: VoiceAcceptIn, account: CurrentAccount, service: Service) -> VoiceCallOut:
    return await service.accept(account, call_id, data)


@router.post(
    "/calls/{call_id}/decline",
    operation_id="declineVoiceCall",
    summary="Refuser l'appel (la personne appelée)",
    responses=error_responses(401, 403, 404, 409),
)
async def decline(call_id: str, account: CurrentAccount, service: Service) -> VoiceCallOut:
    return await service.decline(account, call_id)


@router.post(
    "/calls/{call_id}/end",
    operation_id="endVoiceCall",
    summary="Raccrocher : avant la réponse, l'appelant annule ; après, l'appel est fini",
    responses=error_responses(401, 404),
)
async def end(call_id: str, account: CurrentAccount, service: Service) -> VoiceCallOut:
    return await service.end(account, call_id)


@router.post(
    "/calls/{call_id}/signal",
    operation_id="signalVoiceCall",
    summary="Relayer à l'autre partie un message chiffré (offre, réponse, candidat ICE), 16 Ko au plus",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401, 404, 409),
)
async def signal(call_id: str, data: VoiceSignalIn, account: CurrentAccount, service: Service) -> None:
    await service.signal(account, call_id, data.payload)

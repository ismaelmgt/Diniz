from typing import Annotated

from fastapi import APIRouter, Depends, Request, status

from app.core.deps import SessionDep
from app.core.errors import error_responses
from app.modules.identity.api import CurrentAccount
from app.modules.notifications.schemas import NotificationOut, NotificationSettingsIO, NotificationStatusOut
from app.modules.notifications.service import NotificationService

router = APIRouter(prefix="/v1/me", tags=["notifications"])


def _service(session: SessionDep) -> NotificationService:
    return NotificationService.for_session(session)


Service = Annotated[NotificationService, Depends(_service)]


def _version(request: Request) -> int:
    """Ce que l'app sait lire de l'activité (en-tête `X-Diniz-Activity`, voir `SINCE`) ; sans lui : 1."""
    try:
        return max(1, int(request.headers.get("x-diniz-activity", "1")))
    except ValueError:
        return 1


Version = Annotated[int, Depends(_version)]


@router.get("/notifications", operation_id="listNotifications", summary="Mon activité", responses=error_responses(401))
async def activity(account: CurrentAccount, service: Service, version: Version) -> list[NotificationOut]:
    return await service.activity(account, version)


@router.get(
    "/notifications/status",
    operation_id="getNotificationStatus",
    summary="Y a-t-il du nouveau ? (un point sur la cloche)",
    responses=error_responses(401),
)
async def unread(account: CurrentAccount, service: Service, version: Version) -> NotificationStatusOut:
    return await service.status(account, version)


@router.post(
    "/notifications/read",
    operation_id="markNotificationsRead",
    summary="Marquer mon activité comme lue",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401),
)
async def mark_read(account: CurrentAccount, service: Service) -> None:
    await service.mark_read(account)


@router.delete(
    "/notifications/{notification_id}",
    operation_id="removeNotification",
    summary="Effacer une ligne de mon activité ; déjà partie, rien ne se passe",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401),
)
async def remove(notification_id: str, account: CurrentAccount, service: Service) -> None:
    await service.remove(account, notification_id)


@router.get(
    "/notification-settings",
    operation_id="getNotificationSettings",
    summary="Types de notifications activés",
    responses=error_responses(401),
)
async def settings(account: CurrentAccount, service: Service) -> NotificationSettingsIO:
    return await service.settings(account)


@router.put(
    "/notification-settings",
    operation_id="updateNotificationSettings",
    summary="Choisir les types de notifications",
    responses=error_responses(401),
)
async def update_settings(
    data: NotificationSettingsIO, account: CurrentAccount, service: Service
) -> NotificationSettingsIO:
    return await service.update_settings(account, data)

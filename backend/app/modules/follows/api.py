from typing import Annotated

from fastapi import APIRouter, Depends, Request, status

from app.core.deps import SessionDep, SettingsDep
from app.core.errors import error_responses
from app.modules.follows.schemas import (
    BlockedOut,
    FollowerOut,
    FollowingOut,
    FollowOut,
    FollowRequestOut,
    MutedOut,
    PrivacyIn,
)
from app.modules.follows.service import FollowService
from app.modules.identity.api import FOLLOWS, CurrentAccount, per_account
from app.modules.messages.service import MessageService

router = APIRouter(prefix="/v1/creators", tags=["abonnements"])
me_router = APIRouter(prefix="/v1/me", tags=["abonnements"])


def _service(session: SessionDep) -> FollowService:
    return FollowService.for_session(session)


Service = Annotated[FollowService, Depends(_service)]


def _messages(session: SessionDep, settings: SettingsDep, request: Request) -> MessageService:
    return MessageService.for_session(session, settings, request.app.state.live)


Messages = Annotated[MessageService, Depends(_messages)]


@router.put(
    "/{handle}/following",
    operation_id="followCreator",
    summary="S'abonner à un créateur",
    responses=error_responses(401, 403, 404, 429),
    dependencies=[per_account("follow", FOLLOWS)],
)
async def follow(handle: str, account: CurrentAccount, service: Service) -> FollowOut:
    return await service.follow(account, handle)


@router.delete(
    "/{handle}/following",
    operation_id="unfollowCreator",
    summary="Se désabonner d'un créateur",
    responses=error_responses(401, 404),
)
async def unfollow(handle: str, account: CurrentAccount, service: Service) -> FollowOut:
    return await service.unfollow(account, handle)


@me_router.get(
    "/follow-requests",
    operation_id="listFollowRequests",
    summary="Demandes d'abonnement reçues (profil privé)",
    responses=error_responses(401),
)
async def follow_requests(account: CurrentAccount, service: Service) -> list[FollowRequestOut]:
    return await service.requests(account)


@me_router.put(
    "/follow-requests/{handle}",
    operation_id="acceptFollowRequest",
    summary="Accepter une demande d'abonnement",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401, 404),
)
async def accept_request(handle: str, account: CurrentAccount, service: Service) -> None:
    await service.accept(account, handle)


@me_router.delete(
    "/follow-requests/{handle}",
    operation_id="declineFollowRequest",
    summary="Refuser une demande d'abonnement",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401, 404),
)
async def decline_request(handle: str, account: CurrentAccount, service: Service) -> None:
    await service.decline(account, handle)


@me_router.put(
    "/privacy",
    operation_id="setPrivacy",
    summary="Rendre son profil privé ou public",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401),
)
async def set_privacy(data: PrivacyIn, account: CurrentAccount, service: Service) -> None:
    await service.set_private(account, data.is_private)


@router.put(
    "/{handle}/block",
    operation_id="blockCreator",
    summary="Bloquer un compte",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401, 403, 404),
)
async def block(handle: str, account: CurrentAccount, service: Service, messages: Messages) -> None:
    await service.block(account, handle)
    # Il sort aussi des groupes que j'anime.
    await messages.shut_out(account, handle)


@router.delete(
    "/{handle}/block",
    operation_id="unblockCreator",
    summary="Débloquer un compte",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401, 404),
)
async def unblock(handle: str, account: CurrentAccount, service: Service) -> None:
    await service.unblock(account, handle)


@router.put(
    "/{handle}/mute",
    operation_id="muteCreator",
    summary="Masquer un artiste de mes fils (il n'en sait rien, son profil reste ouvert)",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401, 403, 404),
)
async def mute(handle: str, account: CurrentAccount, service: Service) -> None:
    await service.mute(account, handle)


@router.delete(
    "/{handle}/mute",
    operation_id="unmuteCreator",
    summary="Revoir un artiste masqué dans mes fils",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401, 404),
)
async def unmute(handle: str, account: CurrentAccount, service: Service) -> None:
    await service.unmute(account, handle)


@me_router.get(
    "/blocked", operation_id="listBlocked", summary="Comptes que j'ai bloqués", responses=error_responses(401)
)
async def blocked(account: CurrentAccount, service: Service) -> list[BlockedOut]:
    return await service.blocked(account)


@me_router.get(
    "/muted",
    operation_id="listMuted",
    summary="Artistes que j'ai masqués de mes fils",
    responses=error_responses(401),
)
async def muted(account: CurrentAccount, service: Service) -> list[MutedOut]:
    return await service.muted(account)


@me_router.get(
    "/following",
    operation_id="listFollowing",
    summary="Les artistes que je suis, le plus récent d'abord (visibles par moi seul)",
    responses=error_responses(401),
)
async def following(account: CurrentAccount, service: Service) -> list[FollowingOut]:
    return await service.following(account)


@me_router.get(
    "/followers",
    operation_id="listFollowers",
    summary="Mes abonnés, le plus récent d'abord (visibles par moi seul)",
    responses=error_responses(401),
)
async def followers(account: CurrentAccount, service: Service) -> list[FollowerOut]:
    return await service.followers(account)


@me_router.delete(
    "/followers/{handle}",
    operation_id="removeFollower",
    summary="Retirer un abonné (il n'en est pas prévenu)",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401, 404),
)
async def remove_follower(handle: str, account: CurrentAccount, service: Service) -> None:
    await service.remove_follower(account, handle)

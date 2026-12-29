import uuid
from typing import Annotated

from fastapi import APIRouter, Depends, Query, status

from app.core.deps import SessionDep, SettingsDep
from app.core.errors import error_responses
from app.modules.feed.schemas import FeedItem
from app.modules.feed.service import FeedService
from app.modules.identity.api import RELAYS, CurrentAccount, OptionalAccount, per_account
from app.shared.domains import ArtDomain

router = APIRouter(prefix="/v1/feed", tags=["fil"])


def _service(session: SessionDep, settings: SettingsDep) -> FeedService:
    return FeedService.for_session(session, settings)


@router.get(
    "/recent",
    operation_id="getRecentFeed",
    summary="Fil Récent : les plus récentes d'abord, avancées selon leur aura publique ; le même pour tous (DSA)",
)
async def recent(
    service: Annotated[FeedService, Depends(_service)],
    viewer: OptionalAccount,
    limit: Annotated[int, Query(ge=1, le=50)] = 20,
    domain: ArtDomain | None = None,
) -> list[FeedItem]:
    return await service.recent(limit, domain, viewer)


@router.get(
    "/for-you",
    operation_id="getForYouFeed",
    summary="Fil Pour toi : les œuvres auxquelles tu donnerais de l'aura (+ ou −), 30 % d'exploration, 10 % de "
    "nouveaux créateurs ; chaque œuvre dit pourquoi elle est là",
    responses=error_responses(401),
)
async def for_you(
    account: CurrentAccount,
    service: Annotated[FeedService, Depends(_service)],
    limit: Annotated[int, Query(ge=1, le=50)] = 20,
) -> list[FeedItem]:
    return await service.for_you(limit, account)


@router.get(
    "/following",
    operation_id="getFollowingFeed",
    summary="Fil Abonnements : les artistes que tu suis, ce que tu n'as pas encore vu d'abord",
    responses=error_responses(401),
)
async def following(
    account: CurrentAccount,
    service: Annotated[FeedService, Depends(_service)],
    limit: Annotated[int, Query(ge=1, le=50)] = 20,
) -> list[FeedItem]:
    return await service.following(limit, account)


@router.get(
    "/relays",
    operation_id="listMyRelays",
    summary="Ce que j'ai relayé (identifiants), le plus récent d'abord",
    responses=error_responses(401),
)
async def my_relays(account: CurrentAccount, service: Annotated[FeedService, Depends(_service)]) -> list[uuid.UUID]:
    return await service.my_relays(account)


@router.put(
    "/relays/{content_id}",
    operation_id="relayWork",
    summary="Relayer l'œuvre d'un autre : elle passe dans le Pour toi de mes abonnés, « relayé par » moi",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401, 403, 404, 429),
    dependencies=[per_account("relais", RELAYS)],
)
async def relay(
    content_id: uuid.UUID, account: CurrentAccount, service: Annotated[FeedService, Depends(_service)]
) -> None:
    await service.relay(account, content_id)


@router.delete(
    "/relays/{content_id}",
    operation_id="unrelayWork",
    summary="Ne plus relayer cette œuvre",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401),
)
async def unrelay(
    content_id: uuid.UUID, account: CurrentAccount, service: Annotated[FeedService, Depends(_service)]
) -> None:
    await service.unrelay(account, content_id)


@router.put(
    "/hidden/{content_id}",
    operation_id="hideFromFeed",
    summary="« Pas pour moi » : ne plus voir cette œuvre dans mes fils (elle reste sur le profil de son auteur)",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401, 404),
)
async def hide(
    content_id: uuid.UUID, account: CurrentAccount, service: Annotated[FeedService, Depends(_service)]
) -> None:
    await service.hide(account, content_id)


@router.delete(
    "/hidden/{content_id}",
    operation_id="unhideFromFeed",
    summary="Revoir dans mes fils une œuvre écartée",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401),
)
async def unhide(
    content_id: uuid.UUID, account: CurrentAccount, service: Annotated[FeedService, Depends(_service)]
) -> None:
    await service.unhide(account, content_id)

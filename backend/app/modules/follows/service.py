import uuid
from collections.abc import Sequence

from sqlalchemy.ext.asyncio import AsyncSession

from app.core.errors import NotFoundError, RuleViolationError
from app.core.i18n import tr
from app.modules.feed.schemas import CreatorOut
from app.modules.follows.repository import FollowRepository
from app.modules.follows.schemas import (
    BlockedOut,
    FollowerOut,
    FollowingOut,
    FollowOut,
    FollowRequestOut,
    MutedOut,
)
from app.modules.identity.schemas import AccountOut
from app.modules.identity.service import IdentityService
from app.modules.notifications.service import NotificationService


class FollowService:
    """Abonnements. Suivre un créateur fait de l'abonné un « proche » : son vote de battle pèse ×0,1."""

    def __init__(
        self, follows: FollowRepository, identity: IdentityService, notifications: NotificationService
    ) -> None:
        self._follows = follows
        self._identity = identity
        self._notifications = notifications

    @classmethod
    def for_session(cls, session: AsyncSession) -> "FollowService":
        return cls(
            FollowRepository(session), IdentityService.for_session(session), NotificationService.for_session(session)
        )

    async def follow(self, follower: AccountOut, handle: str) -> FollowOut:
        followee = await self._identity.get_visible_by_handle(handle.lower())
        if followee.id == follower.id:
            raise RuleViolationError("On ne peut pas s'abonner à soi-même.")
        if await self.separated(follower.id, followee.id):
            raise NotFoundError(tr("Aucun compte « {handle} ».", handle=handle.lower()))
        if await self._follows.exists(follower.id, followee.id):
            return FollowOut(following=True, requested=False)
        if followee.is_private:
            if not await self._follows.has_request(follower.id, followee.id):
                await self._follows.add_request(follower.id, followee.id)
                await self._notifications.follow_request(followee.id, follower.id)
            return FollowOut(following=False, requested=True)
        await self._follows.add(follower.id, followee.id)
        return FollowOut(following=True, requested=False)

    async def unfollow(self, follower: AccountOut, handle: str) -> FollowOut:
        followee = await self._identity.get_by_handle(handle.lower())
        await self._follows.remove(follower.id, followee.id)
        if await self._follows.has_request(follower.id, followee.id):
            await self._follows.remove_request(follower.id, followee.id)
            await self._notifications.follow_request_closed(followee.id, follower.id)
        return FollowOut(following=False, requested=False)

    async def is_following(self, follower_id: uuid.UUID, followee_id: uuid.UUID) -> bool:
        return await self._follows.exists(follower_id, followee_id)

    async def following_of(self, follower_id: uuid.UUID) -> set[uuid.UUID]:
        """Les artistes que ce compte suit (abonnements acceptés)."""
        return await self._follows.following_of(follower_id)

    async def following_among(self, follower_id: uuid.UUID, followee_ids: Sequence[uuid.UUID]) -> set[uuid.UUID]:
        return await self._follows.following_among(follower_id, followee_ids)

    async def has_requested(self, requester_id: uuid.UUID, target_id: uuid.UUID) -> bool:
        return await self._follows.has_request(requester_id, target_id)

    async def requests(self, me: AccountOut) -> list[FollowRequestOut]:
        """Les demandes d'abonnement reçues ; celle d'un compte absent n'y paraît pas."""
        out = []
        for request in await self._follows.requests_for(me.id):
            requester = await self._identity.present(request.requester_id)
            if requester is None:
                continue
            out.append(
                FollowRequestOut(
                    requester=CreatorOut(
                        handle=requester.handle, display_name=requester.display_name, avatar_url=requester.avatar_url
                    ),
                    requested_at=request.created_at,
                )
            )
        return out

    async def accept(self, me: AccountOut, handle: str) -> None:
        requester = await self._identity.get_by_handle(handle.lower())
        if not await self._follows.has_request(requester.id, me.id):
            raise NotFoundError("Aucune demande de ce compte.")
        await self._follows.remove_request(requester.id, me.id)
        await self._follows.add(requester.id, me.id)
        await self._notifications.follow_request_closed(me.id, requester.id)
        await self._notifications.follow_accepted(requester.id, me.id)

    async def decline(self, me: AccountOut, handle: str) -> None:
        requester = await self._identity.get_by_handle(handle.lower())
        await self._follows.remove_request(requester.id, me.id)
        await self._notifications.follow_request_closed(me.id, requester.id)

    async def set_private(self, me: AccountOut, is_private: bool) -> None:
        """Repasser en public accepte les demandes en attente : plus rien ne les retient. Leurs lignes quittent
        l'activité, et chaque demandeur l'apprend une fois, comme pour une demande acceptée à la main."""
        await self._identity.set_private(me.id, is_private)
        if not is_private:
            pending = [r.requester_id for r in await self._follows.requests_for(me.id)]
            await self._follows.accept_all(me.id)
            for requester_id in pending:
                await self._notifications.follow_request_closed(me.id, requester_id)
                await self._notifications.follow_accepted(requester_id, me.id)

    async def followers_count(self, account_id: uuid.UUID) -> int:
        """Nombre d'abonnés : réservé aux statistiques du créateur lui-même."""
        return await self._follows.followers_count(account_id)

    async def followers_of(self, account_id: uuid.UUID) -> list[uuid.UUID]:
        return await self._follows.followers_of(account_id)

    async def followers(self, me: AccountOut) -> list[FollowerOut]:
        """Mes abonnés, le plus récent d'abord (mon profil, visible par moi seul)."""
        out = []
        for f in await self._follows.follows_of(me.id):
            other = await self._identity.present(f.follower_id)
            if other is None:
                continue
            out.append(
                FollowerOut(
                    account=CreatorOut(
                        handle=other.handle, display_name=other.display_name, avatar_url=other.avatar_url
                    ),
                    since=f.created_at,
                )
            )
        return out

    async def remove_follower(self, me: AccountOut, handle: str) -> None:
        """Retirer un abonné : il ne me suit plus et n'en est pas prévenu. Il peut se réabonner (sur un profil privé,
        par une nouvelle demande) ; pour l'en empêcher, il y a le blocage."""
        follower = await self._identity.get_by_handle(handle.lower())
        await self._follows.remove(follower.id, me.id)

    # ------------------------------------------------------------ blocage
    async def block(self, me: AccountOut, handle: str) -> None:
        other = await self._identity.get_visible_by_handle(handle.lower())
        if other.id == me.id:
            raise RuleViolationError("On ne peut pas se bloquer soi-même.")
        await self._follows.block(me.id, other.id)

    async def unblock(self, me: AccountOut, handle: str) -> None:
        other = await self._identity.get_by_handle(handle.lower())
        await self._follows.unblock(me.id, other.id)

    async def blocked(self, me: AccountOut) -> list[BlockedOut]:
        """Les comptes que j'ai bloqués ; un compte absent n'y paraît pas (le blocage reste, s'il revient)."""
        out = []
        for b in await self._follows.blocked_by(me.id):
            other = await self._identity.present(b.blocked_id)
            if other is None:
                continue
            out.append(
                BlockedOut(
                    account=CreatorOut(
                        handle=other.handle, display_name=other.display_name, avatar_url=other.avatar_url
                    ),
                    blocked_at=b.created_at,
                )
            )
        return out

    # ------------------------------------------------------------ masquage
    async def mute(self, me: AccountOut, handle: str) -> None:
        """Masquer un artiste de mes fils : ses œuvres n'y paraissent plus ; il n'en sait rien."""
        other = await self._identity.get_visible_by_handle(handle.lower())
        if other.id == me.id:
            raise RuleViolationError("On ne peut pas se masquer soi-même.")
        await self._follows.mute(me.id, other.id)

    async def unmute(self, me: AccountOut, handle: str) -> None:
        other = await self._identity.get_by_handle(handle.lower())
        await self._follows.unmute(me.id, other.id)

    async def following(self, me: AccountOut) -> list[FollowingOut]:
        """Les artistes que je suis, le plus récent d'abord (mon profil, visible par moi seul)."""
        out = []
        for f in await self._follows.follows_by(me.id):
            other = await self._identity.present(f.followee_id)
            if other is None:
                continue
            out.append(
                FollowingOut(
                    account=CreatorOut(
                        handle=other.handle, display_name=other.display_name, avatar_url=other.avatar_url
                    ),
                    since=f.created_at,
                )
            )
        return out

    async def muted(self, me: AccountOut) -> list[MutedOut]:
        """Les artistes que j'ai masqués, le plus récent d'abord (Paramètres → Artistes masqués). Un compte absent n'y
        paraît pas."""
        out = []
        for m in await self._follows.mutes_by(me.id):
            other = await self._identity.present(m.muted_id)
            if other is None:
                continue
            out.append(
                MutedOut(
                    account=CreatorOut(
                        handle=other.handle, display_name=other.display_name, avatar_url=other.avatar_url
                    ),
                    muted_at=m.created_at,
                )
            )
        return out

    async def muted_by(self, account_id: uuid.UUID) -> set[uuid.UUID]:
        return await self._follows.muted_by(account_id)

    async def blocked_ids(self, account_id: uuid.UUID) -> set[uuid.UUID]:
        """Les comptes que celui-ci a bloqués."""
        return await self._follows.blocked_ids(account_id)

    async def blocker_ids(self, account_id: uuid.UUID) -> set[uuid.UUID]:
        """Les comptes qui ont bloqué celui-ci."""
        return await self._follows.blocker_ids(account_id)

    async def has_blocked(self, blocker_id: uuid.UUID, blocked_id: uuid.UUID) -> bool:
        return await self._follows.has_blocked(blocker_id, blocked_id)

    async def separated(self, a: uuid.UUID, b: uuid.UUID) -> bool:
        """Vrai si l'un des deux a bloqué l'autre."""
        return await self._follows.has_blocked(a, b) or await self._follows.has_blocked(b, a)

    async def forget(self, account_id: uuid.UUID) -> None:
        await self._follows.forget(account_id)

    async def hidden_for(self, account_id: uuid.UUID) -> set[uuid.UUID]:
        return await self._follows.hidden_for(account_id)

    async def closed_to(self, viewer_id: uuid.UUID | None) -> set[uuid.UUID]:
        """Les comptes privés dont ce lecteur ne voit pas les œuvres : tous, sans compte ; sinon ceux qu'il ne suit
        pas (les siennes restent à lui). Un compte privé ne montre ses œuvres qu'à ses abonnés, nulle part ailleurs."""
        private = await self._identity.private_ids()
        if viewer_id is None or not private:
            return private
        return private - await self._follows.following_of(viewer_id) - {viewer_id}

    async def can_see_works_of(self, viewer_id: uuid.UUID | None, creator_id: uuid.UUID) -> bool:
        return creator_id not in await self.closed_to(viewer_id)

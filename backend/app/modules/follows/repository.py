import uuid
from collections.abc import Sequence

from sqlalchemy import delete, func, or_, select
from sqlalchemy.ext.asyncio import AsyncSession

from app.modules.follows.models import Block, Follow, FollowRequest, Mute


class FollowRepository:
    def __init__(self, session: AsyncSession) -> None:
        self._session = session

    async def exists(self, follower_id: uuid.UUID, followee_id: uuid.UUID) -> bool:
        found = await self._session.scalar(
            select(Follow.id).where(Follow.follower_id == follower_id, Follow.followee_id == followee_id)
        )
        return found is not None

    async def add(self, follower_id: uuid.UUID, followee_id: uuid.UUID) -> None:
        if not await self.exists(follower_id, followee_id):
            self._session.add(Follow(follower_id=follower_id, followee_id=followee_id))
            await self._session.commit()

    async def remove(self, follower_id: uuid.UUID, followee_id: uuid.UUID) -> None:
        await self._session.execute(
            delete(Follow).where(Follow.follower_id == follower_id, Follow.followee_id == followee_id)
        )
        await self._session.commit()

    async def follows_by(self, follower_id: uuid.UUID) -> Sequence[Follow]:
        rows = await self._session.scalars(
            select(Follow).where(Follow.follower_id == follower_id).order_by(Follow.created_at.desc())
        )
        return rows.all()

    async def following_of(self, follower_id: uuid.UUID) -> set[uuid.UUID]:
        rows = await self._session.scalars(select(Follow.followee_id).where(Follow.follower_id == follower_id))
        return set(rows.all())

    async def following_among(self, follower_id: uuid.UUID, followee_ids: Sequence[uuid.UUID]) -> set[uuid.UUID]:
        if not followee_ids:
            return set()
        rows = await self._session.scalars(
            select(Follow.followee_id).where(Follow.follower_id == follower_id, Follow.followee_id.in_(followee_ids))
        )
        return set(rows)

    async def has_request(self, requester_id: uuid.UUID, target_id: uuid.UUID) -> bool:
        found = await self._session.scalar(
            select(FollowRequest.id).where(
                FollowRequest.requester_id == requester_id, FollowRequest.target_id == target_id
            )
        )
        return found is not None

    async def add_request(self, requester_id: uuid.UUID, target_id: uuid.UUID) -> None:
        if not await self.has_request(requester_id, target_id):
            self._session.add(FollowRequest(requester_id=requester_id, target_id=target_id))
            await self._session.commit()

    async def remove_request(self, requester_id: uuid.UUID, target_id: uuid.UUID) -> None:
        await self._session.execute(
            delete(FollowRequest).where(
                FollowRequest.requester_id == requester_id, FollowRequest.target_id == target_id
            )
        )
        await self._session.commit()

    async def requests_for(self, target_id: uuid.UUID) -> Sequence[FollowRequest]:
        rows = await self._session.scalars(
            select(FollowRequest).where(FollowRequest.target_id == target_id).order_by(FollowRequest.created_at.desc())
        )
        return rows.all()

    async def accept_all(self, target_id: uuid.UUID) -> None:
        """Le profil redevient public : toutes les demandes en attente deviennent des abonnements."""
        for request in await self.requests_for(target_id):
            if not await self.exists(request.requester_id, target_id):
                self._session.add(Follow(follower_id=request.requester_id, followee_id=target_id))
        await self._session.execute(delete(FollowRequest).where(FollowRequest.target_id == target_id))
        await self._session.commit()

    async def followers_count(self, followee_id: uuid.UUID) -> int:
        return int(await self._session.scalar(select(func.count()).where(Follow.followee_id == followee_id)) or 0)

    async def followers_of(self, followee_id: uuid.UUID) -> list[uuid.UUID]:
        return list(await self._session.scalars(select(Follow.follower_id).where(Follow.followee_id == followee_id)))

    async def follows_of(self, followee_id: uuid.UUID) -> Sequence[Follow]:
        """Les abonnements reçus par ce compte, le plus récent d'abord."""
        rows = await self._session.scalars(
            select(Follow).where(Follow.followee_id == followee_id).order_by(Follow.created_at.desc())
        )
        return rows.all()

    async def block(self, blocker_id: uuid.UUID, blocked_id: uuid.UUID) -> None:
        """Bloquer défait aussi les abonnements et demandes, dans les deux sens."""
        pair = [(blocker_id, blocked_id), (blocked_id, blocker_id)]
        for a, b in pair:
            await self._session.execute(delete(Follow).where(Follow.follower_id == a, Follow.followee_id == b))
            await self._session.execute(
                delete(FollowRequest).where(FollowRequest.requester_id == a, FollowRequest.target_id == b)
            )
        exists = await self._session.scalar(
            select(Block.id).where(Block.blocker_id == blocker_id, Block.blocked_id == blocked_id)
        )
        if exists is None:
            self._session.add(Block(blocker_id=blocker_id, blocked_id=blocked_id))
        await self._session.commit()

    async def unblock(self, blocker_id: uuid.UUID, blocked_id: uuid.UUID) -> None:
        await self._session.execute(delete(Block).where(Block.blocker_id == blocker_id, Block.blocked_id == blocked_id))
        await self._session.commit()

    async def blocked_by(self, blocker_id: uuid.UUID) -> Sequence[Block]:
        rows = await self._session.scalars(
            select(Block).where(Block.blocker_id == blocker_id).order_by(Block.created_at.desc())
        )
        return rows.all()

    async def blocked_ids(self, blocker_id: uuid.UUID) -> set[uuid.UUID]:
        return set((await self._session.scalars(select(Block.blocked_id).where(Block.blocker_id == blocker_id))).all())

    async def blocker_ids(self, blocked_id: uuid.UUID) -> set[uuid.UUID]:
        return set((await self._session.scalars(select(Block.blocker_id).where(Block.blocked_id == blocked_id))).all())

    async def has_blocked(self, blocker_id: uuid.UUID, blocked_id: uuid.UUID) -> bool:
        found = await self._session.scalar(
            select(Block.id).where(Block.blocker_id == blocker_id, Block.blocked_id == blocked_id)
        )
        return found is not None

    async def forget(self, account_id: uuid.UUID) -> None:
        """Efface tous les liens d'un compte : abonnements, demandes, blocages et masquages, dans les deux sens."""
        for model, left, right in (
            (Follow, Follow.follower_id, Follow.followee_id),
            (FollowRequest, FollowRequest.requester_id, FollowRequest.target_id),
            (Block, Block.blocker_id, Block.blocked_id),
            (Mute, Mute.muter_id, Mute.muted_id),
        ):
            await self._session.execute(delete(model).where(or_(left == account_id, right == account_id)))
        await self._session.commit()

    async def hidden_for(self, account_id: uuid.UUID) -> set[uuid.UUID]:
        """Comptes séparés de celui-ci par un blocage, quel que soit le sens."""
        rows = await self._session.execute(
            select(Block.blocker_id, Block.blocked_id).where(
                or_(Block.blocker_id == account_id, Block.blocked_id == account_id)
            )
        )
        return {b if a == account_id else a for a, b in rows.all()}

    async def mute(self, muter_id: uuid.UUID, muted_id: uuid.UUID) -> None:
        exists = await self._session.scalar(select(Mute.id).where(Mute.muter_id == muter_id, Mute.muted_id == muted_id))
        if exists is None:
            self._session.add(Mute(muter_id=muter_id, muted_id=muted_id))
            await self._session.commit()

    async def unmute(self, muter_id: uuid.UUID, muted_id: uuid.UUID) -> None:
        await self._session.execute(delete(Mute).where(Mute.muter_id == muter_id, Mute.muted_id == muted_id))
        await self._session.commit()

    async def muted_by(self, muter_id: uuid.UUID) -> set[uuid.UUID]:
        rows = await self._session.scalars(select(Mute.muted_id).where(Mute.muter_id == muter_id))
        return set(rows.all())

    async def mutes_by(self, muter_id: uuid.UUID) -> Sequence[Mute]:
        rows = await self._session.scalars(
            select(Mute).where(Mute.muter_id == muter_id).order_by(Mute.created_at.desc())
        )
        return rows.all()

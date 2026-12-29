import uuid
from collections.abc import Sequence
from datetime import datetime

from sqlalchemy import delete, func, select
from sqlalchemy.ext.asyncio import AsyncSession

from app.modules.genesis.models import Genesis, GenesisFragment, GenesisView


class GenesisRepository:
    def __init__(self, session: AsyncSession) -> None:
        self._session = session

    # ─── Genèses ───

    async def add(self, genesis: Genesis) -> Genesis:
        self._session.add(genesis)
        await self._session.commit()
        await self._session.refresh(genesis)
        return genesis

    async def get(self, genesis_id: uuid.UUID) -> Genesis | None:
        return await self._session.get(Genesis, genesis_id)

    async def of_owner(self, owner_id: uuid.UUID) -> list[Genesis]:
        rows = await self._session.scalars(
            select(Genesis).where(Genesis.owner_id == owner_id).order_by(Genesis.created_at.desc())
        )
        return list(rows)

    async def for_content(self, content_id: uuid.UUID) -> Genesis | None:
        return await self._session.scalar(select(Genesis).where(Genesis.content_id == content_id))

    async def save(self) -> None:
        await self._session.commit()

    async def remove(self, genesis: Genesis) -> None:
        ids = list(
            await self._session.scalars(select(GenesisFragment.id).where(GenesisFragment.genesis_id == genesis.id))
        )
        await self._forget_children(ids)
        await self._session.execute(delete(GenesisFragment).where(GenesisFragment.genesis_id == genesis.id))
        await self._session.delete(genesis)
        await self._session.commit()

    # ─── Fragments ───

    async def add_fragment(self, fragment: GenesisFragment) -> GenesisFragment:
        self._session.add(fragment)
        await self._session.commit()
        await self._session.refresh(fragment)
        return fragment

    async def fragment(self, fragment_id: uuid.UUID) -> GenesisFragment | None:
        return await self._session.get(GenesisFragment, fragment_id)

    async def fragments(self, genesis_id: uuid.UUID) -> list[GenesisFragment]:
        rows = await self._session.scalars(
            select(GenesisFragment).where(GenesisFragment.genesis_id == genesis_id).order_by(GenesisFragment.created_at)
        )
        return list(rows)

    async def expired_simple(self, before: datetime) -> list[GenesisFragment]:
        """Les stories simples (rangées dans l'œuvre sans nom de leur compte) publiées avant `before`."""
        rows = await self._session.scalars(
            select(GenesisFragment)
            .join(Genesis, Genesis.id == GenesisFragment.genesis_id)
            .where(Genesis.content_id.is_(None), Genesis.title == "", GenesisFragment.created_at < before)
        )
        return list(rows)

    async def recent(self, owner_ids: Sequence[uuid.UUID], since: datetime) -> list[GenesisFragment]:
        if not owner_ids:
            return []
        rows = await self._session.scalars(
            select(GenesisFragment)
            .where(GenesisFragment.owner_id.in_(owner_ids), GenesisFragment.created_at >= since)
            .order_by(GenesisFragment.created_at)
        )
        return list(rows)

    async def counts(self, genesis_ids: Sequence[uuid.UUID]) -> dict[uuid.UUID, tuple[int, datetime | None]]:
        if not genesis_ids:
            return {}
        rows = await self._session.execute(
            select(GenesisFragment.genesis_id, func.count(), func.max(GenesisFragment.created_at))
            .where(GenesisFragment.genesis_id.in_(genesis_ids))
            .group_by(GenesisFragment.genesis_id)
        )
        return {gid: (n, last) for gid, n, last in rows}

    async def attached_counts(self, content_ids: Sequence[uuid.UUID]) -> dict[uuid.UUID, int]:
        """Pour des œuvres publiées : le nombre de fragments de leur Genèse (absentes : aucune)."""
        if not content_ids:
            return {}
        rows = await self._session.execute(
            select(Genesis.content_id, func.count(GenesisFragment.id))
            .join(GenesisFragment, GenesisFragment.genesis_id == Genesis.id)
            .where(Genesis.content_id.in_(content_ids))
            .group_by(Genesis.content_id)
        )
        return {cid: n for cid, n in rows if cid is not None}

    async def remove_fragment(self, fragment: GenesisFragment) -> None:
        await self._forget_children([fragment.id])
        await self._session.delete(fragment)
        await self._session.commit()

    async def _forget_children(self, ids: Sequence[uuid.UUID]) -> None:
        """Ce qui pend à des stories : qui les a vues."""
        if not ids:
            return
        await self._session.execute(delete(GenesisView).where(GenesisView.fragment_id.in_(ids)))

    # ─── Vu ───

    async def seen_among(self, viewer_id: uuid.UUID, fragment_ids: Sequence[uuid.UUID]) -> set[uuid.UUID]:
        if not fragment_ids:
            return set()
        rows = await self._session.scalars(
            select(GenesisView.fragment_id).where(
                GenesisView.viewer_id == viewer_id, GenesisView.fragment_id.in_(fragment_ids)
            )
        )
        return set(rows)

    async def mark_seen(self, viewer_id: uuid.UUID, fragment_id: uuid.UUID) -> None:
        if fragment_id in await self.seen_among(viewer_id, [fragment_id]):
            return
        self._session.add(GenesisView(fragment_id=fragment_id, viewer_id=viewer_id))
        await self._session.commit()

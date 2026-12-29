import uuid
from collections.abc import Sequence
from datetime import datetime

from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.modules.streams.models import Stream


class StreamRepository:
    def __init__(self, session: AsyncSession) -> None:
        self._session = session

    async def add(self, stream: Stream) -> Stream:
        self._session.add(stream)
        await self._session.commit()
        await self._session.refresh(stream)
        return stream

    async def get(self, stream_id: uuid.UUID) -> Stream | None:
        return await self._session.get(Stream, stream_id)

    async def save(self) -> None:
        await self._session.commit()

    async def all_live(self, since: datetime) -> list[Stream]:
        """Tous les directs en cours (commencés depuis `since`), pour le ménage de chaque minute."""
        rows = await self._session.scalars(select(Stream).where(Stream.ended_at.is_(None), Stream.started_at >= since))
        return list(rows.all())

    async def live_of(self, owner_ids: Sequence[uuid.UUID], since: datetime) -> list[Stream]:
        """Les directs en cours de ces comptes (commencés depuis `since`), le plus récent d'abord."""
        if not owner_ids:
            return []
        rows = await self._session.scalars(
            select(Stream)
            .where(Stream.owner_id.in_(owner_ids), Stream.ended_at.is_(None), Stream.started_at >= since)
            .order_by(Stream.started_at.desc())
        )
        return list(rows.all())

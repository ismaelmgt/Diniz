import uuid
from collections import defaultdict
from datetime import datetime

from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.modules.calls.models import Call, CallEntry, CallVote


class CallRepository:
    def __init__(self, session: AsyncSession) -> None:
        self._session = session

    async def add(self, item: Call | CallEntry | CallVote) -> None:
        self._session.add(item)
        await self._session.commit()

    async def get(self, call_id: uuid.UUID) -> Call | None:
        return await self._session.get(Call, call_id)

    async def listing(self, domain: str | None, status: str, closed_since: datetime | None, limit: int) -> list[Call]:
        query = select(Call).where(Call.status == status)
        if domain is not None:
            query = query.where(Call.domain == domain)
        if closed_since is not None:
            query = query.where(Call.ends_at >= closed_since)
        order = Call.ends_at.asc() if status == "open" else Call.ends_at.desc()
        return list(await self._session.scalars(query.order_by(order).limit(limit)))

    async def due(self, at: datetime) -> list[Call]:
        return list(await self._session.scalars(select(Call).where(Call.status == "open", Call.ends_at <= at)))

    async def entries(self, call_id: uuid.UUID) -> list[CallEntry]:
        rows = await self._session.scalars(
            select(CallEntry).where(CallEntry.call_id == call_id).order_by(CallEntry.created_at)
        )
        return list(rows)

    async def votes_by(self, call_id: uuid.UUID, voter_id: uuid.UUID) -> dict[uuid.UUID, int]:
        rows = await self._session.scalars(
            select(CallVote).where(CallVote.call_id == call_id, CallVote.voter_id == voter_id)
        )
        given: dict[uuid.UUID, int] = defaultdict(int)
        for vote in rows:
            given[vote.entry_id] += vote.points
        return dict(given)

    async def weighted_scores(self, call_id: uuid.UUID) -> dict[uuid.UUID, float]:
        scores: dict[uuid.UUID, float] = defaultdict(float)
        for vote in await self._session.scalars(select(CallVote).where(CallVote.call_id == call_id)):
            scores[vote.entry_id] += vote.points * vote.weight
        return dict(scores)

    async def podiums_of(self, creator_id: uuid.UUID, podium: int) -> list[tuple[Call, CallEntry]]:
        rows = await self._session.execute(
            select(Call, CallEntry)
            .join(CallEntry, CallEntry.call_id == Call.id)
            .where(
                CallEntry.creator_id == creator_id,
                Call.status == "closed",
                CallEntry.rank >= 1,
                CallEntry.rank <= podium,
            )
            .order_by(Call.ends_at.desc())
        )
        return [(row[0], row[1]) for row in rows]

    async def count_entries(self, call_id: uuid.UUID) -> int:
        return len(await self.entries(call_id))

    async def save(self) -> None:
        await self._session.commit()

    async def open_with_content(self, content_id: uuid.UUID) -> list[Call]:
        rows = await self._session.scalars(
            select(Call)
            .join(CallEntry, CallEntry.call_id == Call.id)
            .where(CallEntry.content_id == content_id, Call.status == "open")
        )
        return list(rows)

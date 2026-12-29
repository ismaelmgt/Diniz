import uuid
from collections.abc import Sequence
from datetime import datetime

from sqlalchemy import func, or_, select, true
from sqlalchemy.ext.asyncio import AsyncSession

from app.modules.signals.models import WorkView


class SignalRepository:
    def __init__(self, session: AsyncSession) -> None:
        self._session = session

    async def add_all(self, views: list[WorkView]) -> None:
        self._session.add_all(views)
        await self._session.commit()

    async def views_of(
        self, content_ids: Sequence[uuid.UUID], since: datetime | None, excluding: uuid.UUID | None = None
    ) -> Sequence[WorkView]:
        if not content_ids:
            return []
        rows = await self._session.scalars(
            select(WorkView).where(
                WorkView.content_id.in_(content_ids),
                WorkView.seen_at >= since if since is not None else true(),
                or_(WorkView.account_id.is_(None), WorkView.account_id != excluding) if excluding else true(),
            )
        )
        return rows.all()

    async def seen_by(self, account_id: uuid.UUID) -> set[uuid.UUID]:
        rows = await self._session.scalars(
            select(WorkView.content_id).where(WorkView.account_id == account_id).distinct()
        )
        return set(rows.all())

    async def first_views_by(self, account_id: uuid.UUID, limit: int) -> Sequence[tuple[uuid.UUID, datetime]]:
        """Première vue de chaque œuvre par ce compte, les plus récentes d'abord."""
        first = func.min(WorkView.seen_at).label("first")
        rows = await self._session.execute(
            select(WorkView.content_id, first)
            .where(WorkView.account_id == account_id)
            .group_by(WorkView.content_id)
            .order_by(first.desc())
            .limit(limit)
        )
        return [(cid, seen) for cid, seen in rows.all()]

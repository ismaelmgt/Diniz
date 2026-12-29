import uuid
from collections.abc import Sequence

from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.modules.imports.models import ImportItem


class ImportRepository:
    def __init__(self, session: AsyncSession) -> None:
        self._session = session

    async def all_for(self, account_id: uuid.UUID, source: str) -> list[ImportItem]:
        rows = await self._session.scalars(
            select(ImportItem).where(ImportItem.account_id == account_id, ImportItem.source == source)
        )
        return list(rows)

    async def forget(self, items: list[ImportItem]) -> None:
        for item in items:
            await self._session.delete(item)
        await self._session.commit()

    async def add(self, item: ImportItem) -> None:
        self._session.add(item)
        await self._session.commit()

    async def pending(self, account_id: uuid.UUID) -> Sequence[ImportItem]:
        rows = await self._session.scalars(
            select(ImportItem)
            .where(ImportItem.account_id == account_id, ImportItem.done.is_(False))
            .order_by(ImportItem.taken_at.desc())
        )
        return rows.all()

    async def get(self, account_id: uuid.UUID, item_id: uuid.UUID) -> ImportItem | None:
        return await self._session.scalar(
            select(ImportItem).where(
                ImportItem.id == item_id, ImportItem.account_id == account_id, ImportItem.done.is_(False)
            )
        )

    async def mark_done(self, item: ImportItem, content_id: uuid.UUID | None = None) -> None:
        item.done = True
        item.content_id = content_id
        await self._session.commit()

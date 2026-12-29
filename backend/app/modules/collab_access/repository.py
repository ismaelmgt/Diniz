import uuid
from datetime import UTC, datetime

from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.modules.collab_access.models import CollabAccess


class CollabAccessRepository:
    def __init__(self, session: AsyncSession) -> None:
        self._session = session

    async def get(self, account_id: uuid.UUID) -> CollabAccess | None:
        return await self._session.get(CollabAccess, account_id)

    async def active_ids(self, account_ids: list[uuid.UUID], at: datetime) -> set[uuid.UUID]:
        if not account_ids:
            return set()
        query = select(CollabAccess.account_id).where(
            CollabAccess.account_id.in_(account_ids), CollabAccess.until.is_not(None), CollabAccess.until > at
        )
        return set(await self._session.scalars(query))

    async def put(self, account_id: uuid.UUID, **values: object) -> CollabAccess:
        """Change la ligne du compte (créée au besoin). Ne valide pas la session."""
        row = await self._session.get(CollabAccess, account_id)
        if row is None:
            row = CollabAccess(account_id=account_id)
            self._session.add(row)
        for name, value in values.items():
            setattr(row, name, value)
        row.updated_at = datetime.now(UTC)
        await self._session.flush()
        return row

    async def save(self) -> None:
        await self._session.commit()

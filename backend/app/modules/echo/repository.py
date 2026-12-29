import uuid

from sqlalchemy import delete, select
from sqlalchemy.ext.asyncio import AsyncSession

from app.modules.echo.models import EchoSave


class EchoSaveRepository:
    def __init__(self, session: AsyncSession) -> None:
        self._session = session

    async def add(self, account_id: uuid.UUID, content_id: uuid.UUID) -> None:
        if not await self.is_saved(account_id, content_id):
            self._session.add(EchoSave(account_id=account_id, content_id=content_id))
            await self._session.commit()

    async def remove(self, account_id: uuid.UUID, content_id: uuid.UUID) -> None:
        await self._session.execute(
            delete(EchoSave).where(EchoSave.account_id == account_id, EchoSave.content_id == content_id)
        )
        await self._session.commit()

    async def is_saved(self, account_id: uuid.UUID, content_id: uuid.UUID) -> bool:
        found = await self._session.scalar(
            select(EchoSave.id).where(EchoSave.account_id == account_id, EchoSave.content_id == content_id)
        )
        return found is not None

    async def saved(self, account_id: uuid.UUID, limit: int) -> list[uuid.UUID]:
        """Mes échos enregistrés, le dernier d'abord."""
        query = (
            select(EchoSave.content_id)
            .where(EchoSave.account_id == account_id)
            .order_by(EchoSave.saved_at.desc())
            .limit(limit)
        )
        return list(await self._session.scalars(query))

    async def take_all(self) -> list[tuple[uuid.UUID, uuid.UUID]]:
        """Tous les échos enregistrés (compte, œuvre), le plus ancien d'abord, retirés de cette table."""
        rows = (
            await self._session.execute(select(EchoSave.account_id, EchoSave.content_id).order_by(EchoSave.saved_at))
        ).all()
        if rows:
            await self._session.execute(delete(EchoSave))
            await self._session.commit()
        return [(account_id, content_id) for account_id, content_id in rows]

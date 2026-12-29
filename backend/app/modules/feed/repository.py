import uuid
from datetime import datetime

from sqlalchemy import delete, select
from sqlalchemy.ext.asyncio import AsyncSession

from app.modules.feed.models import FeedHide, FeedRelay, FeedServing


class FeedHideRepository:
    def __init__(self, session: AsyncSession) -> None:
        self._session = session

    async def hide(self, account_id: uuid.UUID, content_id: uuid.UUID) -> None:
        exists = await self._session.scalar(
            select(FeedHide.id).where(FeedHide.account_id == account_id, FeedHide.content_id == content_id)
        )
        if exists is None:
            self._session.add(FeedHide(account_id=account_id, content_id=content_id))
            await self._session.commit()

    async def unhide(self, account_id: uuid.UUID, content_id: uuid.UUID) -> None:
        await self._session.execute(
            delete(FeedHide).where(FeedHide.account_id == account_id, FeedHide.content_id == content_id)
        )
        await self._session.commit()

    async def hidden_by(self, account_id: uuid.UUID) -> set[uuid.UUID]:
        rows = await self._session.scalars(select(FeedHide.content_id).where(FeedHide.account_id == account_id))
        return set(rows.all())

    async def forget(self, account_id: uuid.UUID) -> None:
        await self._session.execute(delete(FeedHide).where(FeedHide.account_id == account_id))
        await self._session.commit()


class FeedServingRepository:
    def __init__(self, session: AsyncSession) -> None:
        self._session = session

    async def log(self, account_id: uuid.UUID, rows: list[FeedServing], forget_before: datetime) -> None:
        """Ajoute un lot servi ; ce qui a passé la durée de garde, pour ce compte, est effacé au passage."""
        await self._session.execute(
            delete(FeedServing).where(FeedServing.account_id == account_id, FeedServing.served_at < forget_before)
        )
        self._session.add_all(rows)
        await self._session.commit()

    async def served_to(self, account_id: uuid.UUID) -> list[FeedServing]:
        rows = await self._session.scalars(
            select(FeedServing).where(FeedServing.account_id == account_id).order_by(FeedServing.served_at)
        )
        return list(rows.all())

    async def forget(self, account_id: uuid.UUID) -> None:
        await self._session.execute(delete(FeedServing).where(FeedServing.account_id == account_id))
        await self._session.commit()


class FeedRelayRepository:
    def __init__(self, session: AsyncSession) -> None:
        self._session = session

    async def relay(self, account_id: uuid.UUID, content_id: uuid.UUID) -> None:
        exists = await self._session.scalar(
            select(FeedRelay.id).where(FeedRelay.account_id == account_id, FeedRelay.content_id == content_id)
        )
        if exists is None:
            self._session.add(FeedRelay(account_id=account_id, content_id=content_id))
            await self._session.commit()

    async def unrelay(self, account_id: uuid.UUID, content_id: uuid.UUID) -> None:
        await self._session.execute(
            delete(FeedRelay).where(FeedRelay.account_id == account_id, FeedRelay.content_id == content_id)
        )
        await self._session.commit()

    async def relayed_by(self, account_id: uuid.UUID) -> list[uuid.UUID]:
        """Ce que ce compte a relayé, le plus récent d'abord."""
        rows = await self._session.scalars(
            select(FeedRelay.content_id).where(FeedRelay.account_id == account_id).order_by(FeedRelay.created_at.desc())
        )
        return list(rows.all())

    async def relays_by(self, account_ids: set[uuid.UUID], since: datetime) -> list[FeedRelay]:
        """Les relais de ces comptes depuis `since`, le plus récent d'abord."""
        if not account_ids:
            return []
        rows = await self._session.scalars(
            select(FeedRelay)
            .where(FeedRelay.account_id.in_(account_ids), FeedRelay.created_at >= since)
            .order_by(FeedRelay.created_at.desc())
        )
        return list(rows.all())

    async def forget(self, account_id: uuid.UUID) -> None:
        await self._session.execute(delete(FeedRelay).where(FeedRelay.account_id == account_id))
        await self._session.commit()

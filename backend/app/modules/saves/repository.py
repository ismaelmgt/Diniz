import uuid
from collections.abc import Sequence

from sqlalchemy import delete, func, select
from sqlalchemy.ext.asyncio import AsyncSession

from app.modules.saves.models import SaveCollection, SaveCollectionItem, SavedWork


class SaveRepository:
    def __init__(self, session: AsyncSession) -> None:
        self._session = session

    async def saved(self, account_id: uuid.UUID) -> Sequence[SavedWork]:
        query = select(SavedWork).where(SavedWork.account_id == account_id).order_by(SavedWork.saved_at.desc())
        return (await self._session.scalars(query)).all()

    async def find(self, account_id: uuid.UUID, content_id: uuid.UUID) -> SavedWork | None:
        return await self._session.scalar(
            select(SavedWork).where(SavedWork.account_id == account_id, SavedWork.content_id == content_id)
        )

    async def save(self, account_id: uuid.UUID, content_id: uuid.UUID) -> None:
        if await self.find(account_id, content_id) is None:
            self._session.add(SavedWork(account_id=account_id, content_id=content_id))
            await self._session.commit()

    async def unsave(self, account_id: uuid.UUID, content_id: uuid.UUID) -> None:
        mine = select(SaveCollection.id).where(SaveCollection.account_id == account_id)
        await self._session.execute(
            delete(SaveCollectionItem).where(
                SaveCollectionItem.collection_id.in_(mine), SaveCollectionItem.content_id == content_id
            )
        )
        await self._session.execute(
            delete(SavedWork).where(SavedWork.account_id == account_id, SavedWork.content_id == content_id)
        )
        await self._session.commit()

    async def collections(self, account_id: uuid.UUID) -> Sequence[SaveCollection]:
        query = (
            select(SaveCollection)
            .where(SaveCollection.account_id == account_id)
            .order_by(SaveCollection.position, SaveCollection.created_at)
        )
        return (await self._session.scalars(query)).all()

    async def collection(self, collection_id: uuid.UUID) -> SaveCollection | None:
        return await self._session.get(SaveCollection, collection_id)

    async def add_collection(self, collection: SaveCollection) -> SaveCollection:
        self._session.add(collection)
        await self._session.commit()
        return collection

    async def delete_collection(self, collection: SaveCollection) -> None:
        await self._session.execute(delete(SaveCollectionItem).where(SaveCollectionItem.collection_id == collection.id))
        await self._session.delete(collection)
        await self._session.commit()

    async def items(self, collection_id: uuid.UUID) -> Sequence[SaveCollectionItem]:
        query = (
            select(SaveCollectionItem)
            .where(SaveCollectionItem.collection_id == collection_id)
            .order_by(SaveCollectionItem.added_at.desc())
        )
        return (await self._session.scalars(query)).all()

    async def count(self, collection_id: uuid.UUID) -> int:
        query = (
            select(func.count())
            .select_from(SaveCollectionItem)
            .where(SaveCollectionItem.collection_id == collection_id)
        )
        return int(await self._session.scalar(query) or 0)

    async def add_item(self, collection_id: uuid.UUID, content_id: uuid.UUID) -> None:
        exists = await self._session.scalar(
            select(SaveCollectionItem).where(
                SaveCollectionItem.collection_id == collection_id, SaveCollectionItem.content_id == content_id
            )
        )
        if exists is None:
            self._session.add(SaveCollectionItem(collection_id=collection_id, content_id=content_id))
            await self._session.commit()

    async def remove_item(self, collection_id: uuid.UUID, content_id: uuid.UUID) -> None:
        await self._session.execute(
            delete(SaveCollectionItem).where(
                SaveCollectionItem.collection_id == collection_id, SaveCollectionItem.content_id == content_id
            )
        )
        await self._session.commit()

    async def collections_with(self, account_id: uuid.UUID, content_id: uuid.UUID) -> list[uuid.UUID]:
        query = (
            select(SaveCollectionItem.collection_id)
            .join(SaveCollection, SaveCollection.id == SaveCollectionItem.collection_id)
            .where(SaveCollection.account_id == account_id, SaveCollectionItem.content_id == content_id)
        )
        return list(await self._session.scalars(query))

    async def save_changes(self) -> None:
        await self._session.commit()

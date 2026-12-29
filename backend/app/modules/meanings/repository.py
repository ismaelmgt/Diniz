import uuid

from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.modules.meanings.models import ContentMeaning


class MeaningRepository:
    def __init__(self, session: AsyncSession) -> None:
        self._session = session

    async def many(self, content_ids: list[uuid.UUID]) -> dict[uuid.UUID, ContentMeaning]:
        if not content_ids:
            return {}
        rows = await self._session.scalars(select(ContentMeaning).where(ContentMeaning.content_id.in_(content_ids)))
        return {row.content_id: row for row in rows}

    async def put(self, meaning: ContentMeaning) -> None:
        await self._session.merge(meaning)
        await self._session.commit()

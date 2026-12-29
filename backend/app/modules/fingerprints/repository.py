import uuid
from collections.abc import Sequence

from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.modules.fingerprints.models import Fingerprint


class FingerprintRepository:
    def __init__(self, session: AsyncSession) -> None:
        self._session = session

    async def many(self, media_ids: Sequence[uuid.UUID]) -> dict[uuid.UUID, Fingerprint]:
        if not media_ids:
            return {}
        rows = await self._session.scalars(select(Fingerprint).where(Fingerprint.media_id.in_(list(media_ids))))
        return {row.media_id: row for row in rows}

    async def save(self, fingerprint: Fingerprint) -> None:
        await self._session.merge(fingerprint)
        await self._session.commit()

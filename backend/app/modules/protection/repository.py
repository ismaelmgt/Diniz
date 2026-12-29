import uuid
from collections.abc import Sequence
from datetime import UTC, datetime

from sqlalchemy import func, select
from sqlalchemy.ext.asyncio import AsyncSession

from app.modules.protection.models import ProtectedMedia, ProtectionSetting


class ProtectionRepository:
    def __init__(self, session: AsyncSession) -> None:
        self._session = session

    # Le réglage

    async def enabled(self, account_id: uuid.UUID) -> bool:
        setting = await self._session.get(ProtectionSetting, account_id)
        return setting.enabled if setting is not None else True

    async def set_enabled(self, account_id: uuid.UUID, enabled: bool) -> None:
        setting = await self._session.get(ProtectionSetting, account_id)
        if setting is None:
            self._session.add(ProtectionSetting(account_id=account_id, enabled=enabled))
        else:
            setting.enabled, setting.updated_at = enabled, datetime.now(UTC)
        await self._session.commit()

    # Les fichiers inscrits

    async def of_content(self, content_id: uuid.UUID) -> Sequence[ProtectedMedia]:
        query = select(ProtectedMedia).where(ProtectedMedia.content_id == content_id).order_by(ProtectedMedia.position)
        return (await self._session.scalars(query)).all()

    async def recorded_contents(self, account_id: uuid.UUID) -> set[uuid.UUID]:
        query = select(ProtectedMedia.content_id).where(ProtectedMedia.account_id == account_id).distinct()
        return set(await self._session.scalars(query))

    async def of_account(self, account_id: uuid.UUID) -> Sequence[ProtectedMedia]:
        """Ses fichiers inscrits, la dernière œuvre d'abord."""
        query = (
            select(ProtectedMedia)
            .where(ProtectedMedia.account_id == account_id)
            .order_by(ProtectedMedia.created_at.desc(), ProtectedMedia.position)
        )
        return (await self._session.scalars(query)).all()

    async def counts(self, account_id: uuid.UUID) -> dict[str, int]:
        """Le nombre d'œuvres par état : une œuvre est « registered » quand tous ses fichiers le sont."""
        query = (
            select(ProtectedMedia.content_id, func.min(ProtectedMedia.state))
            .where(ProtectedMedia.account_id == account_id)
            .group_by(ProtectedMedia.content_id)
        )
        counts = {"registered": 0, "pending": 0}
        for _, state in (await self._session.execute(query)).all():
            # « pending » < « registered » : le moins avancé des fichiers donne l'état de l'œuvre.
            counts[state] += 1
        return counts

    async def with_digest(self, sha256: str) -> Sequence[ProtectedMedia]:
        query = select(ProtectedMedia).where(ProtectedMedia.sha256 == sha256).order_by(ProtectedMedia.created_at)
        return (await self._session.scalars(query)).all()

    async def pending(self, limit: int) -> Sequence[ProtectedMedia]:
        query = (
            select(ProtectedMedia)
            .where(ProtectedMedia.state == "pending")
            .order_by(ProtectedMedia.attempts, ProtectedMedia.created_at)
            .limit(limit)
        )
        return (await self._session.scalars(query)).all()

    async def add(self, rows: Sequence[ProtectedMedia]) -> None:
        self._session.add_all(rows)
        await self._session.commit()

    async def save(self) -> None:
        await self._session.commit()

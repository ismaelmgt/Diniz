import uuid
from collections.abc import Collection, Sequence
from datetime import datetime

from sqlalchemy import delete, func, select, update
from sqlalchemy.ext.asyncio import AsyncSession

from app.modules.notifications.models import Notification, NotificationSetting, WeeklyMailRun


class NotificationRepository:
    def __init__(self, session: AsyncSession) -> None:
        self._session = session

    async def add(self, notification: Notification) -> None:
        self._session.add(notification)
        await self._session.commit()

    async def recent_for_content(
        self, recipient_id: uuid.UUID, kind: str, content_id: uuid.UUID, since: datetime
    ) -> Notification | None:
        return await self._session.scalar(
            select(Notification)
            .where(
                Notification.recipient_id == recipient_id,
                Notification.kind == kind,
                Notification.content_id == content_id,
                Notification.created_at >= since,
            )
            .order_by(Notification.created_at.desc())
            .limit(1)
        )

    async def exists_since(self, recipient_id: uuid.UUID, kind: str, since: datetime) -> bool:
        found = await self._session.scalar(
            select(Notification.id).where(
                Notification.recipient_id == recipient_id, Notification.kind == kind, Notification.created_at >= since
            )
        )
        return found is not None

    async def latest(self, recipient_id: uuid.UUID, limit: int) -> Sequence[Notification]:
        rows = await self._session.scalars(
            select(Notification)
            .where(Notification.recipient_id == recipient_id)
            .order_by(Notification.created_at.desc())
            .limit(limit)
        )
        return rows.all()

    async def has_unread(self, recipient_id: uuid.UUID) -> bool:
        found = await self._session.scalar(
            select(Notification.id).where(Notification.recipient_id == recipient_id, Notification.read.is_(False))
        )
        return found is not None

    async def count_unread(self, recipient_id: uuid.UUID, kinds: Collection[str]) -> int:
        found = await self._session.scalar(
            select(func.count(Notification.id)).where(
                Notification.recipient_id == recipient_id,
                Notification.read.is_(False),
                Notification.kind.in_(list(kinds)),
            )
        )
        return int(found or 0)

    async def unread_since(
        self, recipient_id: uuid.UUID, kinds: Collection[str], since: datetime
    ) -> Sequence[Notification]:
        rows = await self._session.scalars(
            select(Notification)
            .where(
                Notification.recipient_id == recipient_id,
                Notification.read.is_(False),
                Notification.kind.in_(list(kinds)),
                Notification.created_at > since,
            )
            .order_by(Notification.created_at.desc())
        )
        return rows.all()

    async def remove_one(self, recipient_id: uuid.UUID, notification_id: uuid.UUID) -> Notification | None:
        """Efface une ligne de l'activité de ce compte ; la rend (pour savoir si elle était lue), ou None."""
        found = await self._session.scalar(
            select(Notification).where(Notification.id == notification_id, Notification.recipient_id == recipient_id)
        )
        if found is not None:
            await self._session.delete(found)
            await self._session.commit()
        return found

    async def remove(self, recipient_id: uuid.UUID, kind: str, actor_ids: str) -> None:
        await self._session.execute(
            delete(Notification).where(
                Notification.recipient_id == recipient_id,
                Notification.kind == kind,
                Notification.actor_ids == actor_ids,
            )
        )
        await self._session.commit()

    async def mark_read(self, recipient_id: uuid.UUID, kinds: Collection[str] | None = None) -> None:
        """Tout lu, ou seulement ces types."""
        query = update(Notification).where(Notification.recipient_id == recipient_id)
        if kinds is not None:
            query = query.where(Notification.kind.in_(list(kinds)))
        await self._session.execute(query.values(read=True))
        await self._session.commit()

    async def settings(self, account_id: uuid.UUID) -> dict[str, bool]:
        rows = await self._session.scalars(
            select(NotificationSetting).where(NotificationSetting.account_id == account_id)
        )
        return {s.kind: s.enabled for s in rows}

    async def start_weekly_run(self, week: str, at: datetime) -> bool:
        """Note la semaine du résumé ; `False` si elle l'était déjà (le résumé est déjà parti)."""
        if await self._session.get(WeeklyMailRun, week) is not None:
            return False
        self._session.add(WeeklyMailRun(week=week, sent_at=at))
        await self._session.commit()
        return True

    async def opted_in(self, kind: str, account_ids: Sequence[uuid.UUID]) -> set[uuid.UUID]:
        if not account_ids:
            return set()
        rows = await self._session.scalars(
            select(NotificationSetting.account_id).where(
                NotificationSetting.kind == kind,
                NotificationSetting.enabled.is_(True),
                NotificationSetting.account_id.in_(account_ids),
            )
        )
        return set(rows)

    async def set(self, account_id: uuid.UUID, values: dict[str, bool]) -> None:
        current = {
            s.kind: s
            for s in await self._session.scalars(
                select(NotificationSetting).where(NotificationSetting.account_id == account_id)
            )
        }
        for kind, enabled in values.items():
            if kind in current:
                current[kind].enabled = enabled
            else:
                self._session.add(NotificationSetting(account_id=account_id, kind=kind, enabled=enabled))
        await self._session.commit()

    async def touch(self, notification: Notification) -> None:
        await self._session.commit()

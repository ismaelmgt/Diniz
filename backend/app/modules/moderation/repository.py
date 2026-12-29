import uuid
from collections.abc import Sequence
from datetime import datetime

from sqlalchemy import func, select
from sqlalchemy.ext.asyncio import AsyncSession

from app.modules.moderation.models import Appeal, Check, Decision, Notice


class DecisionRepository:
    def __init__(self, session: AsyncSession) -> None:
        self._session = session

    async def add(self, decision: Decision) -> Decision:
        self._session.add(decision)
        await self._session.commit()
        await self._session.refresh(decision)
        return decision

    async def for_target(self, kind: str, target: str) -> Sequence[Decision]:
        rows = await self._session.scalars(
            select(Decision)
            .where(Decision.target_kind == kind, Decision.target == target)
            .order_by(Decision.created_at.desc())
        )
        return rows.all()

    async def get(self, decision_id: uuid.UUID) -> Decision | None:
        return await self._session.get(Decision, decision_id)

    async def add_notices(self, decision_id: uuid.UUID, recipients: dict[uuid.UUID, str]) -> None:
        for account_id, role in recipients.items():
            self._session.add(Notice(decision_id=decision_id, account_id=account_id, role=role))
        await self._session.commit()

    async def notice_role(self, decision_id: uuid.UUID, account_id: uuid.UUID) -> str | None:
        found = await self._session.get(Notice, (decision_id, account_id))
        return found.role if found else None

    async def later_than(self, decision: Decision) -> bool:
        """Une décision plus récente porte-t-elle sur la même cible ?"""
        found = await self._session.scalar(
            select(Decision.id)
            .where(
                Decision.target_kind == decision.target_kind,
                Decision.target == decision.target,
                Decision.created_at > decision.created_at,
            )
            .limit(1)
        )
        return found is not None

    async def appeal(self, decision_id: uuid.UUID) -> Appeal | None:
        return await self._session.get(Appeal, decision_id)

    async def add_appeal(self, appeal: Appeal) -> Appeal:
        self._session.add(appeal)
        await self._session.commit()
        await self._session.refresh(appeal)
        return appeal

    async def open_appeals(self, limit: int) -> Sequence[Appeal]:
        rows = await self._session.scalars(
            select(Appeal).where(Appeal.outcome.is_(None)).order_by(Appeal.created_at).limit(limit)
        )
        return rows.all()

    async def has_open_appeal(self, kind: str, targets: list[str]) -> bool:
        """Un recours encore ouvert contre une décision qui vise cette cible."""
        found = await self._session.scalar(
            select(Appeal.decision_id)
            .join(Decision, Decision.id == Appeal.decision_id)
            .where(Decision.target_kind == kind, Decision.target.in_(targets), Appeal.outcome.is_(None))
            .limit(1)
        )
        return found is not None

    async def save(self, appeal: Appeal) -> Appeal:
        await self._session.commit()
        await self._session.refresh(appeal)
        return appeal

    async def in_period(self, since: datetime, until: datetime) -> Sequence[Decision]:
        rows = await self._session.scalars(
            select(Decision)
            .where(Decision.created_at >= since, Decision.created_at < until)
            .order_by(Decision.created_at)
        )
        return rows.all()

    async def appeals_touching(self, since: datetime, until: datetime) -> Sequence[Appeal]:
        """Recours déposés pendant la période, ou tranchés pendant la période."""
        filed = (Appeal.created_at >= since) & (Appeal.created_at < until)
        settled = (Appeal.decided_at >= since) & (Appeal.decided_at < until)
        rows = await self._session.scalars(select(Appeal).where(filed | settled))
        return rows.all()

    async def recent(self, limit: int) -> Sequence[Decision]:
        """Les dernières décisions, la plus récente d'abord (le journal de l'équipe)."""
        rows = await self._session.scalars(select(Decision).order_by(Decision.created_at.desc()).limit(limit))
        return rows.all()

    async def count_by(self, moderator_id: uuid.UUID, actions: Sequence[str], since: datetime) -> int:
        """Les décisions humaines d'un membre de l'équipe, de ces sortes, depuis `since` (les garde-fous)."""
        total = await self._session.scalar(
            select(func.count(Decision.id)).where(
                Decision.moderator_id == moderator_id,
                Decision.automated.is_(False),
                Decision.action.in_(list(actions)),
                Decision.created_at >= since,
            )
        )
        return int(total or 0)

    async def last_suspension(self, account_id: uuid.UUID) -> Decision | None:
        """La dernière suspension dont ce compte a été prévenu comme auteur (sur son compte ou pour un message)."""
        return await self._session.scalar(
            select(Decision)
            .join(Notice, Notice.decision_id == Decision.id)
            .where(Notice.account_id == account_id, Notice.role == "author", Decision.action == "suspend")
            .order_by(Decision.created_at.desc())
            .limit(1)
        )

    async def checked(self, decision_ids: list[uuid.UUID]) -> set[uuid.UUID]:
        if not decision_ids:
            return set()
        rows = await self._session.scalars(select(Check.decision_id).where(Check.decision_id.in_(decision_ids)))
        return set(rows.all())

    async def add_check(self, decision_id: uuid.UUID, moderator_id: uuid.UUID) -> None:
        if await self._session.get(Check, decision_id) is None:
            self._session.add(Check(decision_id=decision_id, moderator_id=moderator_id))
            await self._session.commit()

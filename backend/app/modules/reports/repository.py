import uuid
from collections.abc import Sequence
from datetime import datetime

from sqlalchemy import select, update
from sqlalchemy.ext.asyncio import AsyncSession

from app.modules.reports.models import Report


class ReportRepository:
    def __init__(self, session: AsyncSession) -> None:
        self._session = session

    async def add(self, report: Report) -> Report:
        self._session.add(report)
        await self._session.commit()
        await self._session.refresh(report)
        return report

    async def by_reporter(self, reporter_id: uuid.UUID) -> Sequence[Report]:
        rows = await self._session.scalars(
            select(Report).where(Report.reporter_id == reporter_id).order_by(Report.created_at.desc())
        )
        return rows.all()

    async def open_reports(self) -> Sequence[Report]:
        """Signalements d'œuvres, de sons, de comptes et de messages pas encore tranchés (les problèmes de l'app vont
        ailleurs : voir `open_problems`)."""
        rows = await self._session.scalars(
            select(Report)
            .where(Report.status != "reviewed", Report.kind.in_(("work", "account", "sound", "message")))
            .order_by(Report.created_at)
        )
        return rows.all()

    async def open_problems(self) -> Sequence[Report]:
        """Les problèmes de l'app (bugs) signalés et pas encore vus, le plus ancien d'abord."""
        rows = await self._session.scalars(
            select(Report).where(Report.status != "reviewed", Report.kind == "problem").order_by(Report.created_at)
        )
        return rows.all()

    async def close_problem(self, report_id: uuid.UUID) -> bool:
        """Marquer un problème comme vu ; faux s'il n'existe pas (ou n'est pas un problème)."""
        result = await self._session.execute(
            update(Report).where(Report.id == report_id, Report.kind == "problem").values(status="reviewed")
        )
        await self._session.commit()
        return bool(result.rowcount)  # type: ignore[attr-defined]

    async def in_period(self, since: datetime, until: datetime) -> Sequence[Report]:
        """Signalements d'œuvres, de sons et de comptes reçus pendant une période (rapport de transparence)."""
        rows = await self._session.scalars(
            select(Report)
            .where(Report.kind.in_(("work", "account", "sound")), Report.created_at >= since, Report.created_at < until)
            .order_by(Report.created_at)
        )
        return rows.all()

    async def for_target(self, kind: str, target: str) -> Sequence[Report]:
        rows = await self._session.scalars(
            select(Report).where(Report.kind == kind, Report.target == target).order_by(Report.created_at)
        )
        return rows.all()

    async def set_status(self, kind: str, target: str, status: str, *, only_open: bool = True) -> int:
        query = update(Report).where(Report.kind == kind, Report.target == target)
        if only_open:
            query = query.where(Report.status != "reviewed")
        result = await self._session.execute(query.values(status=status))
        await self._session.commit()
        return int(result.rowcount or 0)  # type: ignore[attr-defined]

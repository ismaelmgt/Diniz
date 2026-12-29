import uuid
from datetime import datetime

from sqlalchemy.ext.asyncio import AsyncSession

from app.core.config import Settings
from app.core.errors import NotFoundError, RuleViolationError
from app.modules.content.service import ContentService
from app.modules.identity.schemas import AccountOut
from app.modules.identity.service import IdentityService
from app.modules.reports.models import Report
from app.modules.reports.repository import ReportRepository
from app.modules.reports.schemas import ReportIn, ReportKind, ReportOut, ReportReason, ReportRecord, ReportStatus
from app.modules.sounds.repository import SoundRepository


class ReportService:
    """Signalements : on vérifie la cible, on garde une étiquette lisible pour l'historique de l'auteur."""

    def __init__(
        self,
        reports: ReportRepository,
        contents: ContentService,
        identity: IdentityService,
        sounds: SoundRepository | None = None,
    ) -> None:
        self._reports = reports
        self._contents = contents
        self._identity = identity
        self._sounds = sounds

    @classmethod
    def for_session(cls, session: AsyncSession, settings: Settings) -> "ReportService":
        return cls(
            ReportRepository(session),
            ContentService.for_session(session, settings),
            IdentityService.for_session(session),
            SoundRepository(session),
        )

    async def has_open(self, reporter_id: uuid.UUID) -> bool:
        """Vrai si ce compte a un signalement encore dans la file de l'équipe (reçu ou en cours d'examen). Sa ligne
        attend qu'il soit traité : la file compte les signaleurs vérifiés un par un, ce que le compte technique
        « Compte supprimé », qui en réunit plusieurs, fausserait."""
        queued = {ReportKind.WORK.value, ReportKind.ACCOUNT.value, ReportKind.SOUND.value}
        return any(
            r.status != ReportStatus.REVIEWED.value and r.kind in queued
            for r in await self._reports.by_reporter(reporter_id)
        )

    async def report(self, me: AccountOut, data: ReportIn) -> ReportOut:
        target, label = "", "Problème dans l'app"
        if data.kind is ReportKind.WORK:
            try:
                content = await self._contents.get(uuid.UUID(data.target))
            except ValueError as error:
                raise NotFoundError("Cette œuvre n'existe pas.") from error
            target = str(content.id)
            first_line = content.title.strip().split("\n")[0]
            label = (first_line[:60] + "…") if len(first_line) > 60 else (first_line or "Œuvre sans texte")
        elif data.kind is ReportKind.ACCOUNT:
            account = await self._identity.get_by_handle(data.target.strip().lower().removeprefix("@"))
            if account.id == me.id:
                raise RuleViolationError("Tu ne peux pas te signaler toi-même.")
            target, label = account.handle, f"@{account.handle}"
        elif data.kind is ReportKind.SOUND:
            try:
                sound = await self._sounds.get(uuid.UUID(data.target)) if self._sounds else None
            except ValueError:
                sound = None
            if sound is None or self._sounds is None:
                raise NotFoundError("Ce son n'existe pas.")
            if sound.author_id == me.id:
                raise RuleViolationError("Tu ne peux pas signaler ton propre son.")
            target, label = str(sound.id), f"♪ {sound.name}"[:80]
            if data.reason is ReportReason.RIGHTS:
                # Un son qui n'est pas à celui qui l'a posté : coupé sur toutes les œuvres le temps de l'examen.
                await self._sounds.set_moderation(sound.id, "masked")
        elif data.kind is ReportKind.MESSAGE:
            raise RuleViolationError("Un message se signale depuis sa conversation.")
        elif not data.details.strip():
            raise RuleViolationError("Décris le problème en quelques mots.")
        report = await self._reports.add(
            Report(
                reporter_id=me.id,
                kind=data.kind.value,
                target=target,
                target_label=label,
                reason=data.reason.value,
                details=data.details.strip(),
            )
        )
        return self._out(report)

    async def record(
        self, me: AccountOut, kind: ReportKind, target: str, label: str, reason: ReportReason, details: str
    ) -> ReportOut:
        """Un signalement déjà vérifié par le module qui le reçoit (un message : seule sa conversation le connaît)."""
        report = await self._reports.add(
            Report(
                reporter_id=me.id,
                kind=kind.value,
                target=target,
                target_label=label,
                reason=reason.value,
                details=details.strip(),
            )
        )
        return self._out(report)

    async def mine(self, me: AccountOut) -> list[ReportOut]:
        return [self._out(r) for r in await self._reports.by_reporter(me.id)]

    # ─── Lecture par l'équipe de modération ───

    async def open_reports(self) -> list[ReportRecord]:
        return [self._record(r) for r in await self._reports.open_reports()]

    async def open_problems(self) -> list[ReportRecord]:
        return [self._record(r) for r in await self._reports.open_problems()]

    async def close_problem(self, report_id: uuid.UUID) -> bool:
        return await self._reports.close_problem(report_id)

    async def in_period(self, since: datetime, until: datetime) -> list[ReportRecord]:
        return [self._record(r) for r in await self._reports.in_period(since, until)]

    async def for_target(self, kind: ReportKind, target: str) -> list[ReportRecord]:
        return [self._record(r) for r in await self._reports.for_target(kind.value, target)]

    async def set_status(self, kind: ReportKind, target: str, status: ReportStatus) -> int:
        """Change le statut des signalements encore ouverts sur cette cible ; renvoie combien."""
        return await self._reports.set_status(kind.value, target, status.value)

    @staticmethod
    def _record(report: Report) -> ReportRecord:
        return ReportRecord(
            id=report.id,
            reporter_id=report.reporter_id,
            kind=ReportKind(report.kind),
            target=report.target,
            target_label=report.target_label,
            reason=ReportReason(report.reason),
            details=report.details,
            status=ReportStatus(report.status),
            created_at=report.created_at,
        )

    @staticmethod
    def _out(report: Report) -> ReportOut:
        return ReportOut(
            id=report.id,
            kind=ReportKind(report.kind),
            target_label=report.target_label,
            reason=ReportReason(report.reason),
            status=ReportStatus(report.status),
            created_at=report.created_at,
        )

"""Modération : la file des dossiers et les décisions motivées. Toujours un humain qui décide.

Ce module ne touche à aucune table d'un autre : il passe par leurs services (œuvres, identité, signalements).
"""

import uuid
from datetime import UTC, datetime, timedelta

from sqlalchemy.ext.asyncio import AsyncSession

from app.core.config import Settings
from app.core.errors import NotFoundError, RuleViolationError
from app.core.i18n import tr
from app.modules.content.schemas import ModerationState
from app.modules.content.service import ContentService
from app.modules.identity.schemas import AccountOut
from app.modules.identity.service import IdentityService
from app.modules.messages.repository import MessageRepository
from app.modules.moderation import rules
from app.modules.moderation.models import Appeal, Decision
from app.modules.moderation.repository import DecisionRepository
from app.modules.moderation.schemas import (
    AppealCaseOut,
    AppealIn,
    AppealOut,
    AppealOutcome,
    AppealSettleIn,
    AppealStats,
    CaseDetailOut,
    CaseOut,
    ContactOut,
    DecisionIn,
    DecisionOut,
    DecisionStats,
    JournalOut,
    ModerationAction,
    NoticeOut,
    NoticeRole,
    NoticeStats,
    ProblemOut,
    SuspendedOut,
    TargetKind,
    TemplatesOut,
    TransparencyOut,
)
from app.modules.moderation.templates import templates_out
from app.modules.notifications.service import NotificationService
from app.modules.reports.schemas import ReportKind, ReportReason, ReportRecord, ReportStatus
from app.modules.reports.service import ReportService
from app.modules.sounds.models import Sound
from app.modules.sounds.repository import SoundRepository


def _now() -> datetime:
    return datetime.now(UTC)


class ModerationService:
    def __init__(
        self,
        decisions: DecisionRepository,
        reports: ReportService,
        contents: ContentService,
        identity: IdentityService,
        notifications: NotificationService,
        sounds: SoundRepository | None = None,
        messages: MessageRepository | None = None,
        settings: Settings | None = None,
    ) -> None:
        self._settings = settings
        self._sounds = sounds
        self._messages = messages
        self._decisions = decisions
        self._reports = reports
        self._contents = contents
        self._identity = identity
        self._notifications = notifications

    @classmethod
    def for_session(cls, session: AsyncSession, settings: Settings) -> "ModerationService":
        return cls(
            DecisionRepository(session),
            ReportService.for_session(session, settings),
            ContentService.for_session(session, settings),
            IdentityService.for_session(session),
            NotificationService.for_session(session),
            SoundRepository(session),
            MessageRepository(session),
            settings,
        )

    # ─── La file ───

    async def queue(self, limit: int = 50) -> list[CaseOut]:
        """Les dossiers ouverts, le plus urgent d'abord (voir rules.priority_key)."""
        groups: dict[tuple[str, str], list[ReportRecord]] = {}
        for r in await self._reports.open_reports():
            groups.setdefault((r.kind.value, r.target), []).append(r)
        verified: dict[uuid.UUID, bool] = {}
        cases: list[tuple[tuple[int, int, datetime], CaseOut]] = []
        for (kind, target), reports in groups.items():
            for r in reports:
                if r.reporter_id not in verified:
                    try:
                        verified[r.reporter_id] = (await self._identity.get_account(r.reporter_id)).verified
                    except NotFoundError:
                        verified[r.reporter_id] = False
            signals = [
                rules.Signal(r.reason.value, r.reporter_id, verified[r.reporter_id], r.created_at) for r in reports
            ]
            reasons = sorted({r.reason for r in reports}, key=lambda x: -rules.SEVERITY.get(x.value, 1))
            case = CaseOut(
                target_kind=TargetKind(kind),
                target=target,
                target_label=reports[-1].target_label,
                reasons=reasons,
                severity=rules.severity(signals),
                reports=len(reports),
                verified_reporters=rules.verified_reporters(signals),
                in_review=any(r.status is ReportStatus.IN_REVIEW for r in reports),
                oldest_at=min(r.created_at for r in reports),
            )
            cases.append((rules.priority_key(signals), case))
        cases.sort(key=lambda c: c[0])
        return [c for _, c in cases[:limit]]

    async def claim(self, kind: TargetKind, target: str) -> int:
        """Prendre un dossier : ses signalements passent « en cours »."""
        return await self._reports.set_status(ReportKind(kind.value), target, ReportStatus.IN_REVIEW)

    # ─── Un dossier ───

    async def case(self, kind: TargetKind, target: str) -> CaseDetailOut:
        reports = await self._reports.for_target(ReportKind(kind.value), target)
        decisions = [self._out(d) for d in await self._decisions.for_target(kind.value, target)]
        label, work, state, account, message_text = "", None, None, None, None
        if kind is TargetKind.SOUND:
            sound = await self._sound(target)
            work, state = await self._contents.for_moderation(sound.content_id)
            account = await self._identity.get_account(sound.author_id)
            label = f"♪ {sound.name}"
        elif kind is TargetKind.WORK:
            work, state = await self._contents.for_moderation(self._work_id(target))
            account = await self._identity.get_account(work.creator_id)
            label = work.title.strip().split("\n")[0][:60] or "Œuvre sans texte"
        elif kind is TargetKind.MESSAGE:
            text, author_id = await self._message(target, reports)
            account = await self._identity.get_account(author_id)
            label = reports[-1].target_label if reports else f"@{account.handle}"
            message_text = text
        else:
            account = await self._identity.get_by_handle(target)
            label = f"@{account.handle}"
        return CaseDetailOut(
            target_kind=kind,
            target=target,
            target_label=label,
            work=work,
            work_state=state,
            account=account,
            suspended_until=await self._identity.suspended_until(account.id),
            message_text=message_text,
            reports=reports,
            decisions=decisions,
        )

    # ─── Décider ───

    async def decide(self, moderator: AccountOut, data: DecisionIn) -> DecisionOut:
        refusal = rules.check_decision(
            data.target_kind.value, data.action.value, days=data.days, rule=data.rule, statement=data.statement
        )
        if refusal:
            raise RuleViolationError(refusal)
        await self._within_daily_limits(moderator, data.action)
        target, label = data.target.strip(), ""
        if data.target_kind is TargetKind.SOUND:
            sound = await self._sound(target)
            if sound.author_id == moderator.id:
                raise RuleViolationError("Tu ne peux pas trancher sur ton propre son.")
            label = f"♪ {sound.name}"
            author_id, content_id = sound.author_id, sound.content_id
            # Masquer ou retirer le coupe ; le rendre, ou classer sans suite, le remet sur ses œuvres.
            cut = {ModerationAction.MASK: "masked", ModerationAction.REMOVE: "removed"}.get(data.action)
            if cut is not None or data.action in (ModerationAction.RESTORE, ModerationAction.DISMISS):
                assert self._sounds is not None
                await self._sounds.set_moderation(sound.id, cut)
        elif data.target_kind is TargetKind.WORK:
            work, _ = await self._contents.for_moderation(self._work_id(target))
            if work.creator_id == moderator.id:
                raise RuleViolationError("Tu ne peux pas trancher sur ta propre œuvre.")
            label = work.title.strip().split("\n")[0][:60] or "Œuvre sans texte"
            author_id, content_id = work.creator_id, work.id
            state = {
                ModerationAction.MASK: ModerationState.MASKED,
                ModerationAction.REMOVE: ModerationState.REMOVED,
            }.get(data.action)
            if state is not None:
                await self._contents.set_moderation(work.id, state)
            elif data.action is ModerationAction.BLUR:
                await self._contents.set_warning(work.id, "sensible")
            elif data.action is ModerationAction.RESTORE:
                await self._contents.set_moderation(work.id, None)
                await self._contents.set_warning(work.id, None)
        elif data.target_kind is TargetKind.MESSAGE:
            # Un message : le retirer (il ne paraît plus dans sa conversation), ou viser son auteur.
            reports = await self._reports.for_target(ReportKind.MESSAGE, target)
            _, author_id = await self._message(target, reports)
            if author_id == moderator.id:
                raise RuleViolationError("Tu ne peux pas trancher sur ton propre message.")
            label = reports[-1].target_label if reports else ""
            content_id = None
            if data.action is ModerationAction.REMOVE:
                assert self._messages is not None
                if not await self._messages.withdraw(uuid.UUID(target)):
                    raise NotFoundError("Ce message n'existe plus.")
            elif data.action is ModerationAction.SUSPEND:
                await self._identity.suspend(author_id, _now() + timedelta(days=data.days or 0))
        else:
            target = target.lower().removeprefix("@")
            account = await self._identity.get_by_handle(target)
            if account.id == moderator.id:
                raise RuleViolationError("Tu ne peux pas trancher sur ton propre compte.")
            label = f"@{account.handle}"
            author_id, content_id = account.id, None
            if data.action is ModerationAction.SUSPEND:
                await self._identity.suspend(account.id, _now() + timedelta(days=data.days or 0))
            elif data.action is ModerationAction.RESTORE:
                await self._identity.suspend(account.id, None)
        # Masquer, c'est examiner : les signalements restent en cours. Le reste les tranche.
        status = ReportStatus.IN_REVIEW if data.action is ModerationAction.MASK else ReportStatus.REVIEWED
        kind = ReportKind(data.target_kind.value)
        reporters = [
            r.reporter_id for r in await self._reports.for_target(kind, target) if r.status is not ReportStatus.REVIEWED
        ]
        count = await self._reports.set_status(kind, target, status)
        decision = await self._decisions.add(
            Decision(
                target_kind=data.target_kind.value,
                target=target,
                target_label=label,
                action=data.action.value,
                reason=data.reason.value,
                rule=data.rule.strip(),
                statement=data.statement.strip(),
                days=data.days,
                moderator_id=moderator.id,
                automated=False,
                report_count=count,
            )
        )
        await self._notify(decision, author_id, content_id, reporters if status is ReportStatus.REVIEWED else [])
        return self._out(decision)

    async def _within_daily_limits(self, moderator: AccountOut, action: ModerationAction) -> None:
        """Garde-fou contre les fausses manipulations : sur 24 h glissantes, un membre de l'équipe ne suspend pas plus
        de `moderation_suspensions_per_day` comptes, ni ne retire plus de `moderation_removals_per_day` œuvres ou sons.
        Au-delà : refus, et la décision attend le lendemain (ou un autre membre de l'équipe)."""
        if self._settings is None:
            return
        since = _now() - timedelta(hours=24)
        if action is ModerationAction.SUSPEND:
            limit = self._settings.moderation_suspensions_per_day
            if await self._decisions.count_by(moderator.id, [ModerationAction.SUSPEND.value], since) >= limit:
                raise RuleViolationError(
                    f"Garde-fou : tu as déjà suspendu {limit} comptes ces dernières 24 heures. Réessaie demain."
                )
        elif action is ModerationAction.REMOVE:
            limit = self._settings.moderation_removals_per_day
            if await self._decisions.count_by(moderator.id, [ModerationAction.REMOVE.value], since) >= limit:
                raise RuleViolationError(
                    f"Garde-fou : tu as déjà retiré {limit} contenus ces dernières 24 heures. Réessaie demain."
                )

    async def automatic(
        self,
        *,
        content_id: uuid.UUID,
        action: ModerationAction,
        reason: ReportReason,
        rule: str,
        statement: str,
        warning: str = "",
        suspend_days: int | None = None,
    ) -> DecisionOut:
        """Une décision de l'examen automatique : aucune personne ne la prend (Diniz n'a pas d'équipe pour vérifier
        chaque publication). Elle s'applique tout de suite, motivée et marquée « automatique » ; l'auteur est prévenu
        et peut la contester : une personne examine alors son recours (DSA, art. 20, §6)."""
        work, _ = await self._contents.for_moderation(content_id)
        label = work.title.strip().split("\n")[0][:60] or "Œuvre sans texte"
        if action is ModerationAction.BLUR:
            await self._contents.set_warning(work.id, warning or "sensible")
        elif action is ModerationAction.REMOVE:
            await self._contents.set_moderation(work.id, ModerationState.REMOVED)
        elif action is ModerationAction.MASK:
            await self._contents.set_moderation(work.id, ModerationState.MASKED)
        system = await self._identity.system_account_id()
        decision = await self._decisions.add(
            Decision(
                target_kind=TargetKind.WORK.value,
                target=str(work.id),
                target_label=label,
                action=action.value,
                reason=reason.value,
                rule=rule,
                statement=statement,
                days=None,
                moderator_id=system,
                automated=True,
                report_count=0,
            )
        )
        await self._notify(decision, work.creator_id, work.id, [])
        if suspend_days:
            # Contenu illégal : le compte est suspendu à titre conservatoire, par une décision à part.
            author = await self._identity.get_account(work.creator_id)
            await self._identity.suspend(author.id, _now() + timedelta(days=suspend_days))
            suspension = await self._decisions.add(
                Decision(
                    target_kind=TargetKind.ACCOUNT.value,
                    target=author.handle,
                    target_label=f"@{author.handle}",
                    action=ModerationAction.SUSPEND.value,
                    reason=reason.value,
                    rule=rule,
                    statement=statement,
                    days=suspend_days,
                    moderator_id=system,
                    automated=True,
                    report_count=0,
                )
            )
            await self._notify(suspension, author.id, None, [])
        return self._out(decision)

    async def _notify(
        self, decision: Decision, author_id: uuid.UUID, content_id: uuid.UUID | None, reporters: list[uuid.UUID]
    ) -> None:
        """L'auteur apprend toute décision qui le touche (pas un classement sans suite) ; les signaleurs, la suite
        donnée quand le dossier est tranché. Un masquage provisoire ne prévient que l'auteur."""
        recipients: dict[uuid.UUID, str] = {r: NoticeRole.REPORTER.value for r in reporters if r != author_id}
        if decision.action != ModerationAction.DISMISS.value:
            recipients[author_id] = NoticeRole.AUTHOR.value
        await self._decisions.add_notices(decision.id, recipients)
        if author_id in recipients:
            await self._notifications.moderation_decision(author_id, decision.id, decision.target_label, content_id)
        others = [r for r, role in recipients.items() if role == NoticeRole.REPORTER.value]
        if others:
            await self._notifications.report_outcome(others, decision.id, decision.target_label)

    # ─── Ce que lit un compte prévenu ───

    async def notice(self, me: AccountOut, decision_id: uuid.UUID) -> NoticeOut:
        role = await self._decisions.notice_role(decision_id, me.id)
        decision = await self._decisions.get(decision_id)
        if role is None or decision is None:
            raise NotFoundError("Cette décision n'existe pas.")
        author = role == NoticeRole.AUTHOR.value
        action = ModerationAction(decision.action)
        contestable = author and action.value in rules.CONTESTABLE
        appeal = await self._decisions.appeal(decision.id) if author else None
        return NoticeOut(
            decision_id=decision.id,
            role=NoticeRole(role),
            target_kind=TargetKind(decision.target_kind),
            target_label=decision.target_label,
            action=action,
            reason=ReportReason(decision.reason),
            rule=tr(decision.rule) if author else "",
            statement=tr(decision.statement) if author else "",
            days=decision.days or 0,
            automated=decision.automated,
            created_at=decision.created_at,
            contestable=contestable
            and appeal is None
            and _now() <= decision.created_at + rules.APPEAL_WINDOW
            and not await self._decisions.later_than(decision),
            appeal_until=decision.created_at + rules.APPEAL_WINDOW,
            appeals=[self._appeal_out(appeal, read=True)] if appeal else [],
        )

    # ─── Le recours (DSA, art. 20) ───

    async def appeal(self, me: AccountOut, decision_id: uuid.UUID, data: AppealIn) -> AppealOut:
        """L'auteur conteste une décision qui le touche. Ouvert même à un compte suspendu : c'est sa seule voie."""
        decision = await self._decisions.get(decision_id)
        if decision is None or await self._decisions.notice_role(decision_id, me.id) != NoticeRole.AUTHOR.value:
            raise NotFoundError("Cette décision n'existe pas.")
        if await self._decisions.appeal(decision_id) is not None:
            raise RuleViolationError("Tu as déjà contesté cette décision.")
        refusal = rules.check_appeal(
            decision.action,
            decided_at=decision.created_at,
            now=_now(),
            superseded=await self._decisions.later_than(decision),
            statement=data.statement,
        )
        if refusal:
            raise RuleViolationError(refusal)
        appeal = await self._decisions.add_appeal(
            Appeal(decision_id=decision_id, account_id=me.id, statement=data.statement.strip())
        )
        return self._appeal_out(appeal)

    async def appeals(self, moderator: AccountOut, limit: int = 50) -> list[AppealCaseOut]:
        """Les recours en examen, le plus ancien d'abord."""
        return [await self._appeal_case(moderator, a) for a in await self._decisions.open_appeals(limit)]

    async def appeal_case(self, moderator: AccountOut, decision_id: uuid.UUID) -> AppealCaseOut:
        appeal = await self._decisions.appeal(decision_id)
        if appeal is None:
            raise NotFoundError("Ce recours n'existe pas.")
        return await self._appeal_case(moderator, appeal)

    async def settle(self, moderator: AccountOut, decision_id: uuid.UUID, data: AppealSettleIn) -> AppealOut:
        """Trancher un recours. S'il aboutit, la décision est levée par une nouvelle décision « rendre »."""
        appeal = await self._decisions.appeal(decision_id)
        decision = await self._decisions.get(decision_id)
        if appeal is None or decision is None:
            raise NotFoundError("Ce recours n'existe pas.")
        if appeal.outcome is not None:
            raise RuleViolationError("Ce recours est déjà tranché.")
        refusal = rules.check_settlement(
            handler=moderator.id, decider=decision.moderator_id, author=appeal.account_id, response=data.response
        )
        if refusal:
            raise RuleViolationError(refusal)
        content_id = uuid.UUID(decision.target) if decision.target_kind == TargetKind.WORK.value else None
        if data.outcome is AppealOutcome.OVERTURNED:
            appeal.reversal_id = await self._reverse(moderator, decision, data.response.strip(), appeal.account_id)
        appeal.outcome = data.outcome.value
        appeal.handler_id = moderator.id
        appeal.response = data.response.strip()
        appeal.decided_at = _now()
        appeal = await self._decisions.save(appeal)
        await self._notifications.appeal_outcome(appeal.account_id, decision.id, decision.target_label, content_id)
        return self._appeal_out(appeal)

    async def _reverse(
        self, moderator: AccountOut, decision: Decision, response: str, author_id: uuid.UUID
    ) -> uuid.UUID:
        """Défaire ce que la décision avait fait : l'œuvre est rendue (son aura dégelée), la suspension levée. Un
        avertissement n'avait rien retiré : la levée est seulement inscrite."""
        action = ModerationAction(decision.action)
        if decision.target_kind == TargetKind.WORK.value and action in (ModerationAction.MASK, ModerationAction.REMOVE):
            await self._contents.set_moderation(uuid.UUID(decision.target), None)
        elif decision.target_kind == TargetKind.WORK.value and action is ModerationAction.BLUR:
            await self._contents.set_warning(uuid.UUID(decision.target), None)
        elif decision.target_kind == TargetKind.SOUND.value and action in (
            ModerationAction.MASK,
            ModerationAction.REMOVE,
        ):
            if self._sounds is not None:
                await self._sounds.set_moderation(uuid.UUID(decision.target), None)
        elif decision.target_kind == TargetKind.MESSAGE.value and action is ModerationAction.REMOVE:
            if self._messages is not None:
                await self._messages.give_back(uuid.UUID(decision.target))
        elif action is ModerationAction.SUSPEND:
            account = await self._identity.get_by_handle(decision.target)
            await self._identity.suspend(account.id, None)
        kind = ReportKind(decision.target_kind)
        # Un masquage levé tranche les signalements restés en cours : leurs auteurs apprennent la suite.
        reporters = [
            r.reporter_id
            for r in await self._reports.for_target(kind, decision.target)
            if r.status is not ReportStatus.REVIEWED
        ]
        count = await self._reports.set_status(kind, decision.target, ReportStatus.REVIEWED)
        reversal = await self._decisions.add(
            Decision(
                target_kind=decision.target_kind,
                target=decision.target,
                target_label=decision.target_label,
                action=ModerationAction.RESTORE.value,
                reason=decision.reason,
                rule="Recours de l'auteur (DSA, art. 20)",
                statement=response,
                days=None,
                moderator_id=moderator.id,
                automated=False,
                report_count=count,
            )
        )
        told = {r: NoticeRole.REPORTER.value for r in reporters if r != author_id}
        if told:
            await self._decisions.add_notices(reversal.id, told)
            await self._notifications.report_outcome(list(told), reversal.id, reversal.target_label)
        return reversal.id

    async def _appeal_case(self, moderator: AccountOut, appeal: Appeal) -> AppealCaseOut:
        decision = await self._decisions.get(appeal.decision_id)
        if decision is None:
            raise NotFoundError("Cette décision n'existe pas.")
        return AppealCaseOut(
            appeal=self._appeal_out(appeal),
            decision=self._out(decision),
            case=await self.case(TargetKind(decision.target_kind), decision.target),
            can_settle=moderator.id not in (decision.moderator_id, appeal.account_id),
        )

    @staticmethod
    def _appeal_out(a: Appeal, *, read: bool = False) -> AppealOut:
        """`read` : lu par l'auteur, la réponse type est traduite dans sa langue (comme la motivation)."""
        return AppealOut(
            decision_id=a.decision_id,
            statement=a.statement,
            created_at=a.created_at,
            outcome=AppealOutcome(a.outcome) if a.outcome else None,
            status=a.outcome or "pending",
            response=tr(a.response) if read and a.response else a.response,
            decided_at=a.decided_at,
        )

    # ─── Transparence (DSA, art. 11, 12, 15 et 24) ───

    @staticmethod
    def contact(settings: Settings) -> ContactOut:
        return ContactOut(
            users_email=settings.contact_email,
            authorities_email=settings.authorities_contact_email,
            languages=settings.contact_languages,
            report_in_app=True,
        )

    async def under_appeal(self, content_id: uuid.UUID) -> bool:
        """Une décision sur cette œuvre est contestée, et le recours n'est pas encore tranché."""
        return await self._decisions.has_open_appeal(TargetKind.WORK.value, [str(content_id), content_id.hex])

    async def automated_since(self, since: datetime) -> list[tuple[DecisionOut, bool]]:
        """Les décisions de l'examen automatique depuis `since`, la plus récente d'abord, et pour chacune : une décision
        plus récente sur la même cible l'a-t-elle remplacée (une personne l'a corrigée) ?"""
        found = [d for d in await self._decisions.in_period(since, datetime.now(UTC)) if d.automated]
        return [(self._out(d), await self._decisions.later_than(d)) for d in reversed(found)]

    async def transparency(self, since: datetime, until: datetime) -> TransparencyOut:
        """Les comptes d'une période [since, until[. Aucun nom, aucun identifiant, aucun contenu n'en sort."""
        if until <= since:
            raise RuleViolationError("La fin de la période doit suivre son début.")
        notices = await self._reports.in_period(since, until)
        decisions = list(await self._decisions.in_period(since, until))
        delays: list[float] = []
        for d in decisions:
            if d.report_count == 0:
                continue
            reports = await self._reports.for_target(ReportKind(d.target_kind), d.target)
            earlier = [x.created_at for x in await self._decisions.for_target(d.target_kind, d.target)]
            previous = max((t for t in earlier if t < d.created_at), default=None)
            opened = rules.first_report_before([r.created_at for r in reports], d.created_at, previous)
            if opened is not None:
                delays.append((d.created_at - opened).total_seconds() / 3600)
        by_pair: dict[str, dict[str, int]] = {}
        for action in sorted({d.action for d in decisions}):
            by_pair[action] = rules.counts([d.reason for d in decisions if d.action == action])
        appeals = await self._decisions.appeals_touching(since, until)
        settled = [a for a in appeals if a.decided_at is not None and since <= a.decided_at < until]
        median_hours = rules.median(delays)
        median_days = rules.median(
            [(a.decided_at - a.created_at).total_seconds() / 86400 for a in settled if a.decided_at]
        )
        return TransparencyOut(
            since=since,
            until=until,
            generated_at=_now(),
            notices=NoticeStats(
                total=len(notices),
                by_reason=rules.counts([n.reason.value for n in notices]),
                by_kind=rules.counts([n.kind.value for n in notices]),
                reporters=len({n.reporter_id for n in notices}),
                from_trusted_flaggers=0,
            ),
            decisions=DecisionStats(
                total=len(decisions),
                by_action=rules.counts([d.action for d in decisions]),
                by_reason=rules.counts([d.reason for d in decisions]),
                by_action_and_reason=by_pair,
                on_own_initiative=sum(1 for d in decisions if d.report_count == 0),
                automated=sum(1 for d in decisions if d.automated),
                suspensions=sum(1 for d in decisions if d.action == ModerationAction.SUSPEND.value),
                median_hours_to_decision=round(median_hours, 1) if median_hours is not None else None,
            ),
            appeals=AppealStats(
                filed=sum(1 for a in appeals if since <= a.created_at < until),
                settled=len(settled),
                upheld=sum(1 for a in settled if a.outcome == AppealOutcome.UPHELD.value),
                overturned=sum(1 for a in settled if a.outcome == AppealOutcome.OVERTURNED.value),
                pending=sum(
                    1 for a in appeals if a.created_at < until and (a.decided_at is None or a.decided_at >= until)
                ),
                median_days_to_settle=round(median_days, 1) if median_days is not None else None,
            ),
            to_complete=[
                "Injonctions des autorités (art. 9 et 10) : non reçues par l'app, à compter à la main.",
                "Nombre moyen d'utilisateurs actifs par mois (art. 24, §2) : à reprendre des statistiques.",
                "Moyens humains de la modération : effectif, langues, formation (art. 15, §1, c).",
                "Litiges portés devant un organe de règlement extrajudiciaire (art. 21 et 24, §1, a).",
            ],
        )

    # ─── Ce qui sert au moniteur en plus de la file ───

    @staticmethod
    def templates() -> TemplatesOut:
        return templates_out()

    async def suspended(self) -> list[SuspendedOut]:
        """Les comptes suspendus en ce moment, avec la suspension décidée et l'état d'un recours éventuel."""
        outs = []
        for account, until in await self._identity.suspensions():
            decision = await self._decisions.last_suspension(account.id)
            appeal = await self._decisions.appeal(decision.id) if decision else None
            outs.append(
                SuspendedOut(
                    handle=account.handle,
                    display_name=account.display_name,
                    until=until,
                    decision=self._out(decision) if decision else None,
                    appeal_open=appeal is not None and appeal.outcome is None,
                )
            )
        return outs

    async def journal(self, limit: int = 50) -> list[JournalOut]:
        """Les dernières décisions, de l'équipe comme de l'examen automatique, la plus récente d'abord."""
        handles: dict[uuid.UUID, str] = {}
        outs = []
        for d in await self._decisions.recent(limit):
            if d.automated:
                handle = ""
            elif d.moderator_id in handles:
                handle = handles[d.moderator_id]
            else:
                try:
                    handle = (await self._identity.get_account(d.moderator_id)).handle
                except NotFoundError:
                    handle = ""
                handles[d.moderator_id] = handle
            outs.append(JournalOut(decision=self._out(d), moderator_handle=handle))
        return outs

    async def problems(self) -> list[ProblemOut]:
        """Les problèmes de l'app signalés par les membres et pas encore vus, le plus ancien d'abord."""
        outs = []
        for r in await self._reports.open_problems():
            try:
                handle = (await self._identity.get_account(r.reporter_id)).handle
            except NotFoundError:
                handle = ""
            outs.append(
                ProblemOut(id=r.id, reason=r.reason, details=r.details, reporter_handle=handle, created_at=r.created_at)
            )
        return outs

    async def close_problem(self, report_id: uuid.UUID) -> None:
        if not await self._reports.close_problem(report_id):
            raise NotFoundError("Ce problème n'existe pas.")

    async def check(self, moderator: AccountOut, decision_id: uuid.UUID) -> None:
        """Une personne a revu une décision de l'examen automatique et la laisse telle quelle."""
        decision = await self._decisions.get(decision_id)
        if decision is None or not decision.automated:
            raise NotFoundError("Cette décision automatique n'existe pas.")
        await self._decisions.add_check(decision_id, moderator.id)

    async def checked(self, decision_ids: list[uuid.UUID]) -> set[uuid.UUID]:
        return await self._decisions.checked(decision_ids)

    async def _message(self, target: str, reports: list[ReportRecord]) -> tuple[str, uuid.UUID]:
        """Le texte d'un message signalé et son auteur. Un message disparaît seul au bout de son délai : il reste alors
        ce qu'en garde le signalement (« @auteur : « début du texte » »), d'où l'auteur est retrouvé."""
        message = None
        if self._messages is not None:
            try:
                message = await self._messages.message(uuid.UUID(target))
            except ValueError:
                message = None
        if message is not None and message.author_id is not None:
            return message.text, message.author_id
        label = reports[-1].target_label if reports else ""
        handle = label.removeprefix("@").split(" : ", 1)[0].strip()
        if not handle or not label.startswith("@"):
            raise NotFoundError("Ce message n'existe plus.")
        return label.split(" : ", 1)[1] if " : " in label else "", (await self._identity.get_by_handle(handle)).id

    async def _sound(self, target: str) -> Sound:
        try:
            sound = await self._sounds.get(uuid.UUID(target)) if self._sounds else None
        except ValueError:
            sound = None
        if sound is None:
            raise NotFoundError("Ce son n'existe pas.")
        return sound

    @staticmethod
    def _work_id(target: str) -> uuid.UUID:
        try:
            return uuid.UUID(target)
        except ValueError as error:
            raise NotFoundError("Cette œuvre n'existe pas.") from error

    @staticmethod
    def _out(d: Decision) -> DecisionOut:
        return DecisionOut(
            id=d.id,
            target_kind=TargetKind(d.target_kind),
            target=d.target,
            target_label=d.target_label,
            action=ModerationAction(d.action),
            reason=ReportReason(d.reason),
            rule=d.rule,
            statement=d.statement,
            days=d.days,
            moderator_id=d.moderator_id,
            automated=d.automated,
            report_count=d.report_count,
            created_at=d.created_at,
        )

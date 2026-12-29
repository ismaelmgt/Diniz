import csv
import io
import uuid
from collections import defaultdict
from datetime import UTC, datetime, timedelta

from sqlalchemy.ext.asyncio import AsyncSession

from app.core.config import Settings
from app.core.errors import NotFoundError
from app.modules.aura.schemas import GiftRecord
from app.modules.aura.service import AuraService
from app.modules.content.schemas import ContentOut
from app.modules.content.service import ContentService
from app.modules.feed.schemas import CreatorOut
from app.modules.follows.service import FollowService
from app.modules.identity.schemas import AccountOut
from app.modules.identity.service import IdentityService
from app.modules.signals.schemas import Surface, ViewRecord
from app.modules.signals.service import SignalService
from app.modules.stats.schemas import DonorOut, MyStatsOut, Period, ViewSources, WorkStatsOut

WORKS_LIMIT = 200
COMPLETE = 0.95  # part regardée à partir de laquelle une vue compte « jusqu'au bout »
FEED = {Surface.FEED_RECENT, Surface.FEED_FOR_YOU}
SALON = {Surface.SALON_LIBRARY, Surface.BATTLE, Surface.CALL}
_DAYS = {Period.WEEK: 7, Period.MONTH: 30}


def now() -> datetime:
    return datetime.now(UTC)


def _since(period: Period, at: datetime) -> datetime | None:
    days = _DAYS.get(period)
    return at - timedelta(days=days) if days else None


def _pct(new: float, before: float) -> float:
    return round((new - before) / before * 100, 1) if before > 0 else 0.0


def _completion(views: list[ViewRecord]) -> float:
    return round(sum(v.watched_ratio >= COMPLETE for v in views) / len(views), 3) if views else 0.0


class StatsService:
    """Statistiques du créateur sur lui-même : aura reçue et donnée, vues, œuvres, et leur export."""

    def __init__(
        self,
        identity: IdentityService,
        aura: AuraService,
        contents: ContentService,
        signals: SignalService,
        follows: FollowService,
    ) -> None:
        self._identity = identity
        self._aura = aura
        self._contents = contents
        self._signals = signals
        self._follows = follows

    @classmethod
    def for_session(cls, session: AsyncSession, settings: Settings) -> "StatsService":
        return cls(
            IdentityService.for_session(session),
            AuraService.for_session(session, settings),
            ContentService.for_session(session, settings),
            SignalService.for_session(session),
            FollowService.for_session(session),
        )

    async def overview(self, me: AccountOut, period: Period) -> MyStatsOut:
        at = now()
        since = _since(period, at)
        received = await self._aura.gifts_received(me.id, since)
        given = await self._aura.gifts_given(me.id, since)
        works = await self._contents.by_creator(me.id, WORKS_LIMIT)
        # On ne compte pas ses propres visionnages.
        views = await self._signals.views_of([w.id for w in works], since, excluding=me.id)
        positive = sum(g.aura for g in received if g.aura > 0)
        trend, before = 0.0, 0.0
        if since is not None:
            previous = await self._aura.gifts_received(me.id, since - (at - since))
            before = sum(g.aura for g in previous if g.aura > 0 and g.given_at < since)
            trend = _pct(positive, before)
        return MyStatsOut(
            period=period,
            followers_count=await self._follows.followers_count(me.id),
            aura_received=round(positive, 1),
            aura_negative=round(sum(g.aura for g in received if g.aura < 0), 1),
            has_trend=before > 0,
            trend_pct=trend,
            donors_count=len({g.giver_id for g in received}),
            views=len(views),
            completion_rate=_completion(views),
            aura_given=round(sum(abs(g.points) for g in given), 1),
            creators_supported=len({g.creator_id for g in given if g.points > 0}),
        )

    async def donors(self, me: AccountOut, period: Period) -> list[DonorOut]:
        """Mes donateurs. Les comptes absents restent dans le compte de mon aura, sur une seule ligne « Compte
        supprimé » (avant comme après l'effacement, où leurs dons passent au compte technique)."""
        received = await self._aura.gifts_received(me.id, _since(period, now()))
        cards: dict[uuid.UUID, AccountOut] = {}
        by_giver: dict[uuid.UUID, list[GiftRecord]] = defaultdict(list)
        for gift in received:
            giver = cards.get(gift.giver_id) or await self._identity.visible(gift.giver_id)
            cards[gift.giver_id] = giver
            by_giver[giver.id].append(gift)
        close = await self._close_among(me, list(by_giver))
        shown = {card.id: card for card in cards.values()}
        out = []
        for giver_id, gifts in by_giver.items():
            giver = shown[giver_id]
            out.append(
                DonorOut(
                    giver=CreatorOut(handle=giver.handle, display_name=giver.display_name, avatar_url=giver.avatar_url),
                    aura=round(sum(g.aura for g in gifts), 1),
                    gifts_count=len(gifts),
                    is_close=giver_id in close,
                    last_given_at=max(g.given_at for g in gifts),
                )
            )
        out.sort(key=lambda d: d.aura, reverse=True)
        return out

    async def works(self, me: AccountOut, period: Period) -> list[WorkStatsOut]:
        at = now()
        since = _since(period, at)
        works = await self._contents.by_creator(me.id, WORKS_LIMIT)
        received = await self._aura.gifts_received(me.id, since)
        # On ne compte pas ses propres visionnages.
        views = await self._signals.views_of([w.id for w in works], since, excluding=me.id)
        return [self._work_stats(w, received, views, at) for w in works]

    async def work(self, me: AccountOut, content_id: uuid.UUID, period: Period) -> WorkStatsOut:
        content = await self._contents.get(content_id)
        if content.creator_id != me.id:
            raise NotFoundError("Cette œuvre n'est pas à toi.")
        at = now()
        since = _since(period, at)
        received = await self._aura.gifts_received(me.id, since)
        views = await self._signals.views_of([content.id], since, excluding=me.id)
        return self._work_stats(content, received, views, at)

    async def export_csv(self, me: AccountOut, period: Period) -> str:
        """Un fichier pour Excel, Numbers ou Sheets : séparateur « ; », trois tableaux à la suite."""
        since = _since(period, now())
        out = io.StringIO()
        writer = csv.writer(out, delimiter=";")
        titles = {w.id: w.title for w in await self._contents.by_creator(me.id, WORKS_LIMIT)}
        writer.writerow(["Dons reçus"])
        writer.writerow(["date", "donateur", "œuvre", "points", "aura"])
        # Un compte absent : la ligne reste (mon aura en dépend), sans son identifiant.
        for g in await self._aura.gifts_received(me.id, since):
            giver = await self._identity.visible(g.giver_id)
            writer.writerow(
                [g.given_at.isoformat(), giver.handle, titles.get(g.content_id, ""), g.points, round(g.aura, 2)]
            )
        writer.writerow([])
        writer.writerow(["Dons donnés"])
        writer.writerow(["date", "créateur", "points", "aura"])
        for g in await self._aura.gifts_given(me.id, since):
            creator = await self._identity.visible(g.creator_id)
            writer.writerow([g.given_at.isoformat(), creator.handle, g.points, round(g.aura, 2)])
        writer.writerow([])
        writer.writerow(["Œuvres"])
        writer.writerow(["titre", "salon", "publiée le", "aura +", "aura −", "donateurs", "vues", "vues jusqu'au bout"])
        for s in await self.works(me, period):
            writer.writerow(
                [
                    s.content.title,
                    s.content.domain or "libre",
                    s.content.created_at.date().isoformat(),
                    s.aura_positive,
                    s.aura_negative,
                    s.donors_count,
                    s.views,
                    f"{round(s.completion_rate * 100)} %",
                ]
            )
        return out.getvalue()

    def _work_stats(
        self, content: ContentOut, received: list[GiftRecord], views: list[ViewRecord], at: datetime
    ) -> WorkStatsOut:
        gifts = [g for g in received if g.content_id == content.id]
        seen = [v for v in views if v.content_id == content.id]
        today = at.replace(hour=0, minute=0, second=0, microsecond=0)
        before = sum(g.aura for g in gifts if g.aura > 0 and g.given_at < today)
        gained = sum(g.aura for g in gifts if g.aura > 0 and g.given_at >= today)
        total = len(seen) or 1
        return WorkStatsOut(
            content=content,
            aura_positive=round(sum(g.aura for g in gifts if g.aura > 0), 1),
            aura_negative=round(sum(g.aura for g in gifts if g.aura < 0), 1),
            has_trend=before > 0,
            trend_today_pct=round(gained / before * 100, 1) if before > 0 else 0.0,
            donors_count=len({g.giver_id for g in gifts}),
            views=len(seen),
            completion_rate=_completion(seen),
            sources=ViewSources(
                feed=round(sum(v.surface in FEED for v in seen) / total, 3),
                salon=round(sum(v.surface in SALON for v in seen) / total, 3),
                profile=round(sum(v.surface == Surface.PROFILE for v in seen) / total, 3),
            ),
        )

    async def _close_among(self, me: AccountOut, ids: list[uuid.UUID]) -> set[uuid.UUID]:
        """Parmi ces comptes, ceux qui sont abonnés à moi."""
        return {i for i in ids if await self._follows.is_following(i, me.id)}

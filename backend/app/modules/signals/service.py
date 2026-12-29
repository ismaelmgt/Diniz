import uuid
from datetime import UTC, datetime

from sqlalchemy.ext.asyncio import AsyncSession

from app.modules.identity.schemas import AccountOut
from app.modules.signals.models import WorkView
from app.modules.signals.repository import SignalRepository
from app.modules.signals.schemas import SignalBatchIn, SignalBatchOut, Surface, ViewRecord

MIN_DWELL_MS = 300  # en dessous, l'œuvre a seulement défilé à l'écran


class SignalService:
    """Journal des visionnages, pour entraîner un modèle de recommandation. Il n'influence rien pour l'instant."""

    def __init__(self, signals: SignalRepository) -> None:
        self._signals = signals

    @classmethod
    def for_session(cls, session: AsyncSession) -> "SignalService":
        return cls(SignalRepository(session))

    async def record(self, viewer: AccountOut | None, batch: SignalBatchIn) -> SignalBatchOut:
        views = [
            WorkView(
                account_id=viewer.id if viewer else None,
                content_id=v.content_id,
                surface=v.surface.value,
                position=v.position,
                dwell_ms=v.dwell_ms,
                watched_ratio=v.watched_ratio,
                seen_at=v.seen_at if v.seen_at.tzinfo else v.seen_at.replace(tzinfo=UTC),
            )
            for v in batch.views
            if v.dwell_ms >= MIN_DWELL_MS
        ]
        if views:
            await self._signals.add_all(views)
        return SignalBatchOut(accepted=len(views))

    async def views_of(
        self, content_ids: list[uuid.UUID], since: datetime | None = None, excluding: uuid.UUID | None = None
    ) -> list[ViewRecord]:
        """Visionnages de ces œuvres ; `excluding` : un compte dont les vues ne comptent pas (l'auteur lui-même)."""
        return [
            ViewRecord(
                content_id=v.content_id, surface=Surface(v.surface), watched_ratio=v.watched_ratio, seen_at=v.seen_at
            )
            for v in await self._signals.views_of(content_ids, since, excluding)
        ]

    async def seen_by(self, account_id: uuid.UUID) -> set[uuid.UUID]:
        """Les œuvres que ce compte a déjà eues devant lui (au moins un instant), où que ce soit."""
        return await self._signals.seen_by(account_id)

    async def first_views_by(self, account_id: uuid.UUID, limit: int) -> dict[uuid.UUID, datetime]:
        """Ce que ce compte a eu devant lui (première vue par œuvre) : l'historique que lit le modèle, pour lui seul."""
        return {
            cid: seen if seen.tzinfo else seen.replace(tzinfo=UTC)
            for cid, seen in await self._signals.first_views_by(account_id, limit)
        }

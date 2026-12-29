import asyncio
import shutil
import uuid
from datetime import UTC, datetime, timedelta
from pathlib import Path

from sqlalchemy.ext.asyncio import AsyncSession

from app.core.config import Settings
from app.core.usage import usage_book
from app.modules.atelier.service import rights_client
from app.modules.content.service import ContentService
from app.modules.identity.schemas import AccountOut
from app.modules.identity.service import IdentityService
from app.modules.moderation.service import ModerationService
from app.modules.monitoring.schemas import AutomatedOut, HealthOut, MeterOut, ServiceOut
from app.modules.screening.service import ScreeningService

# Au-dessus de cette part d'une limite, le service est « à surveiller » ; à la limite, il ne répond plus.
WARN_AT = 0.8
# Œuvres en attente d'examen au-delà desquelles c'est « à surveiller » (l'examen ne suit plus).
PENDING_WARN = 10


class MonitoringService:
    """Ce que voit l'app de modération en plus des dossiers : ce que l'examen automatique a décidé, et l'état des
    services dont Diniz dépend (quotas, registre, disque)."""

    def __init__(
        self,
        moderation: ModerationService,
        contents: ContentService,
        screening: ScreeningService,
        identity: IdentityService,
        settings: Settings,
    ) -> None:
        self._moderation = moderation
        self._contents = contents
        self._screening = screening
        self._identity = identity
        self._settings = settings

    @classmethod
    def for_session(cls, session: AsyncSession, settings: Settings) -> "MonitoringService":
        return cls(
            ModerationService.for_session(session, settings),
            ContentService.for_session(session, settings),
            ScreeningService.for_session(session, settings),
            IdentityService.for_session(session),
            settings,
        )

    async def automated(self, days: int) -> list[AutomatedOut]:
        since = datetime.now(UTC) - timedelta(days=days)
        found = await self._moderation.automated_since(since)
        checked = await self._moderation.checked([d.id for d, _ in found])
        outs = []
        for decision, superseded in found:
            try:
                work, _ = await self._contents.for_moderation(uuid.UUID(decision.target))
            except Exception:
                continue  # l'œuvre a été supprimée depuis : plus rien à revoir
            media = work.gallery or [work.media]
            outs.append(
                AutomatedOut(
                    decision_id=decision.id,
                    content_id=decision.target,
                    action=decision.action,
                    reason=decision.reason.value,
                    statement=decision.statement,
                    created_at=decision.created_at,
                    title=work.title.strip().split("\n")[0][:80],
                    author_handle=await self._handle(work.creator_id),
                    thumbnail_url=work.media.poster_url or work.media.url,
                    media_kind=work.media.kind.value,
                    scores=await self._screening.scores_of([m.id for m in media]),
                    superseded=superseded,
                    checked=decision.id in checked,
                )
            )
        return outs

    async def check(self, moderator: AccountOut, decision_id: uuid.UUID) -> None:
        await self._moderation.check(moderator, decision_id)

    async def health(self) -> HealthOut:
        st = self._settings
        services: list[ServiceOut] = []

        # Sightengine : ce que DINIZ a consommé aujourd'hui et ce mois-ci, face aux limites de l'offre.
        if self._screening.enabled:
            book = usage_book(st)
            meters = [
                MeterOut(key="day", used=book.today("sightengine"), limit=st.screening_daily_limit),
                MeterOut(key="month", used=book.month("sightengine"), limit=st.screening_monthly_limit),
            ]
            services.append(ServiceOut(key="sightengine", state=_state_of(meters), meters=meters))
        else:
            services.append(ServiceOut(key="sightengine", state="off", meters=[]))

        # OpenAI : le second lecteur des textes (gratuit, sans quota connu).
        services.append(
            ServiceOut(key="openai", state="ok" if st.openai_api_key.get_secret_value() else "off", meters=[])
        )

        # KHIS Rights : le registre où les versions de l'atelier inscrivent leur empreinte.
        alive = await rights_client(st).healthy()
        services.append(
            ServiceOut(key="registry", state="off" if alive is None else ("ok" if alive else "down"), meters=[])
        )

        # Le disque des médias.
        usage = await asyncio.to_thread(shutil.disk_usage, Path(st.media_dir).resolve().parent)
        disk = MeterOut(key="disk", used=round(usage.used * 100 / usage.total), limit=100)
        services.append(ServiceOut(key="disk", state=_state_of([disk], warn=0.85), meters=[disk]))

        # Les œuvres qui attendent l'examen : si elles s'accumulent, l'examen ne suit plus.
        pending = len(await self._contents.pending_ids())
        services.append(
            ServiceOut(key="pending", state="warn" if pending >= PENDING_WARN else "ok", count=pending, meters=[])
        )
        return HealthOut(services=services, checked_at=datetime.now(UTC))

    async def _handle(self, account_id: uuid.UUID) -> str:
        try:
            return (await self._identity.get_account(account_id)).handle
        except Exception:
            return ""  # compte effacé : l'œuvre reste anonyme


def _state_of(meters: list[MeterOut], warn: float = WARN_AT) -> str:
    worst = max((m.used / m.limit for m in meters if m.limit > 0), default=0.0)
    if worst >= 1:
        return "down"
    return "warn" if worst >= warn else "ok"

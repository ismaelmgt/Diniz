import hashlib
import uuid
from datetime import UTC, datetime, timedelta

from sqlalchemy.ext.asyncio import AsyncSession

from app.core.config import Settings
from app.core.errors import ConflictError, NotFoundError, RuleViolationError
from app.core.i18n import tr
from app.modules.aura.service import AuraService
from app.modules.calls.models import Call, CallEntry, CallVote
from app.modules.calls.repository import CallRepository
from app.modules.calls.schemas import CallEntryIn, CallEntryOut, CallIn, CallListing, CallOut, CallVoteIn, PodiumOut
from app.modules.content.schemas import ContentCreate
from app.modules.content.service import ContentService
from app.modules.feed.schemas import CreatorOut
from app.modules.identity.schemas import AccountOut
from app.modules.identity.service import IdentityService
from app.modules.notifications.service import NotificationService
from app.shared.domains import ArtDomain

# Réglage retenu par la simulation (expérience 5).
RESERVE = 5
PER_WORK = 2
MIN_PALIER = 8
DURATIONS_DAYS = (3, 7, 14)
SPOTLIGHT_DAYS = 14
PODIUM = 3


def now() -> datetime:
    """Horloge du module (remplacée dans les tests pour simuler l'échéance d'un appel)."""
    return datetime.now(UTC)


def rotation(viewer: AccountOut | None, call_id: uuid.UUID, n: int) -> int:
    """Ordre tournant : chaque visiteur découvre les œuvres dans un ordre différent."""
    if n == 0:
        return 0
    seed = f"{viewer.id if viewer else 'anonyme'}:{call_id}".encode()
    return int(hashlib.sha256(seed).hexdigest(), 16) % n


class CallService:
    """Appels à œuvres : lancés par un créateur reconnu (palier 8), ouverts à tous, votés avec une réserve.

    La réserve désigne seulement le palmarès : elle ne compte pas dans l'aura. Le podium est mis en avant
    dans le salon pendant 14 jours ; l'aura se gagne ensuite par les dons habituels.
    """

    def __init__(
        self,
        calls: CallRepository,
        contents: ContentService,
        aura: AuraService,
        identity: IdentityService,
        notifications: NotificationService,
    ) -> None:
        self._notifications = notifications
        self._calls = calls
        self._contents = contents
        self._aura = aura
        self._identity = identity

    @classmethod
    def for_session(cls, session: AsyncSession, settings: Settings) -> "CallService":
        return cls(
            CallRepository(session),
            ContentService.for_session(session, settings),
            AuraService.for_session(session, settings),
            IdentityService.for_session(session),
            NotificationService.for_session(session),
        )

    # ------------------------------------------------------------------ écriture
    async def launch(self, organizer: AccountOut, data: CallIn) -> CallOut:
        if data.duration_days not in DURATIONS_DAYS:
            raise RuleViolationError("Durée possible : 3, 7 ou 14 jours.")
        if await self._aura.palier_in(organizer.id, data.domain) < MIN_PALIER:
            raise RuleViolationError(
                tr(
                    "Lancer un appel à œuvres demande le palier {palier} en {domain}.",
                    palier=MIN_PALIER,
                    domain=tr(data.domain.label).lower(),
                )
            )
        call = Call(
            domain=data.domain.value,
            theme=data.theme.strip(),
            created_by=organizer.id,
            ends_at=now() + timedelta(days=data.duration_days),
        )
        await self._calls.add(call)
        await self._notifications.new_call(
            await self._contents.creators_in(data.domain), organizer.id, call.id, call.theme
        )
        return await self._out(call, organizer)

    async def enter(self, account: AccountOut, call_id: uuid.UUID, data: CallEntryIn) -> CallOut:
        call = await self._open(call_id)
        if call.created_by == account.id:
            raise RuleViolationError("L'organisateur d'un appel n'y participe pas.")
        if any(e.creator_id == account.id for e in await self._calls.entries(call.id)):
            raise ConflictError("Ta participation est déjà envoyée.")
        content = await self._contents.publish(
            account.id, ContentCreate(domain=ArtDomain(call.domain), title=data.title, media_id=data.media_id)
        )
        await self._calls.add(CallEntry(call_id=call.id, creator_id=account.id, content_id=content.id))
        return await self._out(call, account)

    async def vote(self, voter: AccountOut, call_id: uuid.UUID, data: CallVoteIn) -> CallOut:
        call = await self._open(call_id)
        entry = next((e for e in await self._calls.entries(call.id) if e.content_id == data.content_id), None)
        if entry is None:
            raise NotFoundError("Cette œuvre ne participe pas à l'appel.")
        if entry.creator_id == voter.id:
            raise RuleViolationError("On ne peut pas voter pour sa propre œuvre.")
        given = await self._calls.votes_by(call.id, voter.id)
        if given.get(entry.id, 0) + data.points > PER_WORK:
            raise RuleViolationError(tr("Au plus {n} points par œuvre.", n=PER_WORK))
        left = RESERVE - sum(given.values())
        if data.points > left:
            raise RuleViolationError(
                tr("Il te reste {n} points dans cet appel.", n=left)
                if left > 1
                else tr("Il te reste {n} point dans cet appel.", n=left)
            )
        weight = await self._aura.call_vote_weight(voter, entry.creator_id, ArtDomain(call.domain))
        await self._calls.add(
            CallVote(call_id=call.id, entry_id=entry.id, voter_id=voter.id, points=data.points, weight=weight)
        )
        return await self._out(call, voter)

    # ------------------------------------------------------------------ lecture
    async def detail(self, call_id: uuid.UUID, viewer: AccountOut | None) -> CallOut:
        return await self._out(await self._refresh(await self._get(call_id)), viewer)

    async def listing(self, listing: CallListing, domain: ArtDomain | None, viewer: AccountOut | None) -> list[CallOut]:
        for due in await self._calls.due(now()):
            await self._refresh(due)
        status = "open" if listing is CallListing.OPEN else "closed"
        since = now() - timedelta(days=SPOTLIGHT_DAYS) if listing is CallListing.SPOTLIGHT else None
        calls = await self._calls.listing(domain.value if domain else None, status, since, 30)
        return [await self._out(c, viewer) for c in calls]

    async def podiums_of(self, creator_id: uuid.UUID) -> list[PodiumOut]:
        """Podiums d'un créateur (profil, palmarès)."""
        for due in await self._calls.due(now()):
            await self._refresh(due)
        return [
            PodiumOut(
                call_id=call.id.hex,
                theme=call.theme,
                domain=ArtDomain(call.domain),
                rank=entry.rank,
                entries_count=await self._calls.count_entries(call.id),
                ended_at=call.ends_at,
                content_id=entry.content_id,
            )
            for call, entry in await self._calls.podiums_of(creator_id, PODIUM)
        ]

    # ------------------------------------------------------------------ interne
    async def _get(self, call_id: uuid.UUID) -> Call:
        call = await self._calls.get(call_id)
        if call is None:
            raise NotFoundError("Cet appel à œuvres n'existe pas.")
        return call

    async def _open(self, call_id: uuid.UUID) -> Call:
        call = await self._refresh(await self._get(call_id))
        if call.status != "open":
            raise RuleViolationError("Cet appel à œuvres est clôturé.")
        return call

    async def _refresh(self, call: Call) -> Call:
        """Clôt l'appel à son échéance : points pondérés et classement (calcul paresseux, à la lecture)."""
        if call.status != "open" or now() < call.ends_at:
            return call
        scores = await self._calls.weighted_scores(call.id)
        entries = await self._calls.entries(call.id)
        for e in entries:
            e.score = scores.get(e.id, 0.0)
        for rank, e in enumerate(sorted(entries, key=lambda x: (-x.score, x.created_at)), start=1):
            e.rank = rank
        call.status = "closed"
        await self._calls.save()
        for e in entries:
            if 1 <= e.rank <= PODIUM:
                await self._notifications.call_podium(e.creator_id, call.id, call.theme, e.rank)
        return call

    async def _person(self, account_id: uuid.UUID) -> CreatorOut:
        """Organisateur ou participant : absent, sa place reste (le podium des autres en dépend), « Compte
        supprimé », sans identifiant."""
        account = await self._identity.visible(account_id)
        return CreatorOut(handle=account.handle, display_name=account.display_name, avatar_url=account.avatar_url)

    async def _out(self, call: Call, viewer: AccountOut | None) -> CallOut:
        entries = await self._calls.entries(call.id)
        closed = call.status == "closed"
        if closed:
            entries.sort(key=lambda e: e.rank)
        else:
            shift = rotation(viewer, call.id, len(entries))
            entries = entries[shift:] + entries[:shift]
        alive = await self._contents.existing([e.content_id for e in entries])
        entries = [e for e in entries if e.content_id in alive]  # œuvre supprimée après la clôture
        given = await self._calls.votes_by(call.id, viewer.id) if viewer else {}
        auras = await self._aura.summaries([e.content_id for e in entries])
        out = [
            CallEntryOut(
                content=await self._contents.get(e.content_id),
                author=await self._person(e.creator_id),
                aura=auras[e.content_id],
                my_points=given.get(e.id, 0),
                is_mine=viewer is not None and e.creator_id == viewer.id,
                score=round(e.score, 3) if closed else 0.0,
                rank=e.rank if closed else 0,
            )
            for e in entries
        ]
        mine = viewer is not None and any(e.creator_id == viewer.id for e in entries)
        return CallOut(
            id=call.id.hex,
            domain=ArtDomain(call.domain),
            theme=call.theme,
            organizer=await self._person(call.created_by),
            status=call.status,
            ends_at=call.ends_at,
            entries_count=len(entries),
            reserve=RESERVE,
            reserve_left=RESERVE - sum(given.values()) if viewer and not closed else 0,
            can_vote=viewer is not None and not closed,
            my_entry_sent=mine,
            can_enter=viewer is not None and not closed and not mine and viewer.id != call.created_by,
            entries=out,
        )

    async def locks_content(self, content_id: uuid.UUID) -> bool:
        """Vrai si l'œuvre concourt dans un appel encore ouvert : elle ne peut pas être supprimée."""
        for call in await self._calls.open_with_content(content_id):
            if (await self._refresh(call)).status == "open":
                return True
        return False

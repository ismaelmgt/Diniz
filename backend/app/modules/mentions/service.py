import uuid
from datetime import UTC, datetime

from sqlalchemy.ext.asyncio import AsyncSession

from app.core.config import Settings
from app.core.errors import NotFoundError, RuleViolationError
from app.core.i18n import tr
from app.modules.content.service import ContentService
from app.modules.identity.schemas import AccountOut
from app.modules.identity.service import IdentityService
from app.modules.mentions.models import MentionView
from app.modules.mentions.schemas import MentionDetach, MentionKind, MentionOut, MentionsOut
from app.modules.sounds.repository import SoundRepository

MENTIONS_MAX = 100


class MentionService:
    """Mes Mentions, que je suis seul à voir : les œuvres des autres qui reprennent mes sons, me créditent ou remixent
    mes œuvres. Je peux retirer mon nom d'un son ou d'un crédit ; l'œuvre, elle, reste (un désaccord de goût ne retire
    rien à personne). Le crédit d'un remix ne se retire pas : je ferme l'œuvre au remix pour l'avenir."""

    def __init__(
        self,
        session: AsyncSession,
        sounds: SoundRepository,
        contents: ContentService,
        identity: IdentityService,
    ) -> None:
        self._session = session
        self._sounds = sounds
        self._contents = contents
        self._identity = identity

    @classmethod
    def for_session(cls, session: AsyncSession, settings: Settings) -> "MentionService":
        return cls(
            session,
            SoundRepository(session),
            ContentService.for_session(session, settings),
            IdentityService.for_session(session),
        )

    async def mine(self, me: AccountOut) -> MentionsOut:
        view = await self._session.get(MentionView, me.id)
        seen = view.seen_at if view else None
        items = await self._items(me.id)
        for item in items:
            item.is_new = seen is None or item.created_at > seen
        return MentionsOut(items=items, unseen=sum(1 for item in items if item.is_new))

    async def _items(self, account_id: uuid.UUID) -> list[MentionOut]:
        items: list[MentionOut] = []
        for link, sound in await self._sounds.reuses_of(account_id, MENTIONS_MAX):
            if link.detached:
                continue
            try:
                work = await self._contents.get(link.content_id)
            except NotFoundError:
                continue
            if work.creator_id == account_id:
                continue
            by = await self._identity.present(work.creator_id)
            if by is None:
                continue  # l'œuvre d'un compte absent ne s'affiche plus
            items.append(
                MentionOut(
                    id=f"son:{link.content_id}:{sound.id}",
                    kind=MentionKind.SOUND,
                    content_id=work.id,
                    title=work.title.split("\n")[0][:80],
                    thumbnail_url=work.media.url,
                    by_handle=by.handle,
                    by_name=by.display_name,
                    detail=sound.name,
                    sound_id=str(sound.id),
                    sound_open=sound.is_open,
                    created_at=link.created_at,
                )
            )
        for credit, created_at in await self._contents.credits_received(account_id, MENTIONS_MAX):
            try:
                work = await self._contents.get(credit.content_id)
            except NotFoundError:
                continue
            if work.creator_id == account_id:
                continue
            by = await self._identity.present(work.creator_id)
            if by is None:
                continue  # l'œuvre d'un compte absent ne s'affiche plus
            items.append(
                MentionOut(
                    id=f"credit:{credit.id}",
                    kind=MentionKind.CREDIT,
                    content_id=work.id,
                    title=work.title.split("\n")[0][:80],
                    thumbnail_url=work.media.url,
                    by_handle=by.handle,
                    by_name=by.display_name,
                    detail=credit.role,
                    pending=credit.status == "pending",
                    created_at=created_at,
                )
            )
        for remix in await self._contents.remixes_received(account_id, MENTIONS_MAX):
            by = await self._identity.present(remix.creator_id)
            if by is None:
                continue  # l'œuvre d'un compte absent ne s'affiche plus
            original = remix.remix_of
            items.append(
                MentionOut(
                    id=f"remix:{remix.id}",
                    kind=MentionKind.REMIX,
                    content_id=remix.id,
                    title=remix.title.split("\n")[0][:80],
                    thumbnail_url=remix.media.url,
                    by_handle=by.handle,
                    by_name=by.display_name,
                    detail=original.title if original else "",
                    created_at=remix.created_at,
                )
            )
        items.sort(key=lambda m: m.created_at, reverse=True)
        return items[:MENTIONS_MAX]

    async def seen(self, me: AccountOut) -> None:
        view = await self._session.get(MentionView, me.id)
        if view is None:
            self._session.add(MentionView(account_id=me.id, seen_at=datetime.now(UTC)))
        else:
            view.seen_at = datetime.now(UTC)
        await self._session.commit()

    async def detach(self, me: AccountOut, data: MentionDetach) -> None:
        if data.kind is MentionKind.SOUND:
            if not await self._sounds.detach(data.content_id, me.id):
                raise NotFoundError("Cette œuvre ne reprend pas un de tes sons.")
        elif data.kind is MentionKind.REMIX:
            raise RuleViolationError(
                tr("Le crédit d'un remix ne se retire pas : ferme ton œuvre au remix pour la suite.")
            )
        else:
            await self._contents.withdraw_credit(me, data.content_id)

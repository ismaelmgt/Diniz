import uuid
from urllib.parse import urlparse

from sqlalchemy.ext.asyncio import AsyncSession

from app.core.config import Settings
from app.core.errors import NotFoundError, RuleViolationError
from app.core.i18n import tr
from app.modules.aura.service import AuraService
from app.modules.battles.service import BattleService
from app.modules.calls.service import CallService
from app.modules.content.service import ContentService
from app.modules.feed.schemas import CreatorOut
from app.modules.feed.service import FeedService
from app.modules.follows.service import FollowService
from app.modules.identity.names import refusal as name_refusal
from app.modules.identity.schemas import AccountOut
from app.modules.identity.service import IdentityService
from app.modules.media.service import MediaService
from app.modules.profiles.schemas import CreatorProfileOut, PalmaresKind, PalmaresOut, PinsIn, ProfileUpdateIn
from app.modules.screening.gate import Gate

WORKS_LIMIT = 30


class ProfileService:
    """Compose le profil public d'un créateur : aura, œuvres et palmarès."""

    def __init__(
        self,
        identity: IdentityService,
        aura: AuraService,
        contents: ContentService,
        feed: FeedService,
        calls: CallService,
        battles: BattleService,
        follows: FollowService,
        media: MediaService,
        gate: Gate | None = None,
    ) -> None:
        self._gate = gate
        self._identity = identity
        self._aura = aura
        self._contents = contents
        self._feed = feed
        self._calls = calls
        self._battles = battles
        self._follows = follows
        self._media = media

    async def search(self, me: AccountOut, query: str) -> list[CreatorOut]:
        """Suggestions de comptes pendant la saisie (inviter, créditer) : ni soi, ni les comptes bloqués."""
        hidden = await self._follows.hidden_for(me.id)
        found = await self._identity.search(query, limit=12)
        return [
            CreatorOut(handle=a.handle, display_name=a.display_name, avatar_url=a.avatar_url)
            for a in found
            if a.id != me.id and a.id not in hidden
        ][:8]

    @classmethod
    def for_session(cls, session: AsyncSession, settings: Settings) -> "ProfileService":
        return cls(
            IdentityService.for_session(session),
            AuraService.for_session(session, settings),
            ContentService.for_session(session, settings),
            FeedService.for_session(session, settings),
            CallService.for_session(session, settings),
            BattleService.for_session(session, settings),
            FollowService.for_session(session),
            MediaService.for_session(session, settings),
            Gate(settings),
        )

    async def update_mine(self, me: AccountOut, data: ProfileUpdateIn) -> AccountOut:
        """Nom, présentation, pronoms, liens et photo de mon profil."""
        name = data.display_name.strip()
        if not name:
            raise RuleViolationError("Ton nom ne peut pas être vide.")
        links = [_link(raw) for raw in data.links if raw.strip()]
        if (refused := name_refusal(name)) is not None:
            raise RuleViolationError(refused)
        bio = data.bio.strip()
        # Le nom et la présentation se lisent partout : examinés s'ils changent (voir screening/gate.py).
        changed = [new for new, old in ((name, me.display_name), (bio, me.bio)) if new != old]
        if self._gate is not None and (refusal := await self._gate.text_refusal(*changed)):
            raise RuleViolationError(refusal)
        avatar: str | None = None
        if data.remove_avatar:
            avatar = ""
        elif data.avatar_media_id:
            try:
                media_id = uuid.UUID(data.avatar_media_id)
            except ValueError:
                raise NotFoundError("Cette photo n'existe pas ou ne t'appartient pas.") from None
            avatar = await self._media.avatar(media_id, me.id)
        return await self._identity.update_profile(
            me.id,
            display_name=name,
            bio=bio,
            pronouns=data.pronouns.strip(),
            links=links,
            avatar_url=avatar,
        )

    async def pin(self, me: AccountOut, data: PinsIn) -> AccountOut:
        """Mes œuvres épinglées en tête de l'atelier, 3 au plus, dans l'ordre choisi."""
        ids: list[uuid.UUID] = list(dict.fromkeys(data.work_ids))
        for work_id in ids:
            work = await self._contents.get(work_id)
            if work.creator_id != me.id:
                raise RuleViolationError("Tu ne peux épingler que tes propres œuvres.")
            if work.battle_id:
                raise RuleViolationError("Une participation de battle ne s'épingle pas.")
        return await self._identity.set_pinned(me.id, [str(i) for i in ids])

    async def pin_tab(self, me: AccountOut, tab: str, data: PinsIn) -> AccountOut:
        """En tête de l'onglet Infinite, mes fils (leur œuvre de départ, déjà continuée) ; de l'onglet Collab, les
        œuvres où je suis crédité. 3 au plus, dans l'ordre choisi."""
        ids: list[uuid.UUID] = list(dict.fromkeys(data.work_ids))
        if tab == "infinite":
            for work_id in ids:
                work = await self._contents.get(work_id)
                if work.creator_id != me.id:
                    raise RuleViolationError("Tu ne peux épingler que tes propres fils.")
                if await self._contents.thread_root(work_id) != work_id or not await self._contents.chain_size(
                    work_id, cap=1
                ):
                    raise RuleViolationError("On épingle un fil par son œuvre de départ, une fois continuée.")
        else:
            mine = {str(work.id) for work, _ in await self._contents.collaborations(me.id, limit=500)}
            for work_id in ids:
                if str(work_id) not in mine:
                    raise RuleViolationError("On épingle une collaboration où l'on est crédité.")
        return await self._identity.set_pinned_tab(me.id, tab, [str(i) for i in ids])

    async def by_handle(self, handle: str, viewer: AccountOut | None = None) -> CreatorProfileOut:
        account = await self._identity.get_visible_by_handle(handle.lower())
        if viewer is not None and await self._follows.has_blocked(account.id, viewer.id):
            raise NotFoundError(tr("Aucun compte « {handle} ».", handle=handle.lower()))
        blocked = viewer is not None and await self._follows.has_blocked(viewer.id, account.id)
        is_me = viewer is not None and viewer.id == account.id
        following = viewer is not None and await self._follows.is_following(viewer.id, account.id)
        if blocked or (account.is_private and not (is_me or following)):
            # Profil privé : nom et aura restent publics, la vitrine est réservée aux abonnés acceptés.
            return CreatorProfileOut(
                creator=CreatorOut(
                    handle=account.handle, display_name=account.display_name, avatar_url=account.avatar_url
                ),
                is_following=False,
                is_me=False,
                is_private=account.is_private,
                is_locked=True,
                is_blocked=blocked,
                is_requested=viewer is not None and await self._follows.has_requested(viewer.id, account.id),
                bio=account.bio,
                pronouns=account.pronouns,
                links=account.links,
                auras=(await self._aura.creator_aura(account.id)).domains,
                works=[],
                palmares=[],
            )
        # Les œuvres épinglées ouvrent la liste, dans l'ordre choisi ; puis les plus récentes.
        pinned_ids = [uuid.UUID(i) for i in account.pinned]
        alive = await self._contents.existing(pinned_ids)
        pinned = [await self._contents.get(i) for i in pinned_ids if i in alive]
        recent = [c for c in await self._contents.by_creator(account.id, WORKS_LIMIT) if c.id not in alive]
        works = await self._feed.items(pinned + recent, revealed_only=True, viewer=viewer)
        palmares = [
            PalmaresOut(
                kind=PalmaresKind.CALL,
                event_id=p.call_id,
                theme=p.theme,
                domain=p.domain,
                rank=p.rank,
                entries_count=p.entries_count,
                ended_at=p.ended_at,
            )
            for p in await self._calls.podiums_of(account.id)
        ] + [
            PalmaresOut(
                kind=PalmaresKind.BATTLE,
                event_id=r.battle_id,
                theme=r.theme,
                domain=r.domain,
                rank=r.rank,
                entries_count=r.entries_count,
                ended_at=r.ended_at,
            )
            for r in await self._battles.results_of(account.id)
        ]
        palmares.sort(key=lambda p: p.ended_at, reverse=True)
        return CreatorProfileOut(
            creator=CreatorOut(handle=account.handle, display_name=account.display_name, avatar_url=account.avatar_url),
            is_following=following,
            is_me=is_me,
            is_private=account.is_private,
            is_locked=False,
            is_blocked=False,
            is_requested=False,
            bio=account.bio,
            pronouns=account.pronouns,
            links=account.links,
            pinned=[str(c.id) for c in pinned],
            pinned_threads=account.pinned_threads,
            pinned_collabs=account.pinned_collabs,
            auras=(await self._aura.creator_aura(account.id)).domains,
            works=works,
            palmares=palmares,
        )


def _link(raw: str) -> str:
    """Un lien de profil : https:// ajouté s'il manque ; seulement http(s), avec un vrai nom de site."""
    value = raw.strip()
    if "://" not in value:
        value = "https://" + value
    parsed = urlparse(value)
    if parsed.scheme not in ("http", "https") or "." not in parsed.netloc or len(value) > 200:
        raise RuleViolationError(tr("Ce lien n'est pas valide : {link}", link=raw.strip()[:60]))
    return value

"""Les stories de Diniz (la Genèse dans le code). Un artiste montre son œuvre en train de naître, story par story ;
ceux qui le suivent les voient 24 h, en haut de Messages ; le jour où l'œuvre est publiée, ses stories s'y attachent
pour toujours : chacune, datée (et scellée sur KHIS Rights quand le registre répond), raconte et prouve sa naissance."""

import asyncio
import hashlib
import uuid
from collections import defaultdict
from collections.abc import Sequence
from datetime import UTC, datetime, timedelta
from pathlib import Path

from sqlalchemy.ext.asyncio import AsyncSession

from app.core.config import Settings
from app.core.errors import ConflictError, NotFoundError, RuleViolationError
from app.core.i18n import tr
from app.modules.atelier.rights import RightsClient
from app.modules.content.service import ContentService
from app.modules.feed.schemas import CreatorOut
from app.modules.follows.service import FollowService
from app.modules.genesis.models import Genesis, GenesisFragment
from app.modules.genesis.repository import GenesisRepository
from app.modules.genesis.schemas import (
    FragmentIn,
    FragmentOut,
    GenesisIn,
    GenesisOut,
    RailEntryOut,
    StorySoundOut,
    WorkGenesisOut,
)
from app.modules.identity.schemas import AccountOut
from app.modules.identity.service import IdentityService
from app.modules.media.schemas import MediaKind, MediaOut
from app.modules.media.service import MediaService
from app.modules.music.service import MusicService

# Une story se montre 24 h à ceux qui suivent l'artiste ; ensuite il n'est plus qu'à lui, jusqu'à la publication.
VISIBLE_FOR = timedelta(hours=24)
MAX_VIDEO_SECONDS = 60
MAX_OPEN_GENESES = 20
MAX_FRAGMENTS = 120


class GenesisService:
    def __init__(
        self,
        geneses: GenesisRepository,
        contents: ContentService,
        follows: FollowService,
        identity: IdentityService,
        media: MediaService,
        rights: RightsClient,
        music: MusicService | None = None,
    ) -> None:
        self._geneses = geneses
        self._contents = contents
        self._follows = follows
        self._identity = identity
        self._media = media
        self._rights = rights
        self._music = music

    @classmethod
    def for_session(cls, session: AsyncSession, settings: Settings) -> "GenesisService":
        return cls(
            GenesisRepository(session),
            ContentService.for_session(session, settings),
            FollowService.for_session(session),
            IdentityService.for_session(session),
            MediaService.for_session(session, settings),
            RightsClient(
                settings.rights_url, settings.rights_organization_id, settings.rights_api_key.get_secret_value()
            ),
            MusicService.for_session(session, settings),
        )

    # ─── Mes Genèses ───

    async def mine(self, me: AccountOut) -> list[GenesisOut]:
        # Les stories simples (sans œuvre) ne sont pas une œuvre en cours : on ne les propose jamais.
        geneses = [g for g in await self._geneses.of_owner(me.id) if g.title or g.content_id is not None]
        counts = await self._geneses.counts([g.id for g in geneses])
        return [_genesis_out(g, *counts.get(g.id, (0, None))) for g in geneses]

    async def create(self, me: AccountOut, data: GenesisIn) -> GenesisOut:
        title = data.title.strip()
        if not title:
            raise RuleViolationError(tr("Donne un nom à ton œuvre en cours."))
        open_ones = [g for g in await self._geneses.of_owner(me.id) if g.content_id is None and g.title]
        if len(open_ones) >= MAX_OPEN_GENESES:
            raise RuleViolationError(
                tr("Tu as déjà {n} œuvres en cours : publie ou retire l'une d'elles.", n=MAX_OPEN_GENESES)
            )
        genesis = await self._geneses.add(Genesis(owner_id=me.id, title=title))
        return _genesis_out(genesis, 0, None)

    async def delete(self, me: AccountOut, genesis_id: uuid.UUID) -> None:
        """Retire une Genèse en cours, ses fragments et leurs médias. Une Genèse attachée à une œuvre reste."""
        genesis = await self._owned(me, genesis_id)
        if genesis.content_id is not None:
            raise ConflictError(tr("Ces stories racontent une œuvre publiée : elles restent avec elle."))
        media_ids = [f.media_id for f in await self._geneses.fragments(genesis.id)]
        await self._geneses.remove(genesis)
        for media_id in media_ids:
            await self._discard(media_id)

    async def add_fragment(
        self, me: AccountOut, genesis_id: uuid.UUID, data: FragmentIn, *, max_seconds: float = MAX_VIDEO_SECONDS
    ) -> FragmentOut:
        genesis = await self._owned(me, genesis_id)
        if genesis.content_id is not None:
            raise ConflictError(tr("Cette œuvre est publiée : ses stories sont closes."))
        if len(await self._geneses.fragments(genesis.id)) >= MAX_FRAGMENTS:
            raise RuleViolationError(tr("Une œuvre en cours compte {n} stories au plus.", n=MAX_FRAGMENTS))
        media = await self._media.owned_by(data.media_id, me.id)
        if media.kind not in (MediaKind.IMAGE, MediaKind.VIDEO):
            raise RuleViolationError(tr("Une story est une photo ou une vidéo."))
        if media.kind == MediaKind.VIDEO and media.duration > max_seconds:
            raise RuleViolationError(tr("Une story dure une minute au plus."))
        track_id = await self._story_track(data.sound_track_id)
        fragment = GenesisFragment(
            genesis_id=genesis.id,
            owner_id=me.id,
            media_id=media.id,
            note=data.note.strip(),
            sha256=await self._digest(media.id),
            sound_track_id=track_id,
            sound_start=data.sound_start if track_id else 0.0,
        )
        fragment = await self._geneses.add_fragment(fragment)
        # Une story montre le fichier envoyé tel quel : ses versions légères, comme pour une œuvre publiée.
        await self._media.request_renditions(media.id)
        if genesis.title:  # une story simple ne prouve aucune œuvre : rien à sceller
            await self._seal(genesis, fragment, media)
        fragments = await self._geneses.fragments(genesis.id)
        return await self._fragment_out(me, fragment, genesis, fragments, media=media)

    async def add_simple(
        self, me: AccountOut, data: FragmentIn, *, max_seconds: float = MAX_VIDEO_SECONDS
    ) -> FragmentOut:
        """Une story simple (« Rien de précis ») : elle ne raconte aucune œuvre, se voit 24 h, puis s'efface. Elles sont
        rangées dans une œuvre sans nom, propre à chaque compte, jamais proposée ni attachable."""
        genesis = next((g for g in await self._geneses.of_owner(me.id) if g.content_id is None and not g.title), None)
        if genesis is None:
            genesis = await self._geneses.add(Genesis(owner_id=me.id, title=""))
        else:
            limit = datetime.now(UTC) - VISIBLE_FOR
            for old in await self._geneses.fragments(genesis.id):
                if _aware(old.created_at) < limit:
                    await self._geneses.remove_fragment(old)
                    await self._discard(old.media_id)
        return await self.add_fragment(me, genesis.id, data, max_seconds=max_seconds)

    async def fragment_out(self, me: AccountOut, fragment_id: uuid.UUID) -> FragmentOut | None:
        """Une de mes stories, telle que l'app la montre ; `None` si elle n'existe plus."""
        fragment = await self._geneses.fragment(fragment_id)
        if fragment is None or fragment.owner_id != me.id:
            return None
        genesis = await self._geneses.get(fragment.genesis_id)
        if genesis is None:
            return None
        return await self._fragment_out(me, fragment, genesis, await self._geneses.fragments(genesis.id))

    async def delete_fragment(self, me: AccountOut, fragment_id: uuid.UUID) -> None:
        fragment = await self._geneses.fragment(fragment_id)
        if fragment is None or fragment.owner_id != me.id:
            raise NotFoundError(tr("Cette story n'existe plus."))
        genesis = await self._geneses.get(fragment.genesis_id)
        if genesis is not None and genesis.content_id is not None:
            raise ConflictError(tr("Cette story raconte une œuvre publiée : elle reste avec elle."))
        await self._geneses.remove_fragment(fragment)
        await self._discard(fragment.media_id)

    async def expire_simple(self, now: datetime) -> int:
        """Le ménage de chaque heure : les stories simples de plus de 24 h partent, avec leur média, sans attendre la
        story suivante de leur auteur (les médias sont publics à leur adresse). Rend le nombre de stories effacées."""
        expired = await self._geneses.expired_simple(now - VISIBLE_FOR)
        for fragment in expired:
            await self._geneses.remove_fragment(fragment)
            await self._discard(fragment.media_id)
        return len(expired)

    async def forget_owner(self, owner_id: uuid.UUID) -> None:
        """Un compte effacé : ses Genèses en cours et ses stories simples partent avec leurs médias. Celles qui
        racontent une œuvre publiée suivent l'œuvre."""
        for genesis in await self._geneses.of_owner(owner_id):
            if genesis.content_id is not None:
                continue
            media_ids = [f.media_id for f in await self._geneses.fragments(genesis.id)]
            await self._geneses.remove(genesis)
            for media_id in media_ids:
                await self._discard(media_id)

    async def _discard(self, media_id: uuid.UUID) -> None:
        """Efface le média d'une story, sauf s'il sert aussi à une œuvre publiée : l'œuvre garde son fichier."""
        if not await self._contents.media_in_use(media_id):
            await self._media.discard(media_id)

    async def attach(self, me: AccountOut, genesis_id: uuid.UUID, content_id: uuid.UUID) -> GenesisOut:
        """L'œuvre est publiée : ses stories s'y attachent pour toujours."""
        genesis = await self._owned(me, genesis_id)
        if not genesis.title:
            raise RuleViolationError(tr("Une story simple ne raconte aucune œuvre."))
        if genesis.content_id is not None:
            raise ConflictError(tr("Ces stories racontent déjà une œuvre."))
        work = await self._contents.get(content_id)
        if work.creator_id != me.id:
            raise NotFoundError(tr("Cette œuvre n'existe plus."))
        if await self._geneses.for_content(content_id) is not None:
            raise ConflictError(tr("Cette œuvre a déjà ses stories."))
        fragments = await self._geneses.fragments(genesis.id)
        if not fragments:
            raise RuleViolationError(tr("Cette œuvre en cours n'a encore aucune story."))
        genesis.content_id, genesis.attached_at = content_id, datetime.now(UTC)
        await self._geneses.save()
        return _genesis_out(genesis, len(fragments), fragments[-1].created_at)

    # ─── La rangée et les fragments des autres ───

    async def rail(self, me: AccountOut) -> list[RailEntryOut]:
        """Les artistes que je suis (et moi) qui ont posé des fragments ces dernières 24 h ; ceux que je n'ai pas vus
        d'abord, puis les plus récents."""
        hidden = await self._follows.hidden_for(me.id) | await self._identity.absent_ids()
        owners = [o for o in {me.id, *await self._follows.following_of(me.id)} if o not in hidden]
        fragments = await self._geneses.recent(owners, datetime.now(UTC) - VISIBLE_FOR)
        if not fragments:
            return []
        seen = await self._geneses.seen_among(me.id, [f.id for f in fragments])
        by_owner: dict[uuid.UUID, list[GenesisFragment]] = defaultdict(list)
        for f in fragments:
            if await self._open(f.genesis_id):
                by_owner[f.owner_id].append(f)
        entries = []
        for owner_id, items in by_owner.items():
            account = await self._identity.get_account(owner_id)
            last = items[-1]
            entries.append(
                RailEntryOut(
                    creator=CreatorOut(
                        handle=account.handle, display_name=account.display_name, avatar_url=account.avatar_url
                    ),
                    cover=await self._media.get(last.media_id),
                    fragments=len(items),
                    unseen=0 if owner_id == me.id else sum(1 for f in items if f.id not in seen),
                    is_me=owner_id == me.id,
                    last_at=_iso(last.created_at),
                )
            )
        entries.sort(key=lambda e: (not e.is_me, e.unseen == 0, _neg(e.last_at)))
        return entries

    async def recent_of(self, me: AccountOut, handle: str) -> list[FragmentOut]:
        """Les fragments d'un artiste ces dernières 24 h, du plus ancien au plus récent, pour le lecteur."""
        owner = await self._identity.get_by_handle(handle)
        if owner.id != me.id:
            hidden = await self._follows.hidden_for(me.id) | await self._identity.absent_ids()
            if owner.id in hidden or not await self._follows.is_following(me.id, owner.id):
                raise NotFoundError(tr("Ces stories ne sont visibles que par ceux qui suivent cet artiste."))
        items = [
            f
            for f in await self._geneses.recent([owner.id], datetime.now(UTC) - VISIBLE_FOR)
            if await self._open(f.genesis_id)
        ]
        return await self._many_out(me, items)

    async def seen(self, me: AccountOut, fragment_id: uuid.UUID) -> None:
        await self._visible(me, fragment_id)
        await self._geneses.mark_seen(me.id, fragment_id)

    # ─── Sous l'œuvre publiée ───

    async def of_work(self, viewer: AccountOut | None, content_id: uuid.UUID) -> WorkGenesisOut:
        await self._contents.get_for(viewer, content_id)  # l'œuvre doit m'être visible
        genesis = await self._geneses.for_content(content_id)
        if genesis is None:
            raise NotFoundError(tr("Cette œuvre n'a pas de stories."))
        fragments = await self._geneses.fragments(genesis.id)
        if not fragments:
            raise NotFoundError(tr("Cette œuvre n'a pas de stories."))
        out = await self._many_out(viewer, fragments)
        sealed = [f.sealed_at for f in fragments if f.sealed_at is not None]
        return WorkGenesisOut(
            genesis_id=genesis.id,
            title=genesis.title,
            fragments=out,
            first_at=_iso(fragments[0].created_at),
            last_at=_iso(fragments[-1].created_at),
            first_sealed_at=_iso(min(sealed)) if sealed else "",
        )

    async def fragment_counts(self, content_ids: Sequence[uuid.UUID]) -> dict[uuid.UUID, int]:
        """Pour le fil : combien de stories racontent chacune de ces œuvres."""
        return await self._geneses.attached_counts(content_ids)

    # ─── Interne ───

    async def _owned(self, me: AccountOut, genesis_id: uuid.UUID) -> Genesis:
        genesis = await self._geneses.get(genesis_id)
        if genesis is None or genesis.owner_id != me.id:
            raise NotFoundError(tr("Cette œuvre en cours n'existe plus."))
        return genesis

    async def _open(self, genesis_id: uuid.UUID) -> bool:
        genesis = await self._geneses.get(genesis_id)
        return genesis is not None and genesis.content_id is None

    async def _visible(self, me: AccountOut, fragment_id: uuid.UUID) -> GenesisFragment:
        """Un fragment que j'ai le droit de voir : le mien, ou celui d'un artiste que je suis (24 h), ou celui d'une
        œuvre publiée que je peux voir."""
        fragment = await self._geneses.fragment(fragment_id)
        missing = NotFoundError(tr("Cette story n'existe plus."))
        if fragment is None:
            raise missing
        if fragment.owner_id == me.id:
            return fragment
        genesis = await self._geneses.get(fragment.genesis_id)
        if genesis is not None and genesis.content_id is not None:
            await self._contents.get_for(me, genesis.content_id)
            return fragment
        if fragment.owner_id in await self._follows.hidden_for(me.id) or not await self._follows.is_following(
            me.id, fragment.owner_id
        ):
            raise missing
        if _aware(fragment.created_at) < datetime.now(UTC) - VISIBLE_FOR:
            raise missing
        return fragment

    async def _many_out(self, viewer: AccountOut | None, items: list[GenesisFragment]) -> list[FragmentOut]:
        out = []
        cache: dict[uuid.UUID, tuple[Genesis | None, list[GenesisFragment]]] = {}
        for f in items:
            if f.genesis_id not in cache:
                cache[f.genesis_id] = (
                    await self._geneses.get(f.genesis_id),
                    await self._geneses.fragments(f.genesis_id),
                )
            genesis, fragments = cache[f.genesis_id]
            if genesis is None:
                continue
            out.append(await self._fragment_out(viewer, f, genesis, fragments))
        return out

    async def _fragment_out(
        self,
        viewer: AccountOut | None,
        fragment: GenesisFragment,
        genesis: Genesis,
        fragments: list[GenesisFragment],
        media: MediaOut | None = None,
    ) -> FragmentOut:
        ids = [fragment.id]
        is_owner = viewer is not None and viewer.id == fragment.owner_id
        first_day = _aware(fragments[0].created_at).date() if fragments else _aware(fragment.created_at).date()
        index = next((i for i, f in enumerate(fragments, start=1) if f.id == fragment.id), len(fragments))
        return FragmentOut(
            id=fragment.id,
            genesis_id=genesis.id,
            genesis_title=genesis.title,
            media=media or await self._media.get(fragment.media_id),
            note=fragment.note,
            created_at=_iso(fragment.created_at),
            day=(_aware(fragment.created_at).date() - first_day).days + 1,
            index=index,
            total=len(fragments),
            sealed=fragment.sealed_at is not None,
            sealed_at=_iso(fragment.sealed_at),
            seen=bool(viewer and (is_owner or fragment.id in await self._geneses.seen_among(viewer.id, ids))),
            sound=await self._story_sound(fragment),
        )

    async def _story_track(self, raw: str) -> uuid.UUID | None:
        """Le morceau choisi pour une story : il doit avoir été trouvé dans la bibliothèque libre."""
        if not raw.strip():
            return None
        try:
            track_id = uuid.UUID(raw.strip())
        except ValueError as error:
            raise RuleViolationError(tr("Ce morceau n'est pas dans la bibliothèque libre.")) from error
        if self._music is None or await self._music.track(track_id) is None:
            raise RuleViolationError(tr("Ce morceau n'est pas dans la bibliothèque libre."))
        return track_id

    async def _story_sound(self, fragment: GenesisFragment) -> StorySoundOut | None:
        if fragment.sound_track_id is None or self._music is None:
            return None
        track = await self._music.track(fragment.sound_track_id)
        if track is None:
            return None
        return StorySoundOut(
            title=track.title, artist=track.artist, credit=track.credit, url=track.url, start=fragment.sound_start
        )

    async def _digest(self, media_id: uuid.UUID) -> str:
        path = await self._media.stored_path(media_id)
        if path is None or not path.exists():
            return ""
        return await asyncio.to_thread(_sha256, path)

    async def _seal(self, genesis: Genesis, fragment: GenesisFragment, media: MediaOut) -> None:
        """Inscrit l'empreinte du fragment sur KHIS Rights. Sans réponse du registre, le fragment reste daté par Diniz :
        poser un fragment n'échoue jamais pour autant."""
        if not self._rights.enabled or not fragment.sha256:
            return
        index = len(await self._geneses.fragments(genesis.id))
        registered = await self._rights.register(
            title=f"Naissance de « {genesis.title} » · story {index}",
            work_type=media.kind.value,
            sha256=fragment.sha256,
            filename="",
            external_id=f"diniz:genesis:{fragment.id}",
        )
        if registered is not None:
            fragment.rights_work_id, fragment.sealed_at = registered.work_id, registered.registered_at
            await self._geneses.save()


def _sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as source:
        for block in iter(lambda: source.read(1 << 20), b""):
            digest.update(block)
    return digest.hexdigest()


def _aware(moment: datetime) -> datetime:
    return moment if moment.tzinfo else moment.replace(tzinfo=UTC)


def _iso(moment: datetime | None) -> str:
    return "" if moment is None else _aware(moment).isoformat()


def _neg(stamp: str) -> float:
    """Pour trier du plus récent au plus ancien."""
    return -datetime.fromisoformat(stamp).timestamp() if stamp else 0.0


def _genesis_out(genesis: Genesis, count: int, last: datetime | None) -> GenesisOut:
    return GenesisOut(
        id=genesis.id,
        title=genesis.title,
        fragments=count,
        content_id=genesis.content_id.hex if genesis.content_id else "",
        created_at=_iso(genesis.created_at),
        last_fragment_at=_iso(last),
    )

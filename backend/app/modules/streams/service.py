"""Les directs : un artiste filme son atelier pour ses abonnés, sans commentaires. La vidéo passe par LiveKit ; ce
service décide qui entre (l'artiste publie, ses abonnés regardent) et prévient ses abonnés quand il commence."""

import base64
import io
import uuid
from datetime import UTC, datetime
from pathlib import Path

from PIL import Image
from sqlalchemy.ext.asyncio import AsyncSession

from app.core.config import Settings
from app.core.errors import NotFoundError, RuleViolationError
from app.core.i18n import tr
from app.core.push import StreamPush, stream_push_of
from app.modules.feed.schemas import CreatorOut
from app.modules.follows.service import FollowService
from app.modules.genesis.schemas import FragmentIn, FragmentOut, GenesisIn
from app.modules.genesis.service import GenesisService
from app.modules.identity.schemas import AccountOut
from app.modules.identity.service import IdentityService
from app.modules.streams import rules
from app.modules.streams.livekit import LiveKitRooms
from app.modules.streams.models import Stream
from app.modules.streams.repository import StreamRepository
from app.modules.streams.schemas import ReplayIn, StreamAccessOut, StreamIn, StreamOut


def _now() -> datetime:
    return datetime.now(UTC)


def _signing_key(text: str) -> str:
    """Une clé publique ML-DSA-65 en base64 (1952 octets), ou rien : le serveur la garde sans pouvoir s'en servir."""
    text = text.strip()
    if not text:
        return ""
    try:
        raw = base64.b64decode(text, validate=True)
    except ValueError:
        raw = b""
    if len(raw) != rules.MLDSA65_PUBLIC_KEY_BYTES:
        raise RuleViolationError(tr("Cette clé de chiffrement est invalide."))
    return text


def _aware(moment: datetime) -> datetime:
    return moment if moment.tzinfo else moment.replace(tzinfo=UTC)


class StreamService:
    def __init__(
        self,
        streams: StreamRepository,
        identity: IdentityService,
        follows: FollowService,
        geneses: GenesisService,
        settings: Settings,
        push: StreamPush | None = None,
    ) -> None:
        self._streams = streams
        self._identity = identity
        self._follows = follows
        self._geneses = geneses
        self._settings = settings
        self._push = push

    @classmethod
    def for_session(cls, session: AsyncSession, settings: Settings) -> "StreamService":
        return cls(
            StreamRepository(session),
            IdentityService.for_session(session),
            FollowService.for_session(session),
            GenesisService.for_session(session, settings),
            settings,
            stream_push_of(session.info),
        )

    @property
    def _rooms(self) -> LiveKitRooms | None:
        if not (self._settings.livekit_url and self._settings.livekit_api_key):
            return None
        return LiveKitRooms(
            self._settings.livekit_url,
            self._settings.livekit_api_key,
            self._settings.livekit_api_secret.get_secret_value(),
        )

    def _require_open(self) -> None:
        if not (self._settings.livekit_url and self._settings.livekit_api_key):
            raise RuleViolationError(tr("Les directs ne sont pas encore ouverts."))

    # ─── L'artiste ───

    async def start(self, me: AccountOut, data: StreamIn) -> StreamAccessOut:
        """Lancer un direct (un seul à la fois : l'ancien s'arrête) ; ses abonnés sont prévenus."""
        self._require_open()
        for old in await self._streams.live_of([me.id], _now() - rules.MAX_LENGTH):
            await self._close(old)
        genesis_id, title = await self._work(me, data)
        stream = await self._streams.add(
            Stream(owner_id=me.id, genesis_id=genesis_id, title=title, signing_key=_signing_key(data.signing_key))
        )
        if self._push is not None:
            followers = await self._follows.followers_of(me.id)
            self._push.stream_started(followers, me.display_name, stream.id.hex, title)
        return self._access(me, stream, me, can_publish=True)

    async def snapshot(self, me: AccountOut, stream_id: uuid.UUID, data: bytes) -> None:
        """Une image du direct en cours, envoyée par l'artiste toutes les dix secondes : la vignette du direct la
        montre. Une seule par direct, remplacée à chaque fois, effacée à la fin."""
        stream = await self._streams.get(stream_id)
        if stream is None or stream.owner_id != me.id or stream.ended_at is not None:
            raise NotFoundError(tr("Ce direct est terminé."))
        if len(data) > rules.SNAPSHOT_MAX_BYTES:
            raise RuleViolationError(tr("Cette image est trop lourde."))
        try:
            with Image.open(io.BytesIO(data)) as image:
                if image.format != "JPEG":
                    raise ValueError
                image.verify()
        except Exception:
            raise RuleViolationError(tr("Cette image est illisible.")) from None
        path = self._snapshot_path(stream.id)
        temporary = path.with_suffix(".part")
        temporary.write_bytes(data)
        temporary.replace(path)

    async def forget_snapshots(self) -> int:
        """Le ménage de chaque heure : la vignette d'un direct terminé, coupé par le suivant ou trop long n'est plus
        servie (un direct coupé par l'app fermée ne dit jamais « fin »). Rend le nombre de vignettes effacées."""
        removed = 0
        for path in Path(self._settings.media_dir).glob("live-*.jpg"):
            try:
                stream_id = uuid.UUID(hex=path.stem.removeprefix("live-"))
            except ValueError:
                continue
            stream = await self._streams.get(stream_id)
            if stream is None or stream.ended_at is not None or _aware(stream.started_at) < _now() - rules.MAX_LENGTH:
                path.unlink(missing_ok=True)
                removed += 1
        return removed

    def _snapshot_path(self, stream_id: uuid.UUID) -> Path:
        return Path(self._settings.media_dir) / f"live-{stream_id.hex}.jpg"

    def _snapshot_url(self, stream: Stream) -> str:
        path = self._snapshot_path(stream.id)
        if stream.ended_at is not None or not path.exists():
            return ""
        return f"{self._settings.media_url_path}/{path.name}?v={int(path.stat().st_mtime)}"

    async def end(self, me: AccountOut, stream_id: uuid.UUID) -> None:
        stream = await self._streams.get(stream_id)
        if stream is None or stream.owner_id != me.id:
            raise NotFoundError(tr("Ce direct n'existe plus."))
        await self._close(stream)
        await self._streams.save()

    async def _close(self, stream: Stream) -> None:
        """Termine un direct : plus annoncé, sa vignette effacée, sa salle LiveKit fermée (tout le monde en sort)."""
        if stream.ended_at is None:
            stream.ended_at = _now()
        self._snapshot_path(stream.id).unlink(missing_ok=True)
        if (rooms := self._rooms) is not None:
            await rooms.close(rules.room_name(stream.id.hex))

    async def sweep(self) -> int:
        """Le ménage de chaque minute : le direct d'un compte suspendu ou effacé se ferme ; dans les autres, qui n'a
        plus le droit de regarder (bloqué, retiré des abonnés, suspendu) sort de la salle. Rend le nombre de sorties."""
        rooms = self._rooms
        if rooms is None:
            return 0
        absent = await self._identity.absent_ids()
        removed = 0
        for stream in await self._streams.all_live(_now() - rules.MAX_LENGTH):
            if stream.owner_id in absent:
                await self._close(stream)
                await self._streams.save()
                continue
            room = rules.room_name(stream.id.hex)
            inside = await rooms.participants(room)
            if not inside:
                continue
            followers = set(await self._follows.followers_of(stream.owner_id))
            for identity in inside:
                try:
                    viewer = uuid.UUID(hex=identity)
                except ValueError:
                    continue
                if viewer == stream.owner_id:
                    continue
                allowed = viewer in followers and viewer not in absent
                if allowed and await self._follows.separated(viewer, stream.owner_id):
                    allowed = False
                if not allowed:
                    await rooms.remove(room, identity)
                    removed += 1
        return removed

    async def replay(self, me: AccountOut, stream_id: uuid.UUID, data: ReplayIn) -> FragmentOut:
        """La rediffusion : l'enregistrement du direct devient une story, rangée avec l'œuvre dont il parlait (une story
        simple sinon, vue 24 h). Une seule par direct : la renvoyer rend la même."""
        stream = await self._streams.get(stream_id)
        if stream is None or stream.owner_id != me.id:
            raise NotFoundError(tr("Ce direct n'existe plus."))
        if stream.replay_fragment_id is not None:
            existing = await self._geneses.fragment_out(me, stream.replay_fragment_id)
            if existing is not None:
                return existing
        fragment = FragmentIn(media_id=data.media_id)
        limit = rules.MAX_LENGTH.total_seconds()
        open_ids = {g.id for g in await self._geneses.mine(me) if not g.content_id}
        if stream.genesis_id is not None and stream.genesis_id in open_ids:
            out = await self._geneses.add_fragment(me, stream.genesis_id, fragment, max_seconds=limit)
        else:
            out = await self._geneses.add_simple(me, fragment, max_seconds=limit)
        stream.replay_fragment_id = out.id
        if stream.ended_at is None:
            stream.ended_at = _now()
        await self._streams.save()
        return out

    async def _work(self, me: AccountOut, data: StreamIn) -> tuple[uuid.UUID | None, str]:
        """L'œuvre en cours dont il parle : une des miennes, une nouvelle, ou aucune."""
        if data.new_title.strip():
            created = await self._geneses.create(me, GenesisIn(title=data.new_title.strip()))
            return created.id, created.title
        if data.genesis_id.strip():
            mine = {str(g.id).replace("-", ""): g for g in await self._geneses.mine(me) if not g.content_id}
            chosen = mine.get(data.genesis_id.strip().replace("-", ""))
            if chosen is None:
                raise NotFoundError(tr("Cette œuvre en cours n'existe plus."))
            return chosen.id, chosen.title
        return None, ""

    # ─── Ses abonnés ───

    async def live(self, viewer: AccountOut) -> list[StreamOut]:
        """Les directs en cours de ceux que je suis (et le mien), le plus récent d'abord."""
        owners = await self._follows.following_of(viewer.id)
        hidden = await self._identity.absent_ids()
        owners = {o for o in owners if o not in hidden} | {viewer.id}
        return [
            await self._out(s, viewer) for s in await self._streams.live_of(list(owners), _now() - rules.MAX_LENGTH)
        ]

    async def join(self, viewer: AccountOut, stream_id: uuid.UUID) -> StreamAccessOut:
        """Entrer dans un direct pour le regarder : réservé à ses abonnés (et à l'artiste)."""
        self._require_open()
        stream = await self._streams.get(stream_id)
        missing = NotFoundError(tr("Ce direct est terminé."))
        if stream is None or stream.ended_at is not None or _aware(stream.started_at) < _now() - rules.MAX_LENGTH:
            raise missing
        # Le direct d'un compte suspendu ou en cours de suppression ne s'ouvre plus, même avec son adresse.
        if stream.owner_id in await self._identity.absent_ids():
            raise missing
        if stream.owner_id != viewer.id:
            follows = viewer.id in await self._follows.followers_of(stream.owner_id)
            if not follows or await self._follows.separated(viewer.id, stream.owner_id):
                raise missing
        owner = await self._identity.get_account(stream.owner_id)
        return self._access(owner, stream, viewer, can_publish=stream.owner_id == viewer.id)

    # ─── Interne ───

    def _access(self, owner: AccountOut, stream: Stream, who: AccountOut, *, can_publish: bool) -> StreamAccessOut:
        token = rules.access_token(
            self._settings.livekit_api_key,
            self._settings.livekit_api_secret.get_secret_value(),
            identity=who.id.hex,
            name=who.display_name,
            room=rules.room_name(stream.id.hex),
            can_publish=can_publish,
            now=_now(),
        )
        out = StreamOut(
            id=stream.id,
            creator=CreatorOut(handle=owner.handle, display_name=owner.display_name, avatar_url=owner.avatar_url),
            title=stream.title,
            started_at=_aware(stream.started_at),
            is_mine=owner.id == who.id,
            signing_key=stream.signing_key,
            snapshot_url=self._snapshot_url(stream),
        )
        return StreamAccessOut(stream=out, url=self._settings.livekit_url, token=token)

    async def _out(self, stream: Stream, viewer: AccountOut) -> StreamOut:
        owner = await self._identity.get_account(stream.owner_id)
        return StreamOut(
            id=stream.id,
            creator=CreatorOut(handle=owner.handle, display_name=owner.display_name, avatar_url=owner.avatar_url),
            title=stream.title,
            started_at=_aware(stream.started_at),
            is_mine=stream.owner_id == viewer.id,
            signing_key=stream.signing_key,
            snapshot_url=self._snapshot_url(stream),
        )

import uuid
from pathlib import Path

from sqlalchemy.ext.asyncio import AsyncSession

from app.core.config import Settings
from app.core.errors import DomainError, NotFoundError
from app.modules.content.schemas import ContentOut
from app.modules.content.service import ContentService
from app.modules.follows.service import FollowService
from app.modules.identity.schemas import AccountOut
from app.modules.identity.service import IdentityService
from app.modules.media.render import probe_duration
from app.modules.media.service import MediaService
from app.modules.sounds.models import Sound
from app.modules.sounds.repository import SoundRepository
from app.modules.sounds.schemas import (
    DEFAULT_SOUND_NAME,
    SOUND_NAME_MAX,
    SoundCardOut,
    SoundOut,
    SoundSort,
    SoundUpdate,
    SoundWorkOut,
)

PAGE_WORKS = 60


class SoundRuleError(DomainError):
    """Une règle de reprise n'est pas respectée : le message dit laquelle."""

    status_code = 422
    code = "regle_son"


class SoundService:
    """Les sons à soi : nés avec une œuvre, repris par d'autres tant qu'ils sont ouverts, le nom de l'auteur sur chaque
    reprise. Un son signalé pour ses droits est coupé partout le temps de l'examen."""

    def __init__(
        self,
        sounds: SoundRepository,
        contents: ContentService,
        media: MediaService,
        identity: IdentityService,
        follows: FollowService | None = None,
    ) -> None:
        self._sounds = sounds
        self._contents = contents
        self._media = media
        self._identity = identity
        self._follows = follows

    @classmethod
    def for_session(cls, session: AsyncSession, settings: Settings) -> "SoundService":
        return cls(
            SoundRepository(session),
            ContentService.for_session(session, settings),
            MediaService.for_session(session, settings),
            IdentityService.for_session(session),
            FollowService.for_session(session),
        )

    async def catalog(self, me: AccountOut, query: str, sort: SoundSort, limit: int) -> list[SoundCardOut]:
        """Les sons ouverts à la reprise (« Sons Diniz ») : les plus repris, les plus récents, ou ceux des comptes que
        je suis ; `query` cherche dans leur nom et l'identifiant de leur auteur."""
        absent = await self._identity.absent_ids()
        # Le son d'un compte absent quitte la liste (il reste sur les œuvres qui l'ont repris).
        found = [s for s in await self._sounds.open_sounds(500) if s.author_id not in absent]
        authors = {sound.author_id: await self._identity.get_account(sound.author_id) for sound in found}
        words = query.strip().lower().lstrip("@")
        if words:
            found = [s for s in found if words in s.name.lower() or words in authors[s.author_id].handle.lower()]
        if sort is SoundSort.FOLLOWING:
            followed = await self._follows.following_among(me.id, list(authors)) if self._follows else set()
            found = [s for s in found if s.author_id in followed]
        uses = await self._sounds.reuse_counts([s.id for s in found])
        if sort is SoundSort.POPULAR:
            found.sort(key=lambda s: uses.get(s.id, 0), reverse=True)
        cards = []
        for sound in found:
            origin = await self._origin(sound)
            if origin is None:
                continue
            author = authors[sound.author_id]
            cards.append(
                SoundCardOut(
                    id=sound.id,
                    name=sound.name,
                    author_handle=author.handle,
                    author_avatar_url=author.avatar_url,
                    url=(await self._media.get(sound.media_id)).url,
                    duration=await self._duration(sound),
                    uses=uses.get(sound.id, 0),
                    cover_url=self.cover(origin),
                    is_track=bool(origin.habillage),
                )
            )
            if len(cards) >= limit:
                break
        return cards

    @staticmethod
    def cover(work: ContentOut) -> str:
        """La pochette d'un son : l'image de son œuvre d'origine (la couverture d'une vidéo)."""
        return work.media.poster_url or work.media.url

    async def _origin(self, sound: Sound) -> ContentOut | None:
        try:
            return await self._contents.get(sound.content_id)
        except NotFoundError:
            return None

    async def _duration(self, sound: Sound) -> float:
        """La durée d'un son, mesurée une fois puis gardée."""
        known = await self._sounds.duration(sound.id)
        if known is not None:
            return known
        path = await self._media.stored_path(sound.media_id)
        seconds = await probe_duration(path) if path else 0.0
        if seconds > 0:
            await self._sounds.set_duration(sound.id, seconds)
        return seconds

    async def page(self, me: AccountOut, sound_id: uuid.UUID) -> SoundOut:
        sound = await self._visible(sound_id, me.id)
        author = await self._identity.visible(sound.author_id)  # absent : « Compte supprimé », sans lien
        works = []
        origin_first = sorted(
            await self._sounds.carriers(sound.id, PAGE_WORKS), key=lambda link: link.content_id != sound.content_id
        )
        for link in origin_first:
            try:
                work = await self._contents.get(link.content_id)
            except NotFoundError:
                continue
            creator = await self._identity.present(work.creator_id)
            if creator is None:
                continue
            works.append(SoundWorkOut(content=work, creator_handle=creator.handle, creator_name=creator.display_name))
        media = await self._media.get(sound.media_id)
        origin = await self._origin(sound)
        return SoundOut(
            id=sound.id,
            name=sound.name,
            author_handle=author.handle,
            author_name=author.display_name,
            author_avatar_url=author.avatar_url,
            url=media.url,
            duration=await self._duration(sound),
            is_open=sound.is_open,
            is_mine=sound.author_id == me.id,
            origin_id=sound.content_id,
            works=works,
            works_count=len(works),
            uses=(await self._sounds.reuse_counts([sound.id])).get(sound.id, 0),
            cover_url=self.cover(origin) if origin else "",
            is_track=bool(origin.habillage) if origin else False,
        )

    async def update(self, me: AccountOut, sound_id: uuid.UUID, data: SoundUpdate) -> SoundOut:
        """Ouvrir ou fermer mon son (pour la suite : les œuvres déjà publiées restent), le renommer."""
        sound = await self._sounds.get(sound_id)
        if sound is None or sound.author_id != me.id:
            raise NotFoundError("Ce son n'existe pas ou n'est pas à toi.")
        sound.is_open = data.is_open
        if data.name.strip():
            sound.name = data.name.strip()[:SOUND_NAME_MAX]
        await self._sounds.save()
        return await self.page(me, sound_id)

    async def usable(self, author_id: uuid.UUID, sound_id: uuid.UUID) -> Path:
        """Le fichier d'un son qu'on reprend : il existe, n'est pas coupé, et il est ouvert (ou c'est le mien)."""
        sound = await self._visible(sound_id, author_id)
        if not sound.is_open and sound.author_id != author_id:
            raise SoundRuleError("Ce son n'est plus ouvert à la reprise.")
        path = await self._media.stored_path(sound.media_id)
        if path is None:
            raise NotFoundError("Ce son n'existe plus.")
        return path

    async def born(
        self, author_id: uuid.UUID, content_id: uuid.UUID, media_id: uuid.UUID, name: str, is_open: bool
    ) -> Sound:
        """Un son à soi, publié pour la première fois avec cette œuvre."""
        return await self._sounds.create(
            Sound(
                author_id=author_id,
                content_id=content_id,
                media_id=media_id,
                name=(name.strip() or DEFAULT_SOUND_NAME)[:SOUND_NAME_MAX],
                is_open=is_open,
            )
        )

    async def reused(self, content_id: uuid.UUID, sound_ids: list[uuid.UUID]) -> None:
        """Une œuvre qui reprend des sons : chacun garde le nom de son auteur sur elle."""
        for sound_id in sound_ids:
            await self._sounds.link(content_id, sound_id)

    async def _visible(self, sound_id: uuid.UUID, viewer_id: uuid.UUID) -> Sound:
        sound = await self._sounds.get(sound_id)
        if sound is None:
            raise NotFoundError("Ce son n'existe pas.")
        if await self._sounds.moderation(sound.id) is not None:
            raise NotFoundError("Ce son est coupé le temps d'un examen.")
        return sound

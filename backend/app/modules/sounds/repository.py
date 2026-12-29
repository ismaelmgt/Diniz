import uuid

from sqlalchemy import delete, func, select
from sqlalchemy.ext.asyncio import AsyncSession

from app.modules.sounds.models import ContentSound, Sound, SoundDuration, SoundModeration


class SoundRepository:
    def __init__(self, session: AsyncSession) -> None:
        self._session = session

    async def get(self, sound_id: uuid.UUID) -> Sound | None:
        return await self._session.get(Sound, sound_id)

    async def create(self, sound: Sound) -> Sound:
        """Un son naît avec son œuvre d'origine, qui le porte."""
        self._session.add(sound)
        await self._session.flush()
        self._session.add(ContentSound(content_id=sound.content_id, sound_id=sound.id))
        await self._session.commit()
        return sound

    async def link(self, content_id: uuid.UUID, sound_id: uuid.UUID) -> None:
        if await self._session.get(ContentSound, (content_id, sound_id)) is None:
            self._session.add(ContentSound(content_id=content_id, sound_id=sound_id))
            await self._session.commit()

    async def carried(self, content_id: uuid.UUID) -> list[tuple[Sound, ContentSound]]:
        """Les sons que porte une œuvre, dans l'ordre où ils sont posés (un seul, le plus souvent)."""
        rows = await self._session.execute(
            select(Sound, ContentSound)
            .join(ContentSound, ContentSound.sound_id == Sound.id)
            .where(ContentSound.content_id == content_id)
            .order_by(ContentSound.created_at)
        )
        return [(row[0], row[1]) for row in rows]

    async def carriers(self, sound_id: uuid.UUID, limit: int) -> list[ContentSound]:
        """Les œuvres qui portent ce son et n'en ont pas perdu le nom, les plus récentes d'abord."""
        rows = await self._session.scalars(
            select(ContentSound)
            .where(ContentSound.sound_id == sound_id, ContentSound.detached.is_(False))
            .order_by(ContentSound.created_at.desc())
            .limit(limit)
        )
        return list(rows)

    async def reuses_of(self, author_id: uuid.UUID, limit: int) -> list[tuple[ContentSound, Sound]]:
        """Les œuvres qui reprennent un de mes sons (pas ses œuvres d'origine), les plus récentes d'abord."""
        rows = await self._session.execute(
            select(ContentSound, Sound)
            .join(Sound, ContentSound.sound_id == Sound.id)
            .where(Sound.author_id == author_id, ContentSound.content_id != Sound.content_id)
            .order_by(ContentSound.created_at.desc())
            .limit(limit)
        )
        return [(row[0], row[1]) for row in rows]

    async def detach(self, content_id: uuid.UUID, author_id: uuid.UUID) -> bool:
        """Retirer mon nom d'une œuvre qui reprend un de mes sons : elle reste, sans lien vers moi."""
        found = False
        for link, _ in await self.reuses_of(author_id, 1000):
            if link.content_id == content_id and not link.detached:
                link.detached = True
                found = True
        await self._session.commit()
        return found

    async def open_sounds(self, limit: int) -> list[Sound]:
        """Les sons ouverts à la reprise et pas coupés par un examen, les plus récents d'abord."""
        rows = await self._session.scalars(
            select(Sound)
            .outerjoin(SoundModeration, SoundModeration.sound_id == Sound.id)
            .where(Sound.is_open.is_(True), SoundModeration.sound_id.is_(None))
            .order_by(Sound.created_at.desc())
            .limit(limit)
        )
        return list(rows)

    async def reuse_counts(self, sound_ids: list[uuid.UUID]) -> dict[uuid.UUID, int]:
        """Combien d'œuvres reprennent chaque son (son œuvre d'origine non comprise)."""
        if not sound_ids:
            return {}
        rows = await self._session.execute(
            select(ContentSound.sound_id, func.count())
            .join(Sound, Sound.id == ContentSound.sound_id)
            .where(
                ContentSound.sound_id.in_(sound_ids),
                ContentSound.detached.is_(False),
                ContentSound.content_id != Sound.content_id,
            )
            .group_by(ContentSound.sound_id)
        )
        return {row[0]: int(row[1]) for row in rows}

    async def duration(self, sound_id: uuid.UUID) -> float | None:
        row = await self._session.get(SoundDuration, sound_id)
        return row.seconds if row else None

    async def set_duration(self, sound_id: uuid.UUID, seconds: float) -> None:
        if await self._session.get(SoundDuration, sound_id) is None:
            self._session.add(SoundDuration(sound_id=sound_id, seconds=seconds))
            await self._session.commit()

    async def moderation(self, sound_id: uuid.UUID) -> str | None:
        row = await self._session.get(SoundModeration, sound_id)
        return row.state if row else None

    async def set_moderation(self, sound_id: uuid.UUID, state: str | None) -> None:
        await self._session.execute(delete(SoundModeration).where(SoundModeration.sound_id == sound_id))
        if state is not None:
            self._session.add(SoundModeration(sound_id=sound_id, state=state))
        await self._session.commit()

    async def save(self) -> None:
        await self._session.commit()

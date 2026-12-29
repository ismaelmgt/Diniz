import uuid
from datetime import UTC, datetime

from sqlalchemy import delete, select
from sqlalchemy.ext.asyncio import AsyncSession

from app.modules.music.models import ContentMusicCredit, MusicTrack


class MusicRepository:
    def __init__(self, session: AsyncSession) -> None:
        self._session = session

    async def get(self, track_id: uuid.UUID) -> MusicTrack | None:
        return await self._session.get(MusicTrack, track_id)

    async def remember(self, tracks: list[MusicTrack]) -> None:
        """Garde (ou met à jour) les morceaux trouvés : leur crédit et leur adresse, pour les retrouver à la
        publication."""
        for track in tracks:
            known = await self._session.get(MusicTrack, track.id)
            if known is None:
                self._session.add(track)
            else:
                known.title, known.artist, known.license = track.title, track.artist, track.license
                known.source_url, known.audio_url, known.duration = track.source_url, track.audio_url, track.duration
                known.genre, known.updated_at = track.genre, datetime.now(UTC)
        await self._session.commit()

    async def credits(self, content_id: uuid.UUID) -> list[MusicTrack]:
        rows = await self._session.execute(
            select(MusicTrack)
            .join(ContentMusicCredit, ContentMusicCredit.track_id == MusicTrack.id)
            .where(ContentMusicCredit.content_id == content_id)
            .order_by(ContentMusicCredit.position)
        )
        return list(rows.scalars().all())

    async def set_credits(self, content_id: uuid.UUID, track_ids: list[uuid.UUID]) -> None:
        await self._session.execute(delete(ContentMusicCredit).where(ContentMusicCredit.content_id == content_id))
        for position, track_id in enumerate(dict.fromkeys(track_ids)):
            self._session.add(ContentMusicCredit(content_id=content_id, track_id=track_id, position=position))
        await self._session.commit()

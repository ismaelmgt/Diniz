import uuid

from sqlalchemy import select
from sqlalchemy.exc import IntegrityError
from sqlalchemy.ext.asyncio import AsyncSession

from app.modules.screening.models import MediaScan, ScreenedImage


class MediaScanRepository:
    def __init__(self, session: AsyncSession) -> None:
        self._session = session

    async def add_all(self, scans: list[MediaScan]) -> None:
        self._session.add_all(scans)
        await self._session.commit()

    async def scanned_with(self, media_ids: list[uuid.UUID], version: str) -> set[uuid.UUID]:
        """Parmi ces médias, ceux déjà examinés par cette version des détecteurs."""
        if not media_ids:
            return set()
        rows = await self._session.scalars(
            select(MediaScan.media_id).where(MediaScan.media_id.in_(media_ids), MediaScan.version == version)
        )
        return set(rows.all())

    async def of_media(self, media_id: uuid.UUID) -> list[MediaScan]:
        rows = await self._session.scalars(
            select(MediaScan).where(MediaScan.media_id == media_id).order_by(MediaScan.scanned_at)
        )
        return list(rows.all())


class ScreenedImageRepository:
    """Les images déjà examinées, par empreinte : de quoi ne jamais renvoyer la même au service d'examen."""

    def __init__(self, session: AsyncSession) -> None:
        self._session = session

    async def known(self, fingerprints: set[str], version: str) -> dict[str, dict[str, float]]:
        """Les classes des images déjà examinées par cette version des détecteurs, par empreinte."""
        if not fingerprints:
            return {}
        rows = await self._session.scalars(
            select(ScreenedImage).where(ScreenedImage.version == version, ScreenedImage.fingerprint.in_(fingerprints))
        )
        return {row.fingerprint: dict(row.classes) for row in rows.all()}

    async def remember(self, classes: dict[str, dict[str, float]], version: str) -> None:
        if not classes:
            return
        already = await self.known(set(classes), version)
        self._session.add_all(
            ScreenedImage(fingerprint=mark, version=version, classes=found)
            for mark, found in classes.items()
            if mark not in already
        )
        try:
            await self._session.commit()
        except IntegrityError:  # retenue entre-temps par un autre examen : rien à faire
            await self._session.rollback()

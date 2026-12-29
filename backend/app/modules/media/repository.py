import uuid
from datetime import datetime

from sqlalchemy import and_, delete, exists, func, or_, select
from sqlalchemy.ext.asyncio import AsyncSession

from app.modules.media.models import MediaAsset, MediaExtra, MediaRendition, MediaTexts, UploadSession


class MediaRepository:
    def __init__(self, session: AsyncSession) -> None:
        self._session = session

    async def add(self, asset: MediaAsset) -> MediaAsset:
        self._session.add(asset)
        await self._session.commit()
        await self._session.refresh(asset)
        return asset

    async def many(self, media_ids: list[uuid.UUID]) -> list[MediaAsset]:
        if not media_ids:
            return []
        return list(await self._session.scalars(select(MediaAsset).where(MediaAsset.id.in_(media_ids))))

    async def get(self, media_id: uuid.UUID) -> MediaAsset | None:
        return await self._session.get(MediaAsset, media_id)

    async def remove(self, asset: MediaAsset) -> None:
        await self._session.execute(delete(MediaExtra).where(MediaExtra.media_id == asset.id))
        await self._session.execute(delete(MediaRendition).where(MediaRendition.media_id == asset.id))
        await self._session.delete(asset)
        await self._session.commit()

    async def extra(self, media_id: uuid.UUID) -> MediaExtra | None:
        return await self._session.get(MediaExtra, media_id)

    async def set_extra(self, extra: MediaExtra) -> None:
        await self._session.merge(extra)
        await self._session.commit()

    async def rendition(self, media_id: uuid.UUID) -> MediaRendition | None:
        return await self._session.get(MediaRendition, media_id)

    async def set_rendition(self, rendition: MediaRendition) -> None:
        await self._session.merge(rendition)
        await self._session.commit()

    async def awaiting_renditions(self, limit: int) -> list[MediaAsset]:
        """Photos et vidéos sans versions légères, les plus récentes d'abord (une nouvelle œuvre passe avant le
        rattrapage des anciennes). Les fichiers bruts d'un envoi par morceaux n'en ont pas besoin : ce sont les
        sources d'un brouillon, que le rendu remplace par un nouveau média, sauf s'ils sont montrés tels quels."""
        query = (
            select(MediaAsset)
            .where(
                MediaAsset.kind.in_(("image", "video")),
                or_(
                    and_(
                        ~exists().where(MediaRendition.media_id == MediaAsset.id),
                        ~exists().where(UploadSession.media_id == MediaAsset.id),
                    ),
                    # Demandées pour un fichier envoyé montré tel quel (une story).
                    exists().where(MediaRendition.media_id == MediaAsset.id, MediaRendition.state == "attente"),
                ),
            )
            .order_by(MediaAsset.created_at.desc())
            .limit(limit)
        )
        return list(await self._session.scalars(query))

    async def texts(self, media_id: uuid.UUID) -> MediaTexts | None:
        return await self._session.get(MediaTexts, media_id)

    async def set_texts(self, texts: MediaTexts) -> None:
        await self._session.merge(texts)
        await self._session.commit()

    async def add_upload(self, upload: UploadSession) -> UploadSession:
        self._session.add(upload)
        await self._session.commit()
        await self._session.refresh(upload)
        return upload

    async def upload(self, upload_id: uuid.UUID) -> UploadSession | None:
        return await self._session.get(UploadSession, upload_id)

    async def finished_upload(self, owner_id: uuid.UUID, sha256: str, mime: str) -> UploadSession | None:
        """Le même fichier déjà reçu de la même personne : il n'est stocké qu'une fois."""
        query = select(UploadSession).where(
            UploadSession.owner_id == owner_id,
            UploadSession.sha256 == sha256,
            UploadSession.mime == mime,
            UploadSession.state == "pret",
        )
        return (await self._session.scalars(query.limit(1))).first()

    async def stored_bytes(self, owner_id: uuid.UUID) -> int:
        """Ce que ce compte occupe : ses médias gardés, et ses envois encore en cours (réservés)."""
        kept = await self._session.scalar(
            select(func.sum(MediaAsset.size_bytes)).where(MediaAsset.owner_id == owner_id)
        )
        pending = await self._session.scalar(
            select(func.sum(UploadSession.size)).where(
                UploadSession.owner_id == owner_id, UploadSession.state == "en_envoi"
            )
        )
        return int(kept or 0) + int(pending or 0)

    async def sent_since(self, owner_id: uuid.UUID, since: datetime) -> int:
        """Ce que ce compte a envoyé depuis `since` : médias reçus, et envois commencés (finis ou non)."""
        kept = await self._session.scalar(
            select(func.sum(MediaAsset.size_bytes)).where(
                MediaAsset.owner_id == owner_id, MediaAsset.created_at >= since
            )
        )
        pending = await self._session.scalar(
            select(func.sum(UploadSession.size)).where(
                UploadSession.owner_id == owner_id,
                UploadSession.state == "en_envoi",
                UploadSession.created_at >= since,
            )
        )
        return int(kept or 0) + int(pending or 0)

    async def stale_uploads(self, before: datetime) -> list[UploadSession]:
        query = select(UploadSession).where(UploadSession.state != "pret", UploadSession.updated_at < before)
        return list(await self._session.scalars(query))

    async def remove_upload(self, upload: UploadSession) -> None:
        await self._session.delete(upload)
        await self._session.commit()

    async def save(self) -> None:
        await self._session.commit()

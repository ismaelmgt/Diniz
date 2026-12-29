import uuid
import zipfile
from typing import BinaryIO, cast

from sqlalchemy.ext.asyncio import AsyncSession

from app.core.config import Settings
from app.core.errors import DomainError, NotFoundError, RuleViolationError
from app.core.i18n import tr
from app.modules.content.schemas import ContentCreate
from app.modules.content.service import ContentService
from app.modules.identity.schemas import AccountOut
from app.modules.imports import instagram
from app.modules.imports.models import ImportItem
from app.modules.imports.repository import ImportRepository
from app.modules.imports.schemas import ImportItemOut, ImportPublishIn, ImportPublishOut, ImportSummaryOut
from app.modules.media.service import MediaService, QuotaExceededError

SOURCE = "instagram"


class InvalidArchiveError(DomainError):
    status_code = 422
    code = "archive_invalide"


class ImportService:
    """Import des publications d'une archive Instagram : on liste, le créateur choisit et publie."""

    def __init__(
        self, imports: ImportRepository, media: MediaService, contents: ContentService, settings: Settings
    ) -> None:
        self._imports = imports
        self._media = media
        self._contents = contents
        self._settings = settings

    @classmethod
    def for_session(cls, session: AsyncSession, settings: Settings) -> "ImportService":
        return cls(
            ImportRepository(session),
            MediaService.for_session(session, settings),
            ContentService.for_session(session, settings),
            settings,
        )

    async def import_instagram(self, account: AccountOut, archive: BinaryIO) -> ImportSummaryOut:
        try:
            with zipfile.ZipFile(archive) as zipped:
                media = instagram.read(zipped)
                if not media:
                    raise InvalidArchiveError("Aucune photo ni vidéo de publication dans cette archive Instagram.")
                known = await self._known(account)
                added = already = unsupported = postponed = 0
                reason: str | None = None
                for post in media:
                    if post.path in known:
                        already += 1
                        continue
                    if reason is not None:
                        # L'espace est atteint : la suite viendra avec un prochain envoi de l'archive.
                        postponed += 1
                        continue
                    assets = []
                    for file in post.files:
                        if file.mime is None:
                            continue
                        try:
                            with zipped.open(file.path) as source:
                                assets.append(await self._media.upload(account.id, file.mime, cast(BinaryIO, source)))
                        except QuotaExceededError as full:
                            reason = full.message
                            break
                        except DomainError:
                            continue
                    if reason is not None:
                        # Une publication à moitié importée ne reste pas : ses premiers médias sont effacés.
                        for asset in assets:
                            await self._media.discard(asset.id)
                        postponed += 1
                        continue
                    if not assets:
                        unsupported += 1
                        continue
                    await self._imports.add(
                        ImportItem(
                            account_id=account.id,
                            source=SOURCE,
                            source_key=post.path,
                            media_id=assets[0].id,
                            extra_media_ids=",".join(a.id.hex for a in assets[1:]),
                            caption=post.caption,
                            taken_at=post.taken_at,
                            dated=post.dated,
                        )
                    )
                    known.add(post.path)
                    added += 1
        except zipfile.BadZipFile:
            raise InvalidArchiveError("Ce fichier n'est pas une archive .zip lisible.") from None
        return ImportSummaryOut(
            added=added,
            already_imported=already,
            unsupported=unsupported,
            postponed=postponed,
            postponed_reason=reason or "",
            items=await self.pending(account),
        )

    async def _known(self, account: AccountOut) -> set[str]:
        """Publications à ne pas reproposer : en attente, ou publiées et toujours sur Diniz.

        Une publication écartée, ou dont l'œuvre a été supprimée, revient si l'on renvoie l'archive.
        """
        items = await self._imports.all_for(account.id, SOURCE)
        alive = await self._contents.existing([i.content_id for i in items if i.content_id])
        keep = {i.source_key for i in items if not i.done or (i.content_id is not None and i.content_id in alive)}
        await self._imports.forget([i for i in items if i.source_key not in keep])
        return keep

    async def pending(self, account: AccountOut) -> list[ImportItemOut]:
        return [
            ImportItemOut(
                id=item.id,
                media=await self._media.get(item.media_id),
                gallery=[await self._media.get(m) for m in _media_ids(item)],
                caption=item.caption,
                suggested_title=instagram.suggested_title(item.caption, item.taken_at, dated=item.dated),
                taken_at=item.taken_at,
            )
            for item in await self._imports.pending(account.id)
        ]

    async def publish(self, account: AccountOut, data: ImportPublishIn) -> ImportPublishOut:
        open_domains = self._settings.open_domains
        items = []
        for choice in data.choices:
            if choice.domain and open_domains and choice.domain not in open_domains:
                raise RuleViolationError(tr("Le salon {domain} n'est pas encore ouvert.", domain=choice.domain))
            item = await self._imports.get(account.id, choice.item_id)
            if item is None:
                raise NotFoundError("Cette publication n'est plus dans ta liste d'import.")
            items.append((item, choice))
        for item, choice in items:
            ids = _media_ids(item)
            published = await self._contents.publish(
                account.id,
                ContentCreate(domain=choice.domain, title=choice.title, media_id=ids[0], extra_media_ids=ids[1:]),
                imported_from=SOURCE,
                original_date=item.taken_at if item.dated else None,
            )
            await self._imports.mark_done(item, published.id)
        return ImportPublishOut(published=len(items))

    async def discard(self, account: AccountOut, item_id: uuid.UUID) -> None:
        item = await self._imports.get(account.id, item_id)
        if item is None:
            raise NotFoundError("Cette publication n'est plus dans ta liste d'import.")
        await self._imports.mark_done(item)


def _media_ids(item: ImportItem) -> list[uuid.UUID]:
    return [item.media_id] + [uuid.UUID(m) for m in item.extra_media_ids.split(",") if m]

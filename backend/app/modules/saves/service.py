import uuid

from sqlalchemy.ext.asyncio import AsyncSession

from app.core.config import Settings
from app.core.errors import NotFoundError, RuleViolationError
from app.core.i18n import tr
from app.modules.content.schemas import ContentOut
from app.modules.content.service import ContentService
from app.modules.feed.schemas import FeedItem
from app.modules.feed.service import FeedService
from app.modules.identity.schemas import AccountOut
from app.modules.media.schemas import MediaKind
from app.modules.saves.models import SaveCollection
from app.modules.saves.repository import SaveRepository
from app.modules.saves.schemas import CollectionIn, CollectionOut, SavedOverviewOut, SaveStateOut

MAX_COLLECTIONS = 50


class SaveService:
    """Enregistrements privés : « Tous mes enregistrements » et des collections, comme des playlists.

    Personne d'autre ne les voit, pas même l'auteur ; rien n'est compté publiquement.
    """

    def __init__(self, saves: SaveRepository, contents: ContentService, feed: FeedService) -> None:
        self._saves = saves
        self._contents = contents
        self._feed = feed

    @classmethod
    def for_session(cls, session: AsyncSession, settings: Settings) -> "SaveService":
        return cls(
            SaveRepository(session),
            ContentService.for_session(session, settings),
            FeedService.for_session(session, settings),
        )

    async def saved_ids(self, me: AccountOut) -> list[uuid.UUID]:
        return [s.content_id for s in await self._saves.saved(me.id)]

    async def saved_works(self, me: AccountOut) -> list[FeedItem]:
        return await self._items(me, await self.saved_ids(me))

    async def state(self, me: AccountOut, content_id: uuid.UUID) -> SaveStateOut:
        saved = await self._saves.find(me.id, content_id) is not None
        return SaveStateOut(saved=saved, collection_ids=await self._saves.collections_with(me.id, content_id))

    async def save(self, me: AccountOut, content_id: uuid.UUID) -> None:
        await self._contents.get(content_id)  # l'œuvre doit exister
        await self._saves.save(me.id, content_id)

    async def adopt(self, account_id: uuid.UUID, content_id: uuid.UUID) -> None:
        """Range une œuvre dans « Tous mes enregistrements » d'un compte (reprise d'anciens enregistrements)."""
        await self._saves.save(account_id, content_id)

    async def unsave(self, me: AccountOut, content_id: uuid.UUID) -> None:
        """Retire l'œuvre de « Tous mes enregistrements » et de toutes mes collections."""
        await self._saves.unsave(me.id, content_id)

    async def overview(self, me: AccountOut) -> SavedOverviewOut:
        ids = await self.saved_ids(me)
        existing = await self._contents.existing(ids)
        alive = [i for i in ids if i in existing]
        return SavedOverviewOut(
            total=len(alive),
            cover_urls=await self._covers(alive),
            collections=[await self._collection_out(c) for c in await self._saves.collections(me.id)],
        )

    async def create(self, me: AccountOut, data: CollectionIn) -> CollectionOut:
        if len(await self._saves.collections(me.id)) >= MAX_COLLECTIONS:
            raise RuleViolationError(tr("{n} collections au plus.", n=MAX_COLLECTIONS))
        collection = await self._saves.add_collection(SaveCollection(account_id=me.id, name=data.name.strip()))
        return await self._collection_out(collection)

    async def rename(self, me: AccountOut, collection_id: uuid.UUID, data: CollectionIn) -> CollectionOut:
        collection = await self._mine(me, collection_id)
        collection.name = data.name.strip()
        await self._saves.save_changes()
        return await self._collection_out(collection)

    async def delete(self, me: AccountOut, collection_id: uuid.UUID) -> None:
        """La collection disparaît ; ses œuvres restent dans « Tous mes enregistrements »."""
        await self._saves.delete_collection(await self._mine(me, collection_id))

    async def collection_works(self, me: AccountOut, collection_id: uuid.UUID) -> list[FeedItem]:
        collection = await self._mine(me, collection_id)
        return await self._items(me, [i.content_id for i in await self._saves.items(collection.id)])

    async def add(self, me: AccountOut, collection_id: uuid.UUID, content_id: uuid.UUID) -> None:
        """Range l'œuvre dans la collection ; elle est aussi enregistrée dans « Tous mes enregistrements »."""
        collection = await self._mine(me, collection_id)
        await self.save(me, content_id)
        await self._saves.add_item(collection.id, content_id)

    async def remove(self, me: AccountOut, collection_id: uuid.UUID, content_id: uuid.UUID) -> None:
        collection = await self._mine(me, collection_id)
        await self._saves.remove_item(collection.id, content_id)

    async def _mine(self, me: AccountOut, collection_id: uuid.UUID) -> SaveCollection:
        collection = await self._saves.collection(collection_id)
        if collection is None or collection.account_id != me.id:
            raise NotFoundError("Cette collection n'existe pas.")
        return collection

    async def _collection_out(self, collection: SaveCollection) -> CollectionOut:
        ids = [i.content_id for i in await self._saves.items(collection.id)]
        existing = await self._contents.existing(ids)
        alive = [i for i in ids if i in existing]
        return CollectionOut(
            id=collection.id, name=collection.name, works_count=len(alive), cover_urls=await self._covers(alive)
        )

    async def _covers(self, ids: list[uuid.UUID]) -> list[str]:
        """Jusqu'à 4 vignettes : le premier média de chaque œuvre, photo ou vidéo (l'app en tire la première image)."""
        covers: list[str] = []
        for content in await self._contents_of(ids[:4]):
            first = next((m for m in content.gallery if m.kind in (MediaKind.IMAGE, MediaKind.VIDEO)), None)
            if first is not None:
                covers.append(first.url)
        return covers

    async def _contents_of(self, ids: list[uuid.UUID]) -> list[ContentOut]:
        existing = await self._contents.existing(ids)
        return [await self._contents.get(i) for i in ids if i in existing]

    async def _items(self, me: AccountOut, ids: list[uuid.UUID]) -> list[FeedItem]:
        return await self._feed.items(await self._contents_of(ids), viewer=me)

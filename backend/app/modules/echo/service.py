import uuid

from sqlalchemy.ext.asyncio import AsyncSession

from app.core.config import Settings
from app.core.errors import NotFoundError, RuleViolationError
from app.core.i18n import tr
from app.modules.aura.service import AuraService
from app.modules.content.schemas import ContentOut, ReplyCreate
from app.modules.content.service import ContentService
from app.modules.echo.repository import EchoSaveRepository
from app.modules.echo.schemas import (
    EchoCardOut,
    EchoGalleryItemOut,
    EchoNodeOut,
    EchoStepOut,
    EchoTreeOut,
    EchoWorkOut,
)
from app.modules.feed.schemas import CreatorOut
from app.modules.feed.service import FeedService
from app.modules.follows.service import FollowService
from app.modules.identity.schemas import AccountOut
from app.modules.identity.service import IdentityService
from app.modules.saves.service import SaveService


class EchoService:
    """L'infini : le fil d'un artiste. Seul l'auteur d'une œuvre la continue, d'un art à l'autre, et ainsi de suite.

    Une œuvre peut avoir plusieurs suites, comme des histoires alternatives : chacune est un chemin à choisir pour qui
    regarde, toujours tracé par le même créateur. Les suites ne paraissent que dans l'infini ; l'aura reste celle de
    chaque œuvre, avec les règles habituelles.
    """

    def __init__(
        self,
        contents: ContentService,
        aura: AuraService,
        feed: FeedService,
        identity: IdentityService,
        follows: FollowService,
        saves: EchoSaveRepository,
    ) -> None:
        self._contents = contents
        self._aura = aura
        self._feed = feed
        self._identity = identity
        self._follows = follows
        self._saves = saves

    @classmethod
    def for_session(cls, session: AsyncSession, settings: Settings) -> "EchoService":
        return cls(
            ContentService.for_session(session, settings),
            AuraService.for_session(session, settings),
            FeedService.for_session(session, settings),
            IdentityService.for_session(session),
            FollowService.for_session(session),
            EchoSaveRepository(session),
        )

    async def reply(self, me: AccountOut, parent_id: uuid.UUID, data: ReplyCreate) -> EchoWorkOut:
        """Continuer une de mes œuvres : une suite, sans texte, dans l'art de mon choix. Seul l'auteur continue."""
        continuation = await self.continue_work(me, parent_id, data)
        return await self.work(continuation.id, me)

    async def continue_work(self, me: AccountOut, parent_id: uuid.UUID, data: ReplyCreate) -> ContentOut:
        """La suite elle-même, sans la relire : avec l'examen automatique, elle naît « en attente », invisible jusqu'à
        son verdict (le studio le pose aussitôt)."""
        parent = await self._contents.get_for(me, parent_id)  # privée : seuls ses abonnés y répondent
        if parent.creator_id != me.id:
            raise RuleViolationError("Seul l'auteur d'une œuvre peut la continuer.")
        return await self._contents.publish_reply(me.id, parent.id, data)

    async def mothers(self, viewer: AccountOut | None, limit: int) -> list[EchoWorkOut]:
        """Les œuvres de départ des fils, celle continuée le plus récemment d'abord."""
        muted, set_aside = await self._feed.set_aside(viewer)
        found = []
        for mother_id in await self._contents.echo_mothers(limit):
            if mother_id in set_aside:
                continue
            view = await self._view(mother_id, viewer)
            if view is not None and view.work.content.creator_id not in muted:
                found.append(view)
        return found

    async def gallery(self, viewer: AccountOut | None, limit: int) -> list[EchoGalleryItemOut]:
        """La galerie de l'infini : une pile par fil, celui continué le plus récemment d'abord."""
        hidden = await self._hidden(viewer)
        # Les artistes masqués et les fils « pas pour moi » quittent aussi la galerie.
        muted, set_aside = await self._feed.set_aside(viewer)
        hidden |= muted
        mothers = []
        for mother_id in await self._contents.echo_mothers(limit):
            mother = await self._existing(mother_id) if mother_id not in set_aside else None
            if mother is not None and mother.creator_id not in hidden:
                mothers.append(mother)
        # Les fils des artistes que je suis : leur rangée en tête de la galerie.
        followed = (
            await self._follows.following_among(viewer.id, list({m.creator_id for m in mothers})) if viewer else set()
        )
        piles = []
        for mother in mothers:
            pile = await self._pile(mother)
            pile.following = mother.creator_id in followed
            piles.append(pile)
        return piles

    async def work(self, content_id: uuid.UUID, viewer: AccountOut | None) -> EchoWorkOut:
        view = await self._view(content_id, viewer)
        if view is None:
            raise NotFoundError("Cette œuvre n'existe pas.")
        return view

    async def of_creator(self, handle: str, viewer: AccountOut | None, limit: int = 60) -> list[EchoGalleryItemOut]:
        """La section Échos d'un profil : ses fils, une pile par œuvre de départ, le plus récemment continué d'abord.

        Mêmes règles que sa vitrine : un profil privé ne les montre qu'à ses abonnés acceptés.
        """
        account = await self._identity.get_visible_by_handle(handle.lower())
        if viewer is not None and await self._follows.has_blocked(account.id, viewer.id):
            raise NotFoundError(tr("Aucun compte « {handle} ».", handle=handle.lower()))
        is_me = viewer is not None and viewer.id == account.id
        blocked = viewer is not None and await self._follows.has_blocked(viewer.id, account.id)
        following = viewer is not None and await self._follows.is_following(viewer.id, account.id)
        if blocked or (account.is_private and not (is_me or following)):
            return []
        piles = []
        for mother_id in await self._contents.echo_mothers(500):
            mother = await self._existing(mother_id)
            if mother is not None and mother.creator_id == account.id:
                piles.append(await self._pile(mother))
                if len(piles) >= limit:
                    break
        return piles

    async def tree(self, content_id: uuid.UUID, viewer: AccountOut | None = None) -> EchoTreeOut:
        """Le plan du fil auquel appartient cette œuvre : le départ, puis chaque chemin jusqu'au bout. Les cartes
        passent par `_hidden` : le fil d'un compte absent (ou bloqué) n'existe pas pour le lecteur."""
        hidden = await self._hidden(viewer)
        root_id = await self._contents.thread_root(content_id)
        root = await self._existing(root_id)
        if root is None or root.creator_id in hidden:
            raise NotFoundError("Ce fil n'existe plus.")
        links = await self._contents.thread(root_id)
        children: dict[uuid.UUID, list[uuid.UUID]] = {}
        for child, parent, _ in links:
            children.setdefault(parent, []).append(child)
        labels = _labels(root_id, children)
        nodes: list[EchoNodeOut] = []

        async def visit(node_id: uuid.UUID, parent_id: uuid.UUID | None, depth: int) -> None:
            content = await self._existing(node_id)
            if content is None or content.creator_id in hidden:
                return
            nodes.append(
                EchoNodeOut(
                    card=await self._card(content),
                    parent_id=str(parent_id) if parent_id else "",
                    depth=depth,
                    label=labels[node_id],
                )
            )
            for child in children.get(node_id, []):
                await visit(child, node_id, depth + 1)

        await visit(root_id, None, 0)
        return EchoTreeOut(root_id=root_id, nodes=nodes)

    async def hand_over_saves(self, saves: SaveService) -> int:
        """Une œuvre de l'infini s'enregistre comme toute œuvre : les anciens échos enregistrés rejoignent
        « Tous mes enregistrements » de leur compte. Rend le nombre d'enregistrements repris."""
        taken = await self._saves.take_all()
        for account_id, content_id in taken:
            if await self._existing(content_id) is not None:
                await saves.adopt(account_id, content_id)
        return len(taken)

    async def save(self, me: AccountOut, content_id: uuid.UUID) -> None:
        await self._contents.get(content_id)
        await self._saves.add(me.id, content_id)

    async def unsave(self, me: AccountOut, content_id: uuid.UUID) -> None:
        await self._saves.remove(me.id, content_id)

    async def saved(self, me: AccountOut, limit: int = 200) -> list[EchoCardOut]:
        """Mes échos enregistrés (privés), le dernier d'abord."""
        ids = await self._saves.saved(me.id, limit)
        still = await self._contents.existing(ids)
        hidden = await self._hidden(me)
        cards = []
        for content_id in ids:
            if content_id not in still:
                continue
            content = await self._contents.get(content_id)
            if content.creator_id not in hidden:
                cards.append(await self._card(content))
        return cards

    async def _pile(self, mother: ContentOut) -> EchoGalleryItemOut:
        """Une pile : l'œuvre de départ dessus, ses suites qui dépassent derrière, le chemin des arts."""
        arts, node = [mother.domain], mother
        for _ in range(4):
            newest = await self._contents.replies_to(node.id, 1)
            if not newest:
                break
            node = newest[0]
            arts.append(node.domain)
        links = await self._contents.thread(mother.id)
        children: dict[uuid.UUID, int] = {}
        depth_of = {mother.id: 0}
        for child, parent, _ in links:
            children[parent] = children.get(parent, 0) + 1
            depth_of[child] = depth_of.get(parent, 0) + 1
        return EchoGalleryItemOut(
            card=await self._card(mother),
            title=_first_line(mother.title),
            echoes=len(links),
            arts=arts,
            under=[r.media for r in await self._contents.replies_to(mother.id, 3)],
            aura=(await self._aura.summaries([mother.id]))[mother.id],
            branches=sum(n - 1 for n in children.values() if n > 1),
            depth=max(depth_of.values()),
            last_at=max(at for _, _, at in links).isoformat() if links else "",
        )

    async def _view(self, content_id: uuid.UUID, viewer: AccountOut | None) -> EchoWorkOut | None:
        content = await self._existing(content_id)
        if content is None:
            return None
        items = await self._feed.items([content], viewer=viewer)
        if not items:
            return None
        _, parent_id = await self._contents.reply_parent(content.id)
        mother: list[EchoCardOut] = []
        if parent_id is not None:
            parent = await self._existing(parent_id)
            if parent is not None:
                mother = [await self._card(parent)]
        # Ses suites : les chemins que l'artiste a ouverts depuis cette œuvre, la plus récente d'abord.
        replies = [await self._card(r) for r in await self._contents.replies_to(content.id)]
        saved = viewer is not None and await self._saves.is_saved(viewer.id, content.id)
        mine = viewer is not None and viewer.id == content.creator_id
        return EchoWorkOut(
            work=items[0],
            mother=mother,
            replies=replies,
            saved=saved,
            path=await self._path(content.id),
            continue_block=await self._contents.continuation_block(content.id) if mine else "",
        )

    async def _path(self, content_id: uuid.UUID) -> list[EchoStepOut]:
        """Le fil d'Ariane : du départ jusqu'à cette œuvre, chaque étape avec son nom."""
        root_id = await self._contents.thread_root(content_id)
        if root_id == content_id and not await self._contents.replies_to(content_id, 1):
            return []
        children: dict[uuid.UUID, list[uuid.UUID]] = {}
        parent_of: dict[uuid.UUID, uuid.UUID] = {}
        for child, parent, _ in await self._contents.thread(root_id):
            children.setdefault(parent, []).append(child)
            parent_of[child] = parent
        labels = _labels(root_id, children)
        steps, node = [], content_id
        while True:
            steps.append(EchoStepOut(id=node, label=labels.get(node, "")))
            if node not in parent_of:
                break
            node = parent_of[node]
        return list(reversed(steps))

    async def _existing(self, content_id: uuid.UUID) -> ContentOut | None:
        try:
            return await self._contents.get(content_id)
        except NotFoundError:
            return None

    async def _hidden(self, viewer: AccountOut | None) -> set[uuid.UUID]:
        """Comptes absents, et ceux que le lecteur a bloqués ou qui l'ont bloqué."""
        hidden = await self._identity.absent_ids()
        if viewer is not None:
            hidden |= await self._follows.hidden_for(viewer.id)
        # Un compte privé ne montre son Infinite qu'à ses abonnés.
        return hidden | await self._follows.closed_to(viewer.id if viewer else None)

    async def _card(self, content: ContentOut) -> EchoCardOut:
        creator = await self._identity.get_account(content.creator_id)
        return EchoCardOut(
            id=content.id,
            media=content.media,
            domain=content.domain,
            creator=CreatorOut(handle=creator.handle, display_name=creator.display_name, avatar_url=creator.avatar_url),
        )


def _labels(root_id: uuid.UUID, children: dict[uuid.UUID, list[uuid.UUID]]) -> dict[uuid.UUID, str]:
    """Le nom de chaque œuvre d'un fil : « Départ », puis « Suite n », et « Suite n · B » quand l'œuvre continuée a
    plusieurs suites (A la plus ancienne)."""
    labels = {root_id: "Départ"}
    frontier, depth = [root_id], 0
    while frontier:
        depth += 1
        next_level = []
        for parent in frontier:
            kids = children.get(parent, [])
            for index, kid in enumerate(kids):
                labels[kid] = f"Suite {depth}" + (f" · {chr(65 + index % 26)}" if len(kids) > 1 else "")
                next_level.append(kid)
        frontier = next_level
    return labels


def _first_line(text: str) -> str:
    return text.strip().split("\n")[0][:80]

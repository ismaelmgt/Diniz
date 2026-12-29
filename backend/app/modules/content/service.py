import json
import uuid
from datetime import datetime

from sqlalchemy.ext.asyncio import AsyncSession

from app.core.config import Settings
from app.core.errors import NotFoundError, RuleViolationError
from app.core.i18n import tr
from app.modules.content.models import Content, ContentCredit
from app.modules.content.repository import ContentRepository
from app.modules.content.schemas import (
    ContentBrief,
    ContentCreate,
    ContentOut,
    ContentUpdate,
    CreditIn,
    CreditOut,
    ModerationState,
    PageIn,
    PendingCreditOut,
    RemixLineOut,
    RemixOfOut,
    ReplyCreate,
    SoundStampOut,
    WorkDigest,
)
from app.modules.follows.service import FollowService
from app.modules.identity.schemas import AccountOut
from app.modules.identity.service import IdentityService
from app.modules.media.schemas import MediaKind
from app.modules.media.service import MediaService
from app.modules.music.service import MusicService
from app.modules.notifications.service import NotificationService
from app.modules.screening.gate import Gate
from app.modules.sounds.repository import SoundRepository
from app.shared.domains import ArtDomain

# Le plafond d'un fil de l'Infinite (l'utilisateur, 2026-11-24) : sans lui, un fil pouvait grandir sans fin.
INFINITE_MAX_SUITES = 10  # suites directes d'une même œuvre
INFINITE_MAX_DEPTH = 50  # œuvres d'affilée, du départ jusqu'au bout d'un chemin
INFINITE_MAX_WORKS = 200  # œuvres d'un fil, départ compris


class ContentService:
    def __init__(
        self,
        contents: ContentRepository,
        media: MediaService,
        follows: FollowService,
        notifications: NotificationService,
        identity: IdentityService,
        music: MusicService | None = None,
        sounds: SoundRepository | None = None,
        screening: bool = False,
        gate: Gate | None = None,
    ) -> None:
        # Les textes modifiés après publication passent le même examen qu'à la publication.
        self._gate = gate
        # L'examen automatique est actif : une œuvre naît « en attente », invisible jusqu'à son examen.
        self._screening = screening
        self._music = music
        self._sounds = sounds
        self._identity = identity
        self._contents = contents
        self._media = media
        self._follows = follows
        self._notifications = notifications

    @classmethod
    def for_session(cls, session: AsyncSession, settings: Settings) -> "ContentService":
        return cls(
            ContentRepository(session),
            MediaService.for_session(session, settings),
            FollowService.for_session(session),
            NotificationService.for_session(session),
            IdentityService.for_session(session),
            MusicService.for_session(session, settings),
            SoundRepository(session),
            screening=settings.screening_enabled,
            gate=Gate(settings),
        )

    async def publish(
        self,
        creator_id: uuid.UUID,
        data: ContentCreate,
        *,
        imported_from: str = "",
        original_date: datetime | None = None,
    ) -> ContentOut:
        content = await self._add_work(creator_id, data, imported_from=imported_from, original_date=original_date)
        await self._notifications.work_published(
            creator_id, await self._follows.followers_of(creator_id), content.id, content.title
        )
        return await self._out(content)

    async def _add_work(
        self,
        creator_id: uuid.UUID,
        data: ContentCreate,
        *,
        imported_from: str = "",
        original_date: datetime | None = None,
        battle_id: uuid.UUID | None = None,
    ) -> Content:
        """Une œuvre, publication ou suite de l'infini : ses médias, son texte, son habillage et ses crédits."""
        sound_id = await self._checked_media(creator_id, [data.media_id, *data.extra_media_ids], data.sound_media_id)
        if data.habillage:
            # Un morceau seul : son son, et une seule image (sa photo ou l'étiquette à son titre).
            if sound_id is None or data.extra_media_ids:
                raise RuleViolationError("Un morceau seul a son son et une seule photo.")
            if (await self._media.owned_by(data.media_id, creator_id)).kind is not MediaKind.IMAGE:
                raise RuleViolationError("La photo d'un morceau seul doit être une image.")
        content = await self._contents.add(
            Content(
                creator_id=creator_id,
                domain=data.domain,
                title=data.title.strip(),
                alt_text=data.alt_text.strip(),
                media_id=data.media_id,
                sound_media_id=sound_id,
                imported_from=imported_from,
                original_date=original_date,
                battle_id=battle_id,
                remix_open=data.remix_open,
                battle_open=data.battle_open,
                remix_of_id=await self._remix_source(creator_id, data.remix_of),
            )
        )
        if pages := data.all_pages():
            # Un texte mis en page : ses pages partent telles quelles, sa couverture est le premier média.
            if data.extra_media_ids or data.habillage:
                raise RuleViolationError("Un texte est fait de pages seules, sans autre média.")
            first, more = pages[0], pages[1:]
            await self._contents.set_page(
                content.id,
                first.layout,
                first.paper,
                first.heading.strip(),
                first.body.rstrip(),
                json.dumps(
                    [
                        p.model_copy(update={"heading": p.heading.strip(), "body": p.body.rstrip()}).model_dump()
                        for p in more
                    ]
                ),
            )
        if data.extra_media_ids:
            await self._contents.add_media(content.id, data.extra_media_ids)
        if data.habillage:
            await self._contents.set_dress(content.id, data.habillage)
        if data.credits:
            await self._contents.update(content, content.title, await self._credits(data.credits))
        if self._screening:
            await self._contents.set_moderation(content.id, ModerationState.PENDING.value)
        return content

    async def _checked_media(
        self, creator_id: uuid.UUID, media_ids: list[uuid.UUID], sound_media_id: str
    ) -> uuid.UUID | None:
        """Les médias sont à l'auteur ; un son se pose sur la publication, jamais dans le carrousel."""
        for media_id in media_ids:
            if (await self._media.owned_by(media_id, creator_id)).kind is MediaKind.AUDIO:
                raise RuleViolationError("Un son se pose sur la publication, pas dans le carrousel.")
        if not sound_media_id:
            return None
        try:
            sound_id = uuid.UUID(sound_media_id)
        except ValueError as error:
            raise NotFoundError("Ce son n'existe pas.") from error
        if (await self._media.owned_by(sound_id, creator_id)).kind is not MediaKind.AUDIO:
            raise RuleViolationError("Le son d'une publication doit être un fichier audio.")
        return sound_id

    async def publish_reply(self, creator_id: uuid.UUID, parent_id: uuid.UUID, data: ReplyCreate) -> ContentOut:
        """Continuer une œuvre dans l'infini : une œuvre comme une autre, texte facultatif.

        Elle vit dans l'infini : ni dans les fils, ni dans l'atelier de son auteur.
        """
        parent = await self._contents.get(parent_id)
        if parent is None:
            raise NotFoundError("Cette œuvre n'existe pas.")
        if parent.battle_id:
            raise RuleViolationError("Une participation de battle ne reçoit pas de réponse.")
        if block := await self.continuation_block(parent.id):
            raise RuleViolationError(block)
        content = await self._add_work(creator_id, data)
        await self._contents.add_reply(content.id, parent.id)
        return await self._out(content)

    async def continuation_block(self, parent_id: uuid.UUID) -> str:
        """Pourquoi on ne peut plus continuer cette œuvre (le plafond de son fil) ; vide si on peut."""
        if len(await self._contents.reply_children([parent_id])) >= INFINITE_MAX_SUITES:
            return tr(
                "Cette œuvre a déjà {count} suites : continue l'une d'elles, ou lance un nouveau fil.",
                count=INFINITE_MAX_SUITES,
            )
        depth, current = 1, parent_id
        while depth <= INFINITE_MAX_DEPTH:
            link = await self._contents.reply(current)
            if link is None or link.parent_id is None:
                break
            depth, current = depth + 1, link.parent_id
        if depth >= INFINITE_MAX_DEPTH:
            return tr(
                "Ce fil a atteint {count} œuvres de profondeur : lance un nouveau fil avec une nouvelle œuvre.",
                count=INFINITE_MAX_DEPTH,
            )
        if 1 + await self.chain_size(current, cap=INFINITE_MAX_WORKS) >= INFINITE_MAX_WORKS:
            return tr(
                "Ce fil a atteint {count} œuvres : lance un nouveau fil avec une nouvelle œuvre.",
                count=INFINITE_MAX_WORKS,
            )
        return ""

    async def reply_parent(self, content_id: uuid.UUID) -> tuple[bool, uuid.UUID | None]:
        """(c'est une réponse, l'œuvre à laquelle elle répond — vide si celle-ci a été supprimée)."""
        link = await self._contents.reply(content_id)
        return (link is not None, link.parent_id if link else None)

    async def replies_to(self, parent_id: uuid.UUID, limit: int = 60) -> list[ContentOut]:
        return [await self._out(c) for c in await self._contents.replies_to(parent_id, limit)]

    async def echo_mothers(self, limit: int) -> list[uuid.UUID]:
        return await self._contents.echo_mothers(limit)

    async def thread(self, root_id: uuid.UUID, cap: int = 500) -> list[tuple[uuid.UUID, uuid.UUID, datetime]]:
        """Toutes les suites d'un fil, niveau par niveau : (suite, œuvre continuée, date), la plus ancienne d'abord."""
        links: list[tuple[uuid.UUID, uuid.UUID, datetime]] = []
        frontier, seen = [root_id], {root_id}
        while frontier and len(links) < cap:
            level = [link for link in await self._contents.thread_links(frontier) if link[0] not in seen]
            seen.update(link[0] for link in level)
            links.extend(level)
            frontier = [link[0] for link in level]
        return links[:cap]

    async def thread_root(self, content_id: uuid.UUID) -> uuid.UUID:
        """Le départ du fil auquel appartient cette œuvre (elle-même si elle ne continue rien)."""
        current, seen = content_id, {content_id}
        while True:
            link = await self._contents.reply(current)
            if link is None or link.parent_id is None or link.parent_id in seen:
                return current
            current = link.parent_id
            seen.add(current)

    async def chain_size(self, mother_id: uuid.UUID, cap: int = 999) -> int:
        """Le nombre d'œuvres qui répondent, de près ou de loin, à cette œuvre."""
        count, frontier, seen = 0, [mother_id], {mother_id}
        while frontier and count < cap:
            children = [c for c in await self._contents.reply_children(frontier) if c not in seen]
            seen.update(children)
            count += len(children)
            frontier = children
        return min(count, cap)

    async def replies_by(self, creator_id: uuid.UUID, limit: int) -> list[ContentOut]:
        return [await self._out(c) for c in await self._contents.replies_by(creator_id, limit)]

    async def publish_entry(self, creator_id: uuid.UUID, data: ContentCreate, battle_id: uuid.UUID) -> ContentOut:
        """Une participation de battle faite dans le studio : une œuvre comme une autre, anonyme jusqu'à la fin du
        duel. Les abonnés ne sont pas prévenus : ce serait dire qui l'a faite."""
        return await self._out(await self._add_work(creator_id, data, battle_id=battle_id))

    async def publish_battle_entry(
        self, creator_id: uuid.UUID, battle_id: uuid.UUID, domain: ArtDomain, title: str, media_id: uuid.UUID
    ) -> ContentOut:
        await self._media.owned_by(media_id, creator_id)
        content = await self._contents.add(
            Content(
                creator_id=creator_id, domain=domain.value, title=title.strip(), media_id=media_id, battle_id=battle_id
            )
        )
        if self._screening:
            await self._contents.set_moderation(content.id, ModerationState.PENDING.value)
        return await self._out(content)

    async def get(self, content_id: uuid.UUID) -> ContentOut:
        """Une œuvre visible. Masquée ou retirée par la modération, elle n'existe plus pour personne."""
        content = await self._contents.get(content_id)
        if content is None or await self._contents.moderation_state(content_id) is not None:
            raise NotFoundError("Cette œuvre n'existe pas.")
        return await self._out(content)

    async def get_for(self, viewer: AccountOut | None, content_id: uuid.UUID) -> ContentOut:
        """Une œuvre, pour qui la lit : celle d'un compte privé n'existe que pour lui et ses abonnés, celle de qui
        m'a bloqué (ou que j'ai bloqué) n'existe plus pour moi."""
        content = await self.get(content_id)
        viewer_id = viewer.id if viewer else None
        # Une participation à une battle reste publique : le compte privé en a été prévenu en participant.
        private_closed = not content.battle_id and not await self._follows.can_see_works_of(
            viewer_id, content.creator_id
        )
        if private_closed or (viewer_id is not None and await self._follows.separated(viewer_id, content.creator_id)):
            raise NotFoundError("Cette œuvre n'existe pas.")
        return content

    # ─── Modération (appelée par le module moderation seulement) ───

    async def for_moderation(self, content_id: uuid.UUID) -> tuple[ContentOut, ModerationState | None]:
        """L'œuvre telle quelle, même masquée ou retirée, et son état."""
        content = await self._contents.get(content_id)
        if content is None:
            raise NotFoundError("Cette œuvre n'existe pas.")
        state = await self._contents.moderation_state(content_id)
        return await self._out(content), ModerationState(state) if state else None

    async def set_moderation(self, content_id: uuid.UUID, state: ModerationState | None) -> None:
        """Masquer, retirer, ou rendre (None) une œuvre. Rien n'est effacé."""
        if await self._contents.get(content_id) is None:
            raise NotFoundError("Cette œuvre n'existe pas.")
        await self._contents.set_moderation(content_id, state.value if state else None)

    async def pending_ids(self) -> set[uuid.UUID]:
        """Les œuvres qui attendent l'examen automatique (invisibles jusque-là)."""
        return await self._contents.in_moderation_state(ModerationState.PENDING.value)

    async def set_warning(self, content_id: uuid.UUID, kind: str | None) -> None:
        """Flouter une œuvre derrière un avertissement (« nudite », « violence », « sensible »), ou le lever (None)."""
        if await self._contents.get(content_id) is None:
            raise NotFoundError("Cette œuvre n'existe pas.")
        await self._contents.set_warning(content_id, kind)

    async def removed_ids(self) -> set[uuid.UUID]:
        """Œuvres retirées par la modération : leur aura est gelée (ni comptée, ni effacée, tant qu'un recours peut
        les rendre). Une œuvre seulement masquée garde la sienne : elle n'est pas encore jugée."""
        return await self._contents.in_moderation_state(ModerationState.REMOVED.value)

    async def recent(
        self, limit: int, domain: ArtDomain | None = None, with_continuations: bool = False
    ) -> list[ContentOut]:
        items = await self._contents.recent(limit, domain.value if domain else None, with_continuations)
        return [await self._out(c) for c in items]

    async def recent_ids(
        self, limit: int, domain: ArtDomain | None = None, with_continuations: bool = False
    ) -> list[tuple[uuid.UUID, str]]:
        """Les œuvres récentes en (identifiant, salon), la plus récente d'abord : classer sans tout lire."""
        return await self._contents.recent_ids(limit, domain.value if domain else None, with_continuations)

    async def recent_briefs(self, limit: int, *, with_replies: bool = False) -> list[ContentBrief]:
        """Les œuvres récentes en fiches légères (hors suites de l'infini, sauf `with_replies`) : les candidats d'un
        fil, ou d'un audit."""
        return [self._brief(row) for row in await self._contents.briefs(limit=limit, with_replies=with_replies)]

    async def briefs_by_creators(self, creator_ids: list[uuid.UUID], limit: int) -> list[ContentBrief]:
        """Les œuvres de ces créateurs en fiches légères, les plus récentes d'abord : le fil Abonnements."""
        if not creator_ids:
            return []
        return [self._brief(row) for row in await self._contents.briefs(creators=creator_ids, limit=limit)]

    async def briefs(self, content_ids: list[uuid.UUID]) -> dict[uuid.UUID, ContentBrief]:
        """Ces œuvres en fiches légères ; une œuvre supprimée ou masquée n'y est pas."""
        if not content_ids:
            return {}
        return {row[0]: self._brief(row) for row in await self._contents.briefs(ids=content_ids)}

    # ─── Remix ───

    async def remix_original(self, viewer: AccountOut, content_id: uuid.UUID) -> ContentOut:
        """L'œuvre qu'on veut remixer, si on le peut : visible, d'un autre, ouverte au remix, pas une participation
        anonyme à une battle."""
        original = await self.get_for(viewer, content_id)
        if original.creator_id == viewer.id:
            raise RuleViolationError(tr("On ne remixe pas sa propre œuvre : continue-la plutôt."))
        if not original.remix_open:
            raise RuleViolationError(tr("Son artiste n'a pas ouvert cette œuvre au remix."))
        if original.battle_id:
            raise RuleViolationError(tr("Une œuvre en battle ne se remixe pas."))
        return original

    async def _remix_source(self, creator_id: uuid.UUID, content_id: uuid.UUID | None) -> uuid.UUID | None:
        """À la publication d'un remix : l'œuvre d'origine existe encore et reste ouverte au remix."""
        if content_id is None:
            return None
        original = await self._contents.get(content_id)
        if original is None or original.creator_id == creator_id:
            raise NotFoundError(tr("L'œuvre remixée n'existe plus."))
        if not original.remix_open:
            raise RuleViolationError(tr("Son artiste a fermé cette œuvre au remix."))
        return original.id

    async def _remix_of(self, content: Content) -> RemixOfOut | None:
        """Le crédit d'un remix : l'œuvre d'origine et son artiste. L'œuvre partie, le crédit part avec elle."""
        return await self.remix_card(content.remix_of_id)

    async def remix_card(self, content_id: uuid.UUID | None) -> RemixOfOut | None:
        """« Remix de @artiste · titre » pour cette œuvre d'origine ; `None` si elle n'existe plus."""
        if content_id is None:
            return None
        original = await self._contents.get(content_id)
        if original is None:
            return None
        artist = await self._identity.present(original.creator_id)
        return RemixOfOut(
            content_id=original.id,
            handle=artist.handle if artist else "",
            display_name=artist.display_name if artist else tr("Compte supprimé"),
            title=original.title.split("\n")[0][:80],
        )

    async def remixes(self, viewer: AccountOut | None, content_id: uuid.UUID) -> list[RemixLineOut]:
        """« Remixée par » : les remix d'une œuvre que ce lecteur peut voir, les plus récents d'abord."""
        await self.get_for(viewer, content_id)
        found = []
        for remix in await self._contents.remixes_of(content_id):
            try:
                work = await self.get_for(viewer, remix.id)
            except NotFoundError:
                continue
            author = await self._identity.present(work.creator_id)
            if author is None:
                continue  # l'œuvre d'un compte absent ne s'affiche plus
            found.append(
                RemixLineOut(
                    content_id=work.id,
                    title=work.title.split("\n")[0][:80],
                    thumbnail_url=work.media.url,
                    handle=author.handle,
                    display_name=author.display_name,
                    created_at=work.created_at,
                )
            )
        return found

    async def remixes_received(self, creator_id: uuid.UUID, limit: int) -> list[ContentOut]:
        """Les remix de mes œuvres, pour mes Mentions."""
        return [await self._out(c) for c in await self._contents.remixes_received(creator_id, limit)]

    async def set_remix_open(self, owner: AccountOut, content_id: uuid.UUID, open_: bool) -> ContentOut:
        """Ouvrir ou fermer mon œuvre au remix (les remix déjà publiés restent, avec mon nom)."""
        content = await self._owned(owner, content_id)
        content.remix_open = open_
        await self._contents.save()
        return await self._out(content)

    async def set_battle_open(self, owner: AccountOut, content_id: uuid.UUID, open_: bool) -> ContentOut:
        """Ouvrir ou fermer mon œuvre aux battles."""
        content = await self._owned(owner, content_id)
        content.battle_open = open_
        await self._contents.save()
        return await self._out(content)

    async def close_to_battles(self, content_id: uuid.UUID) -> None:
        """Son artiste l'a retirée d'un duel : Diniz ne la remet plus en battle."""
        content = await self._contents.get(content_id)
        if content is not None and content.battle_open:
            content.battle_open = False
            await self._contents.save()

    async def battle_candidates(self, domain: str, limit: int = 200) -> list[ContentBrief]:
        """Les œuvres d'un salon que Diniz peut mettre en duel, les plus récentes d'abord."""
        return [
            ContentBrief(id=i, creator_id=c, domain=domain, created_at=t)
            for i, c, t in await self._contents.battle_candidates(domain, limit)
        ]

    async def battle_entry_ids(self, battle_id: uuid.UUID) -> list[uuid.UUID]:
        """Les œuvres visibles d'une battle : le budget d'aura d'un spectateur se partage entre elles."""
        return await self._contents.battle_entry_ids(battle_id)

    async def many(self, content_ids: list[uuid.UUID]) -> list[ContentOut]:
        """Ces œuvres, dans l'ordre demandé ; une œuvre supprimée ou masquée est sautée."""
        out = []
        for content_id in content_ids:
            try:
                out.append(await self.get(content_id))
            except NotFoundError:
                continue
        return out

    @staticmethod
    def _brief(row: tuple[uuid.UUID, uuid.UUID, str, datetime, uuid.UUID | None]) -> ContentBrief:
        return ContentBrief(id=row[0], creator_id=row[1], domain=row[2], created_at=row[3], battle_id=row[4])

    # ─── Lectures par lots (cartes de talents) : quelques requêtes, quel que soit le nombre de comptes ───

    async def digests(self, contents: list[Content]) -> list[WorkDigest]:
        credits = await self._contents.credits_of([c.id for c in contents])
        media = await self._media.thumbnails([c.media_id for c in contents])
        out = []
        for content in contents:
            url, kind = media.get(content.media_id, ("", None))
            out.append(
                WorkDigest(
                    id=content.id,
                    creator_id=content.creator_id,
                    domain=content.domain,
                    created_at=content.created_at,
                    media_url=url,
                    media_kind=kind.value if kind else "",
                    credit_ids=[c.account_id for c in credits[content.id] if c.status != "declined"],
                )
            )
        return out

    async def visible_digests(self, content_ids: list[uuid.UUID]) -> dict[uuid.UUID, WorkDigest]:
        """Ces œuvres, si elles sont visibles (`get` ne les refuserait pas)."""
        return {
            d.id: d for d in await self.digests(await self._contents.visible_many(list(dict.fromkeys(content_ids))))
        }

    async def recent_digests(self, creator_ids: list[uuid.UUID], limit: int) -> dict[uuid.UUID, list[WorkDigest]]:
        """`by_creator` pour plusieurs comptes, en quelques requêtes."""
        found = await self._contents.by_creators(creator_ids, limit)
        digests = {d.id: d for d in await self.digests([c for works in found.values() for c in works])}
        return {creator: [digests[c.id] for c in works] for creator, works in found.items()}

    async def collaboration_digests(
        self, account_ids: list[uuid.UUID], limit: int = 50
    ) -> dict[uuid.UUID, list[WorkDigest]]:
        """`collaborations` pour plusieurs comptes, en quelques requêtes, dans le même ordre : ses œuvres qui
        créditent quelqu'un (crédit confirmé), puis celles où on le crédite et qu'il a confirmées."""
        own = await self._contents.by_creators(account_ids, limit)
        credited = await self._contents.credited_many(account_ids, limit)
        everything = {c.id: c for works in (*own.values(), *credited.values()) for c in works}
        credits = await self._contents.credits_of(list(everything))
        digests = {d.id: d for d in await self.digests(list(everything.values()))}
        result = {}
        for account_id in account_ids:
            confirmed = [c for c in own[account_id] if any(x.status == "confirmed" for x in credits[c.id])]
            found = [*confirmed, *credited[account_id]]
            found.sort(key=lambda c: c.created_at, reverse=True)
            result[account_id] = [digests[c.id] for c in found[:limit]]
        return result

    async def ids_by_creator(self, creator_id: uuid.UUID) -> list[uuid.UUID]:
        """Toutes les œuvres d'un compte, même les suites et les œuvres retirées (fin d'un compte)."""
        return await self._contents.ids_by_creator(creator_id)

    async def by_creator(self, creator_id: uuid.UUID, limit: int) -> list[ContentOut]:
        return [await self._out(c) for c in await self._contents.by_creator(creator_id, limit)]

    async def update(self, owner: AccountOut, content_id: uuid.UUID, data: ContentUpdate) -> ContentOut:
        content = await self._owned(owner, content_id)
        title = data.title.strip()
        alt_text = content.alt_text if data.alt_text is None else data.alt_text.strip()
        changed = [new for new, old in ((title, content.title), (alt_text, content.alt_text)) if new != old]
        if self._gate is not None and (refusal := await self._gate.text_refusal(*changed)):
            raise RuleViolationError(refusal)
        content.alt_text = alt_text
        await self._contents.update(content, title, await self._credits(data.credits))
        return await self._out(content)

    async def collaborations(self, account_id: uuid.UUID, limit: int = 50) -> list[tuple[ContentOut, str]]:
        """Œuvres faites à plusieurs : les siennes qui créditent quelqu'un, et celles où on la crédite + rôle."""
        found: list[tuple[ContentOut, str]] = []
        # Seuls les crédits confirmés comptent : personne ne s'invente ni ne prête une collaboration.
        for content in await self._contents.by_creator(account_id, limit):
            if any(c.status == "confirmed" for c in await self._contents.credits(content.id)):
                found.append((await self._out(content), "création"))
        for content in await self._contents.credited(account_id, limit):
            role = next(
                (
                    c.role
                    for c in await self._contents.credits(content.id)
                    if c.account_id == account_id and c.status == "confirmed"
                ),
                "",
            )
            found.append((await self._out(content), role))
        found.sort(key=lambda pair: pair[0].created_at, reverse=True)
        return found[:limit]

    async def set_salon(self, owner: AccountOut, content_id: uuid.UUID, domain: str) -> ContentOut:
        content = await self._owned(owner, content_id)
        await self._contents.set_domain(content, domain)
        return await self._out(content)

    async def _credits(self, credits: list[CreditIn]) -> list[tuple[uuid.UUID, str]]:
        """Crédits saisis (@identifiant, rôle) : chaque personne doit exister."""
        resolved = []
        for credit in credits:
            person = await self._identity.get_visible_by_handle(credit.handle.strip().lstrip("@").lower())
            resolved.append((person.id, credit.role.strip()))
        return resolved

    async def delete(self, owner: AccountOut, content_id: uuid.UUID) -> None:
        """Suppression simple ; les modules qui en dépendent (battles, appels, aura) sont consultés avant."""
        await self._contents.delete(await self._owned(owner, content_id))

    async def confirm_team_credits(self, content_id: uuid.UUID, account_ids: set[uuid.UUID]) -> int:
        """L'œuvre d'un projet : ses membres ont accepté d'y travailler, leur crédit est confirmé d'office.

        Rend le nombre de crédits confirmés. Les autres crédits restent à confirmer par leurs titulaires.
        """
        confirmed = 0
        for credit in await self._contents.credits(content_id):
            if credit.account_id in account_ids and credit.status == "pending":
                credit.status = "confirmed"
                confirmed += 1
        await self._contents.save()
        return confirmed

    async def pending_credits(self, me: AccountOut) -> list[PendingCreditOut]:
        """Œuvres où l'on me crédite, en attente de ma confirmation (pas celles d'un compte absent)."""
        found = []
        for credit in await self._contents.pending_credits(me.id):
            content = await self._contents.get(credit.content_id)
            if content is None:
                continue
            by = await self._identity.present(content.creator_id)
            if by is None:
                continue
            found.append(
                PendingCreditOut(
                    id=credit.id,
                    content_id=content.id,
                    title=content.title.split("\n")[0][:80],
                    thumbnail_url=(await self._media.get(content.media_id)).url,
                    role=credit.role,
                    by_handle=by.handle,
                    by_name=by.display_name,
                )
            )
        return found

    async def answer_credit(self, me: AccountOut, credit_id: uuid.UUID, accept: bool) -> None:
        """Confirmer un crédit (il compte sur ma face Pro) ou le refuser (il disparaît de l'œuvre)."""
        credit = await self._contents.credit(credit_id)
        if credit is None or credit.account_id != me.id or credit.status != "pending":
            raise NotFoundError("Ce crédit n'attend plus de réponse.")
        credit.status = "confirmed" if accept else "declined"
        await self._contents.save()

    async def credits_for_export(self, content_id: uuid.UUID) -> list[CreditOut]:
        """Les crédits d'une œuvre tels qu'ils ont été posés, pour l'archive de son créateur (export RGPD) : sans la
        règle des absents, qui ne vaut que pour ce qui est montré aux autres."""
        out = []
        for credit in await self._contents.credits(content_id):
            if credit.status == "declined":
                continue
            try:
                person = await self._identity.get_account(credit.account_id)
            except NotFoundError:
                continue
            out.append(
                CreditOut(
                    handle=person.handle,
                    display_name=person.display_name,
                    avatar_url=person.avatar_url,
                    role=credit.role,
                    confirmed=credit.status == "confirmed",
                )
            )
        return out

    async def credits_received(self, account_id: uuid.UUID, limit: int) -> list[tuple[ContentCredit, datetime]]:
        """Les crédits que j'ai reçus (pas ceux refusés), avec la date de l'œuvre : pour mes Mentions."""
        return await self._contents.credits_received(account_id, limit)

    async def withdraw_credit(self, me: AccountOut, content_id: uuid.UUID) -> None:
        """Retirer mon nom des crédits d'une œuvre d'un autre (confirmé ou non) : il n'y paraît plus, l'œuvre reste."""
        mine = [c for c in await self._contents.credits(content_id) if c.account_id == me.id and c.status != "declined"]
        if not mine:
            raise NotFoundError("Cette œuvre ne te crédite pas.")
        for credit in mine:
            credit.status = "declined"
        await self._contents.save()

    async def confirmed_credit_ids(self, content_id: uuid.UUID) -> list[uuid.UUID]:
        """Les comptes crédités qui ont confirmé leur crédit, dans l'ordre (les co-auteurs d'une licence)."""
        return [c.account_id for c in await self._contents.credits(content_id) if c.status == "confirmed"]

    async def sound_media(self, content_id: uuid.UUID) -> uuid.UUID | None:
        """Le son joué sur une œuvre (photos ou morceau), s'il est à part de l'image."""
        content = await self._contents.get(content_id)
        return content.sound_media_id if content else None

    async def _owned(self, owner: AccountOut, content_id: uuid.UUID) -> Content:
        content = await self._contents.get(content_id)
        if content is None or content.creator_id != owner.id:
            raise NotFoundError("Cette œuvre n'existe pas ou n'est pas à toi.")
        return content

    async def _out(self, content: Content) -> ContentOut:
        first = await self._media.get(content.media_id)
        gallery = [first] + [await self._media.get(m) for m in await self._contents.extra_media(content.id)]
        credits = []
        for credit in await self._contents.credits(content.id):
            if credit.status == "declined":
                continue
            person = await self._identity.present(credit.account_id)
            if person is None:
                continue  # un compte absent quitte les crédits
            credits.append(
                CreditOut(
                    handle=person.handle,
                    display_name=person.display_name,
                    avatar_url=person.avatar_url,
                    role=credit.role,
                    confirmed=credit.status == "confirmed",
                )
            )
        sound_url = (await self._media.get(content.sound_media_id)).url if content.sound_media_id else ""
        stamps = await self._stamps(content)
        if stamps is None:
            # Un des sons signalé pour ses droits : le son de l'œuvre est coupé le temps de l'examen (ou retiré après).
            sound_url, stamps = "", []
        pages = await self._pages(content.id)
        return ContentOut(
            id=content.id,
            creator_id=content.creator_id,
            domain=content.domain,
            title=content.title,
            media=first,
            gallery=gallery,
            sound_url=sound_url,
            credits=credits,
            alt_text=content.alt_text,
            imported_from=content.imported_from,
            original_date=content.original_date.date().isoformat() if content.original_date else "",
            battle_id=content.battle_id.hex if content.battle_id else "",
            habillage=await self._contents.dress(content.id),
            warning=await self._contents.warning(content.id) or "",
            continued=await self._contents.in_thread(content.id),
            music_credits=await self._music.credits(content.id) if self._music else [],
            sound=stamps[0] if stamps else SoundStampOut(),
            sounds=stamps,
            page=pages[0] if pages else None,
            pages=pages,
            remix_open=content.remix_open,
            remix_of=await self._remix_of(content),
            battle_open=content.battle_open,
            created_at=content.created_at,
        )

    async def _pages(self, content_id: uuid.UUID) -> list[PageIn]:
        found = await self._contents.page(content_id)
        if found is None:
            return []
        first = PageIn(layout=found.layout, paper=found.paper, heading=found.heading, body=found.body)  # type: ignore[arg-type]
        return [first, *(PageIn.model_validate(p) for p in json.loads(found.more_json or "[]"))]

    async def _stamps(self, content: Content) -> list[SoundStampOut] | None:
        """Le cachet de chaque son que porte l'œuvre ; `None` : l'un d'eux est coupé (son mélange ne s'entend plus)."""
        if self._sounds is None:
            return []
        stamps = []
        for sound, link in await self._sounds.carried(content.id):
            if await self._sounds.moderation(sound.id) is not None:
                return None
            # Détaché, ou d'un compte absent : le son reste, sans nom ni lien.
            author = "" if link.detached else (await self._identity.visible(sound.author_id)).handle
            origin = content if sound.content_id == content.id else await self._contents.get(sound.content_id)
            cover = ""
            if origin is not None:
                first_media = await self._media.get(origin.media_id)
                cover = first_media.poster_url or first_media.url
            stamps.append(
                SoundStampOut(
                    id=str(sound.id),
                    name=sound.name,
                    author_handle=author,
                    is_original=sound.content_id == content.id,
                    cover_url=cover,
                )
            )
        return stamps

    async def detach_foreign_replies(self) -> int:
        """L'infini est le fil d'un seul artiste : les réponses d'autres comptes en sortent, sans rien effacer."""
        return await self._contents.detach_foreign_replies()

    async def media_in_use(self, media_id: uuid.UUID) -> bool:
        """Ce média appartient-il à une œuvre publiée ? (Un brouillon ne l'efface alors jamais.)"""
        return await self._contents.media_in_use(media_id)

    async def creators_in(self, domain: ArtDomain) -> list[uuid.UUID]:
        """Créateurs qui publient dans ce salon."""
        return await self._contents.creators_in(domain.value)

    async def existing(self, content_ids: list[uuid.UUID]) -> set[uuid.UUID]:
        """Parmi ces œuvres, celles qui n'ont pas été supprimées."""
        return await self._contents.existing(content_ids)

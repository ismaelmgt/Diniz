import secrets
import uuid
from collections.abc import Sequence
from datetime import UTC, datetime, timedelta

from sqlalchemy.ext.asyncio import AsyncSession

from app.core.attempts import Attempts, Limit
from app.core.config import Settings
from app.core.errors import NotFoundError, RuleViolationError, TooManyAttemptsError
from app.core.i18n import N_, current_language, tr
from app.core.live import LiveHub
from app.core.push import MessagePush
from app.modules.content.service import ContentService
from app.modules.follows.service import FollowService
from app.modules.identity.schemas import AccountOut
from app.modules.identity.service import IdentityService
from app.modules.media.schemas import MediaKind, MediaOut
from app.modules.media.service import MediaService
from app.modules.messages import rules
from app.modules.messages.models import (
    Conversation,
    Member,
    Message,
    MessageAura,
    MessageMedia,
    MessagePrefs,
    Reaction,
    WriteRequest,
)
from app.modules.messages.repository import MessageRepository
from app.modules.messages.schemas import (
    ChatAuraOut,
    ChatConversationOut,
    ChatCreateIn,
    ChatFolder,
    ChatInviteOut,
    ChatKind,
    ChatMediaOut,
    ChatMemberOut,
    ChatMessageIn,
    ChatMessageKind,
    ChatMessageOut,
    ChatProjectOut,
    ChatReactionOut,
    ChatReadOut,
    ChatReplyOut,
    ChatReportIn,
    ChatSettingsIn,
    ChatSettingsOut,
    ChatSummaryOut,
    ChatWorkOut,
    ChatWriteRequestOut,
    MemberRole,
    WhoCanWrite,
    WriteMode,
)
from app.modules.projects.schemas import PersonOut, ProjectTeam
from app.modules.projects.service import ProjectService
from app.modules.reports.schemas import ReportKind, ReportOut
from app.modules.reports.service import ReportService
from app.modules.screening.gate import Gate
from app.modules.screening.rules import Verdict
from app.modules.screening.service import ScreeningService

# Les conversations où l'on est encore : les autres (refusée, quittée) ne s'affichent plus.
_PRESENT = ("active", "request")
# Les inconnus (ceux qui ne me suivent pas) qu'un compte peut inviter dans des groupes en un jour.
INVITATIONS = Limit(60, timedelta(days=1))
TOO_MANY_INVITATIONS = N_("Tu as invité beaucoup de monde aujourd'hui : reprends demain.")


def now() -> datetime:
    return datetime.now(UTC)


class MessageService:
    """La messagerie de tout le monde : à deux, en groupe, et l'équipe de chaque projet.

    Une demande (quelqu'un que je ne suis pas m'écrit) se lit comme une conversation, sans que l'autre sache que je
    l'ai lue tant que je ne l'ai pas acceptée. Un message supprimé disparaît pour tout le monde, sans trace.
    """

    def __init__(
        self,
        messages: MessageRepository,
        identity: IdentityService,
        follows: FollowService,
        media: MediaService,
        contents: ContentService,
        projects: ProjectService,
        reports: ReportService,
        screening: ScreeningService | None,
        live: LiveHub | None,
        push: MessagePush | None = None,
        gate: Gate | None = None,
        attempts: Attempts | None = None,
    ) -> None:
        self._messages = messages
        self._identity = identity
        self._follows = follows
        self._media = media
        self._contents = contents
        self._projects = projects
        self._reports = reports
        self._screening = screening
        self._live = live
        self._push = push
        self._gate = gate
        self._attempts = attempts
        self._accounts: dict[uuid.UUID, AccountOut | None] = {}
        self._people: dict[uuid.UUID, PersonOut] = {}
        self._teams: dict[uuid.UUID, ProjectTeam | None] = {}
        self._blocked: dict[uuid.UUID, set[uuid.UUID]] = {}

    @classmethod
    def for_session(
        cls,
        session: AsyncSession,
        settings: Settings,
        live: LiveHub | None = None,
        push: MessagePush | None = None,
        attempts: Attempts | None = None,
    ) -> "MessageService":
        return cls(
            MessageRepository(session),
            IdentityService.for_session(session),
            FollowService.for_session(session),
            MediaService.for_session(session, settings),
            ContentService.for_session(session, settings),
            ProjectService.for_session(session, settings),
            ReportService.for_session(session, settings),
            ScreeningService.for_session(session, settings),
            live,
            push,
            Gate(settings),
            attempts,
        )

    async def authenticate(self, token: str) -> AccountOut:
        return await self._identity.authenticate(token)

    # ------------------------------------------------------------------ réglages

    async def settings(self, me: AccountOut) -> ChatSettingsOut:
        prefs = await self._prefs(me.id)
        return ChatSettingsOut(
            who_can_write=WhoCanWrite(prefs.who_can_write),
            read_receipts=prefs.read_receipts,
            blur_unknown=prefs.blur_unknown,
            blocked_count=len(await self._follows.blocked(me)),
        )

    async def update_settings(self, me: AccountOut, data: ChatSettingsIn) -> ChatSettingsOut:
        prefs = await self._prefs(me.id)
        prefs.who_can_write = data.who_can_write.value
        prefs.read_receipts = data.read_receipts
        prefs.blur_unknown = data.blur_unknown
        await self._messages.save_prefs(prefs)
        await self._messages.save()
        return await self.settings(me)

    async def restrict(self, me: AccountOut, handle: str, restricted: bool) -> None:
        other = await self._identity.get_by_handle(rules.clean_handle(handle))
        if other.id == me.id:
            raise RuleViolationError("On ne peut pas se restreindre soi-même.")
        if restricted:
            await self._messages.restrict(me.id, other.id)
        else:
            await self._messages.unrestrict(me.id, other.id)
        await self._messages.save()

    # ------------------------------------------------------------------ boîte de réception

    async def conversations(self, me: AccountOut, folder: ChatFolder, query: str = "") -> list[ChatConversationOut]:
        await self._sync_projects(me)
        words = query.strip().lower()
        out = []
        pins = await self._messages.pins(me.id)
        at = now()
        for member, conversation in await self._messages.memberships(me.id):
            if member.hidden:
                continue
            # Sans aucun message (ouverte puis laissée, ou vidée de mon côté), elle quitte la boîte d'elle-même et
            # revient au premier message.
            unseen = await self._unseen(conversation, me)
            if await self._messages.last_message(conversation.id, member.cleared_at, at, unseen) is None:
                continue
            view = await self._view(conversation, member, me)
            if view is None:
                continue
            if folder is ChatFolder.REQUESTS and not view.is_request:
                continue
            if folder is ChatFolder.ALL and view.is_request:
                continue
            if folder is ChatFolder.PROJECTS and (view.kind is not ChatKind.PROJECT or view.is_request):
                continue
            if folder is ChatFolder.GROUPS and (view.kind is ChatKind.DIRECT or view.is_request):
                continue
            if words and words not in f"{view.title} {view.subtitle}".lower():
                continue
            out.append(view.model_copy(update={"pinned": conversation.id in pins}))
        # Les épinglées en tête, chacune à sa place par date ; les autres ensuite, la plus récente d'abord.
        out.sort(key=lambda view: not view.pinned)
        return out

    async def summary(self, me: AccountOut) -> ChatSummaryOut:
        """Le chiffre posé sur l'avion en papier de Général, et celui des demandes."""
        unread = requests = 0
        at = now()
        for member, conversation in await self._messages.memberships(me.id):
            if member.hidden or not await self._visible(conversation, me):
                continue
            if await self._is_request(conversation, member, me):
                requests += 1
                continue
            if member.muted:
                continue
            since = _latest(member.last_read_at, member.cleared_at)
            if await self._messages.unread(conversation.id, me.id, since, at, await self._unseen(conversation, me)):
                unread += 1
        return ChatSummaryOut(unread=unread, requests=requests)

    async def conversation(self, me: AccountOut, conversation_id: str) -> ChatConversationOut:
        conversation, member = await self._membership(me, conversation_id)
        view = await self._view(conversation, member, me)
        if view is not None and conversation.id in await self._messages.pins(me.id):
            view = view.model_copy(update={"pinned": True})
        if view is None:
            raise NotFoundError("Cette conversation n'existe pas.")
        return view

    async def project_conversation(self, me: AccountOut, project_id: uuid.UUID) -> ChatConversationOut:
        """La conversation d'équipe d'un projet dont je fais partie : la pastille « discussion » du projet l'ouvre dans
        la messagerie (une seule discussion d'équipe). Créée au besoin, avec toute l'équipe à jour."""
        await self._sync_projects(me)
        conversation = await self._messages.by_project(project_id)
        if conversation is None or not await self._visible(conversation, me):
            raise NotFoundError("La conversation est réservée à l'équipe du projet.")
        return await self.conversation(me, conversation.id.hex)

    async def open(self, me: AccountOut, data: ChatCreateIn) -> ChatConversationOut:
        """Écrire à quelqu'un (la conversation qui existe déjà entre nous, sinon une nouvelle) ou créer un groupe."""
        handles = list(dict.fromkeys(rules.clean_handle(h) for h in data.handles if rules.clean_handle(h)))
        others = [await self._identity.get_visible_by_handle(h) for h in handles if h != me.handle]
        # Un groupe animé (son créateur décide qui écrit) est toujours un groupe, même à deux ou seul au départ.
        animated = data.write_mode is not WriteMode.EVERYONE
        # Un groupe qui a un nom peut commencer seul, quel que soit son réglage : son créateur y invite ensuite.
        if not others and not animated and not data.title.strip():
            raise RuleViolationError("Choisis au moins une personne.")
        if animated and not data.title.strip():
            raise RuleViolationError("Donne un nom au groupe.")
        statuses: dict[uuid.UUID, str] = {}
        for other in others:
            if await self._follows.separated(me.id, other.id):
                raise NotFoundError(tr("Aucun compte « {handle} ».", handle=other.handle))
        at = now()
        if len(others) == 1 and not animated:
            other = others[0]
            existing = await self._messages.by_pair(rules.pair_key(me.id, other.id))
            if existing is not None:
                # La conversation qui existe déjà entre nous ; si j'avais refusé sa demande, je la rouvre de mon côté.
                mine = await self._messages.member(existing.id, me.id)
                if mine is None:
                    mine = Member(conversation_id=existing.id, account_id=me.id, hidden=True, joined_at=at)
                    await self._messages.add_member(mine)
                elif mine.status not in _PRESENT:
                    mine.status, mine.hidden = "active", True
                await self._messages.save()
                view = await self._view(existing, mine, me)
                if view is None:
                    raise NotFoundError(tr("Aucun compte « {handle} ».", handle=other.handle))
                return view
            status = await self._incoming(me, other)
            conversation = await self._messages.add_conversation(
                Conversation(
                    kind=ChatKind.DIRECT.value,
                    pair_key=rules.pair_key(me.id, other.id),
                    created_by=me.id,
                    created_at=at,
                    last_message_at=at,
                ),
                # Personne ne la voit dans sa boîte avant le premier message.
                [
                    Member(account_id=me.id, status="active", hidden=True, joined_at=at),
                    Member(account_id=other.id, status=status, hidden=True, joined_at=at),
                ],
            )
        else:
            if len(others) >= rules.MAX_GROUP:
                raise RuleViolationError(tr("Un groupe réunit {count} personnes au plus.", count=rules.MAX_GROUP))
            await self._screen_texts(data.title, data.description)
            for other in others:
                statuses[other.id] = await self._incoming(me, other)
            self._count_invitations(me, list(statuses.values()))
            photo = await self._own_photo(me, data.photo_id) if data.photo_id else None
            conversation = await self._messages.add_conversation(
                Conversation(
                    kind=ChatKind.GROUP.value,
                    title=data.title.strip(),
                    description=data.description.strip(),
                    photo_id=photo,
                    write_mode=data.write_mode.value,
                    created_by=me.id,
                    created_at=at,
                    last_message_at=at,
                ),
                [
                    Member(account_id=me.id, status="active", joined_at=at),
                    *(Member(account_id=o.id, status=statuses[o.id], hidden=True, joined_at=at) for o in others),
                ],
            )
        await self._messages.save()
        if animated or not others:
            # Il paraît tout de suite dans la boîte de son créateur, avant le premier message.
            await self._system(conversation, f"created:{me.handle}")
        member = await self._messages.member(conversation.id, me.id)
        assert member is not None
        view = await self._view(conversation, member, me)
        assert view is not None
        return view

    # ------------------------------------------------------------------ messages

    async def messages(
        self, me: AccountOut, conversation_id: str, before: str = "", after: str = ""
    ) -> list[ChatMessageOut]:
        """Une page de messages, du plus ancien au plus récent. La dernière page (ou la suite) compte comme lue."""
        conversation, member = await self._membership(me, conversation_id)
        if conversation.kind == ChatKind.PROJECT.value:
            await self._import_legacy(conversation)
        await self._purge_expired()
        at = now()
        before_message = await self._in(conversation, before) if before else None
        after_message = await self._in(conversation, after) if after else None
        page = await self._messages.messages(
            conversation.id,
            since=member.cleared_at,
            now=at,
            before=before_message,
            after=after_message,
            without=await self._unseen(conversation, me),
            limit=rules.PAGE,
        )
        if (
            page
            and before_message is None
            and (member.last_read_at is None or page[-1].created_at > member.last_read_at)
        ):
            member.last_read_at = page[-1].created_at
            await self._messages.save()
            if conversation.kind == ChatKind.PROJECT.value and conversation.project_id is not None:
                # L'équipe lue ici l'est aussi pour le Créatif : ses non-lus (l'ancienne discussion) tombent avec.
                await self._projects.mark_team_read(me.id, conversation.project_id, at)
            await self._tell_read(conversation, member, me)
            if self._push is not None:
                self._push.badge([me.id])
        return await self._outs(page, conversation, member, me)

    async def send(self, me: AccountOut, conversation_id: str, data: ChatMessageIn) -> ChatMessageOut:
        conversation, member = await self._membership(me, conversation_id)
        await self._check_writable(conversation, member, me)
        await self._sync_team(conversation)
        text = data.text.strip()
        media = [await self._own_media(me, m) for m in dict.fromkeys(data.media_ids)]
        content_id = await self._shareable(me, data.content_id) if data.content_id else None
        kind = self._kind(text, media, content_id)
        sensitive = await self._screen(media)
        reply = await self._in(conversation, data.reply_to) if data.reply_to else None
        if reply is not None and reply.kind == ChatMessageKind.SYSTEM.value:
            reply = None
        at = now()
        message = await self._messages.add_message(
            Message(
                conversation_id=conversation.id,
                author_id=me.id,
                kind=kind.value,
                text=text,
                content_id=content_id,
                reply_to_id=reply.id if reply else None,
                created_at=at,
                expires_at=at + timedelta(seconds=conversation.ephemeral_seconds)
                if conversation.ephemeral_seconds
                else None,
            ),
            [MessageMedia(media_id=m.id, sensitive=sensitive) for m in media],
        )
        await self._delivered(conversation, member, message)
        await self._messages.save()
        # Les photos et vidéos d'un message sont montrées telles qu'envoyées : leurs versions légères, comme une œuvre.
        for m in media:
            if m.kind is not MediaKind.AUDIO:
                await self._media.request_renditions(m.id)
        await self._tell(
            conversation, {"type": "message", "conversation_id": conversation.id.hex, "message_id": message.id.hex}
        )
        await self._push_message(conversation, me)
        return (await self._outs([message], conversation, member, me))[0]

    async def forward(self, me: AccountOut, message_id: str, conversation_ids: Sequence[str]) -> list[ChatMessageOut]:
        """Transférer un message dans d'autres conversations : il y part de ma part, marqué « Transféré »."""
        source, _, _ = await self._message(me, message_id)
        if source.kind == ChatMessageKind.SYSTEM.value:
            raise RuleViolationError("Ce message ne peut pas être transféré.")
        media = (await self._messages.media_of([source.id])).get(source.id, [])
        sent = []
        for target_id in dict.fromkeys(conversation_ids):
            conversation, member = await self._membership(me, target_id)
            await self._check_writable(conversation, member, me)
            await self._sync_team(conversation)
            at = now()
            copy = await self._messages.add_message(
                Message(
                    conversation_id=conversation.id,
                    author_id=me.id,
                    kind=source.kind,
                    text=source.text,
                    content_id=source.content_id,
                    forwarded=True,
                    created_at=at,
                    expires_at=at + timedelta(seconds=conversation.ephemeral_seconds)
                    if conversation.ephemeral_seconds
                    else None,
                ),
                [MessageMedia(media_id=m.media_id, sensitive=m.sensitive) for m in media],
            )
            await self._delivered(conversation, member, copy)
            await self._messages.save()
            await self._tell(
                conversation, {"type": "message", "conversation_id": conversation.id.hex, "message_id": copy.id.hex}
            )
            await self._push_message(conversation, me)
            sent.append((await self._outs([copy], conversation, member, me))[0])
        return sent

    async def edit(self, me: AccountOut, message_id: str, text: str) -> ChatMessageOut:
        message, conversation, member = await self._message(me, message_id)
        if message.author_id != me.id or message.kind != ChatMessageKind.TEXT.value:
            raise RuleViolationError("Tu ne peux modifier que le texte de tes messages.")
        if not rules.can_edit(message.created_at, now()):
            raise RuleViolationError("Un message se modifie dans les 15 minutes qui suivent son envoi.")
        # La parole retirée, ses derniers messages ne se réécrivent plus.
        await self._check_writable(conversation, member, me)
        message.text = text.strip()
        message.edited_at = now()
        await self._messages.save()
        await self._tell(
            conversation,
            {"type": "message_updated", "conversation_id": conversation.id.hex, "message_id": message.id.hex},
        )
        return (await self._outs([message], conversation, member, me))[0]

    async def delete(self, me: AccountOut, message_id: str) -> None:
        """Supprimer pour tout le monde : le message disparaît, sans « message supprimé » ni avis à personne."""
        message, conversation, _ = await self._message(me, message_id)
        if message.author_id != me.id:
            raise RuleViolationError("Tu ne peux supprimer pour tout le monde que tes propres messages.")
        if not rules.can_delete(message.created_at, now(), unaccepted=await self._unaccepted(conversation, me)):
            raise RuleViolationError("Ce message a plus de 72 h : il ne peut plus être supprimé pour tout le monde.")
        await self._erase(conversation, message)
        await self._messages.save()

    async def react(self, me: AccountOut, message_id: str, emoji: str | None) -> ChatMessageOut:
        """Ma réaction à un message (une seule, remplacée par la suivante) ; `None` la retire."""
        message, conversation, member = await self._message(me, message_id)
        if member.status != "active" or message.kind == ChatMessageKind.SYSTEM.value:
            raise RuleViolationError("Tu ne peux pas réagir à ce message.")
        if emoji is not None and not rules.valid_emoji(emoji):
            raise RuleViolationError("Une réaction est un émoji.")
        existing = await self._messages.reaction(message.id, me.id)
        if existing is not None and emoji is not None:
            existing.emoji = emoji.strip()
        elif existing is not None:
            await self._messages.remove_reaction(existing)
        elif emoji is not None:
            await self._messages.add_reaction(Reaction(message_id=message.id, account_id=me.id, emoji=emoji.strip()))
        await self._messages.save()
        await self._tell(
            conversation,
            {"type": "message_updated", "conversation_id": conversation.id.hex, "message_id": message.id.hex},
        )
        return (await self._outs([message], conversation, member, me))[0]

    async def report(self, me: AccountOut, message_id: str, data: ChatReportIn) -> ReportOut:
        """Signaler un message : il part à l'équipe de modération, son auteur n'en sait rien."""
        message, _, _ = await self._message(me, message_id)
        if message.author_id is None or message.author_id == me.id:
            raise RuleViolationError("Tu ne peux pas signaler ce message.")
        author = await self._account(message.author_id)
        excerpt = (message.text.strip().split("\n")[0] or tr("Photo ou vidéo"))[:50]
        label = f"@{author.handle if author else '?'} : « {excerpt} »"
        return await self._reports.record(me, ReportKind.MESSAGE, message.id.hex, label[:80], data.reason, data.details)

    async def search(self, me: AccountOut, conversation_id: str, words: str) -> list[ChatMessageOut]:
        conversation, member = await self._membership(me, conversation_id)
        if not words.strip():
            return []
        unseen = await self._unseen(conversation, me)
        found = await self._messages.search(conversation.id, words.strip(), member.cleared_at, now(), unseen)
        return await self._outs(found, conversation, member, me)

    async def shared(self, me: AccountOut, conversation_id: str, what: str) -> list[ChatMessageOut]:
        """Ce qui a été partagé dans la conversation : works (œuvres), media (photos et vidéos) ou links (liens)."""
        conversation, member = await self._membership(me, conversation_id)
        kind = {"works": ChatMessageKind.WORK, "media": ChatMessageKind.MEDIA}.get(what, ChatMessageKind.TEXT)
        unseen = await self._unseen(conversation, me)
        found = await self._messages.with_kind(conversation.id, [kind.value], member.cleared_at, now(), unseen)
        if kind is ChatMessageKind.TEXT:
            found = [m for m in found if rules.has_link(m.text)]
        return await self._outs(found, conversation, member, me)

    async def typing(self, me: AccountOut, conversation_id: str) -> None:
        """« … est en train d'écrire » : seulement aux autres membres, jamais gardé."""
        try:
            conversation, member = await self._membership(me, conversation_id)
        except NotFoundError:
            return
        if (
            member.status != "active"
            or await self._unaccepted(conversation, me)
            or not self._writes(conversation, member)
        ):
            return
        others = [
            m.account_id
            for m in await self._messages.members(conversation.id)
            if m.account_id != me.id and m.status == "active"
        ]
        if self._live is not None:
            await self._live.send(
                others, {"type": "typing", "conversation_id": conversation.id.hex, "handle": me.handle}
            )

    # ------------------------------------------------------------------ une conversation

    async def accept(self, me: AccountOut, conversation_id: str) -> ChatConversationOut:
        """Accepter une demande : la conversation s'ouvre, et l'autre voit désormais que j'ai lu. Celle de quelqu'un que
        je restreignais : je ne le restreins plus."""
        conversation, member = await self._membership(me, conversation_id)
        if member.status == "request" or await self._is_request(conversation, member, me):
            member.status = "active"
            other = await self._other_member(conversation, me) if conversation.kind == ChatKind.DIRECT.value else None
            if other is not None:
                await self._messages.unrestrict(me.id, other.account_id)
            await self._messages.save()
            await self._ensure_owner(conversation)
            await self._tell(conversation, {"type": "conversation", "conversation_id": conversation.id.hex})
        return await self.conversation(me, conversation_id)

    async def refuse(self, me: AccountOut, conversation_id: str) -> None:
        """Refuser une demande : elle disparaît de mon côté ; l'autre n'en sait rien et reste seul à écrire."""
        conversation, member = await self._membership(me, conversation_id)
        if member.status != "request":
            if not await self._is_request(conversation, member, me):
                raise RuleViolationError("Ce n'est pas une demande.")
            # Quelqu'un que je restreins : la conversation quitte mes demandes, la restriction reste.
            await self.remove_for_me(me, conversation_id)
            return
        member.status = "refused"
        member.hidden = True
        await self._messages.save()

    async def remove_for_me(self, me: AccountOut, conversation_id: str) -> None:
        """Supprimer la conversation de mon côté : l'autre garde la sienne ; elle revient vide au prochain message."""
        conversation, member = await self._membership(me, conversation_id)
        member.cleared_at = now()
        member.hidden = True
        # Retirée de ma boîte : son épingle part avec (elle ne compterait plus dans les trois).
        await self._messages.unpin(me.id, conversation.id)
        await self._messages.save()

    async def remove_and_block(self, me: AccountOut, conversation_id: str) -> None:
        """Supprimer et bloquer : la conversation disparaît des deux côtés, définitivement, et l'autre est bloqué."""
        conversation, _ = await self._membership(me, conversation_id)
        if conversation.kind != ChatKind.DIRECT.value:
            raise RuleViolationError("Seule une conversation à deux se supprime des deux côtés.")
        other = await self._other(conversation, me)
        members = [m.account_id for m in await self._messages.members(conversation.id)]
        media = await self._messages.all_media(conversation.id)
        await self._messages.delete_conversation(conversation.id)
        await self._messages.save()
        if other is not None:
            await self._follows.block(me, other.handle)
            await self.shut_out(me, other.handle)
        await self._discard(media)
        if self._live is not None:
            await self._live.send(members, {"type": "conversation_deleted", "conversation_id": conversation.id.hex})

    async def mute(self, me: AccountOut, conversation_id: str, muted: bool) -> ChatConversationOut:
        _, member = await self._membership(me, conversation_id)
        member.muted = muted
        await self._messages.save()
        return await self.conversation(me, conversation_id)

    async def pin(self, me: AccountOut, conversation_id: str, pinned: bool) -> ChatConversationOut:
        """Épingler en haut de ma boîte (trois au plus), ou retirer l'épingle. Les autres n'en savent rien."""
        conversation, member = await self._membership(me, conversation_id)
        if pinned:
            if await self._is_request(conversation, member, me):
                raise RuleViolationError("Accepte d'abord la demande pour l'épingler.")
            pins = await self._messages.pins(me.id)
            if conversation.id not in pins and len(pins) >= rules.MAX_PINS:
                raise RuleViolationError(
                    tr(
                        "Tu peux épingler {count} conversations au plus : retire une épingle d'abord.",
                        count=rules.MAX_PINS,
                    )
                )
            await self._messages.pin(me.id, conversation.id)
        else:
            await self._messages.unpin(me.id, conversation.id)
        await self._messages.save()
        return await self.conversation(me, conversation_id)

    async def set_theme(self, me: AccountOut, conversation_id: str, theme: str) -> ChatConversationOut:
        conversation, member = await self._membership(me, conversation_id)
        self._check_animator(conversation, me)
        await self._check_writable(conversation, member, me)
        if theme not in rules.THEMES:
            raise RuleViolationError("Ce thème n'existe pas.")
        if conversation.theme != theme:
            conversation.theme = theme
            await self._system(conversation, f"theme:{me.handle}")
        return await self.conversation(me, conversation_id)

    async def set_ephemeral(self, me: AccountOut, conversation_id: str, seconds: int) -> ChatConversationOut:
        conversation, member = await self._membership(me, conversation_id)
        self._check_animator(conversation, me)
        await self._check_writable(conversation, member, me)
        if seconds not in rules.EPHEMERAL_CHOICES:
            raise RuleViolationError("Durée possible : 24 heures ou 7 jours.")
        if conversation.ephemeral_seconds != seconds:
            conversation.ephemeral_seconds = seconds
            await self._system(conversation, f"ephemeral:{me.handle}:{seconds}")
        return await self.conversation(me, conversation_id)

    async def set_title(self, me: AccountOut, conversation_id: str, title: str) -> ChatConversationOut:
        conversation, member = await self._membership(me, conversation_id)
        if conversation.kind != ChatKind.GROUP.value:
            raise RuleViolationError("Seul un groupe porte un nom.")
        self._check_animator(conversation, me)
        await self._check_writable(conversation, member, me)
        if conversation.title != title.strip():
            await self._screen_texts(title)
            conversation.title = title.strip()
            await self._system(conversation, f"title:{me.handle}:{conversation.title}")
        return await self.conversation(me, conversation_id)

    async def set_nickname(
        self, me: AccountOut, conversation_id: str, handle: str, nickname: str
    ) -> ChatConversationOut:
        conversation, member = await self._membership(me, conversation_id)
        self._check_animator(conversation, me)
        await self._check_writable(conversation, member, me)
        target = await self._identity.get_by_handle(rules.clean_handle(handle))
        named = await self._messages.member(conversation.id, target.id)
        if named is None or named.status == "left":
            raise NotFoundError("Cette personne n'est pas dans la conversation.")
        if named.nickname != nickname.strip():
            named.nickname = nickname.strip()
            await self._system(conversation, f"nickname:{me.handle}:{target.handle}")
        return await self.conversation(me, conversation_id)

    async def add_members(self, me: AccountOut, conversation_id: str, handles: Sequence[str]) -> ChatConversationOut:
        conversation, member = await self._membership(me, conversation_id)
        if conversation.kind != ChatKind.GROUP.value:
            raise RuleViolationError("On n'ajoute des personnes qu'à un groupe.")
        self._check_animator(conversation, me)
        await self._check_writable(conversation, member, me)
        present = [m for m in await self._messages.members(conversation.id) if m.status in _PRESENT]
        added: list[str] = []
        arrivals: list[str] = []
        for handle in dict.fromkeys(rules.clean_handle(h) for h in handles):
            other = await self._identity.get_visible_by_handle(handle)
            if await self._follows.separated(me.id, other.id):
                raise NotFoundError(tr("Aucun compte « {handle} ».", handle=other.handle))
            existing = await self._messages.member(conversation.id, other.id)
            if existing is not None and existing.status in _PRESENT:
                continue
            limit = rules.group_limit(conversation.write_mode)
            if len(present) + len(added) >= limit:
                raise RuleViolationError(tr("Un groupe réunit {count} personnes au plus.", count=limit))
            status = await self._incoming(me, other)
            if existing is not None and existing.status == "refused":
                # Elle a déjà dit non : on ne la réinvite pas, et on ne dit pas pourquoi.
                raise RuleViolationError(tr("{name} ne reçoit pas de nouveaux messages.", name=other.display_name))
            if existing is not None:
                # Partie d'elle-même, elle ne revient que si elle l'accepte, même en suivant qui l'invite.
                status = "request"
                existing.status, existing.hidden, existing.cleared_at = status, False, now()
            else:
                await self._messages.add_member(
                    Member(conversation_id=conversation.id, account_id=other.id, status=status, joined_at=now())
                )
            added.append(other.handle)
            arrivals.append(status)
        self._count_invitations(me, arrivals)
        if added:
            await self._system(conversation, f"added:{me.handle}:{','.join(added)}")
        return await self.conversation(me, conversation_id)

    async def leave(self, me: AccountOut, conversation_id: str) -> None:
        conversation, member = await self._membership(me, conversation_id)
        if conversation.kind != ChatKind.GROUP.value:
            raise RuleViolationError("On ne quitte qu'un groupe.")
        if member.status == "request":
            # Invité, jamais entré : c'est un refus, sans un mot dans le groupe (personne n'y sait que j'ai lu).
            member.status, member.hidden = "refused", True
            await self._messages.save()
            return
        member.status = "left"
        member.can_write = False
        await self._messages.drop_pending_request(conversation.id, me.id)
        await self._messages.unpin(me.id, conversation.id)
        await self._system(conversation, f"left:{me.handle}")
        if conversation.created_by == me.id:
            await self._hand_over(conversation, me.id)

    async def shut_out(self, me: AccountOut, handle: str) -> None:
        """Le compte que je viens de bloquer sort des groupes que j'ai créés : il ne les lit plus et n'y écrit plus.
        Sans un mot dans le groupe ; il ne peut pas y revenir par le lien tant que je le bloque."""
        other = await self._identity.get_by_handle(rules.clean_handle(handle))
        for conversation in await self._messages.groups_created_by(me.id):
            member = await self._messages.member(conversation.id, other.id)
            if member is None or member.status not in _PRESENT:
                continue
            member.status, member.hidden, member.can_write = "left", True, False
            await self._messages.drop_pending_request(conversation.id, other.id)
            await self._messages.unpin(other.id, conversation.id)
            await self._messages.save()
            if self._live is not None:
                await self._live.send(
                    [other.id], {"type": "conversation_deleted", "conversation_id": conversation.id.hex}
                )
            await self._tell(conversation, {"type": "conversation", "conversation_id": conversation.id.hex})

    # ------------------------------------------------------------------ groupes animés

    async def set_group_profile(
        self, me: AccountOut, conversation_id: str, description: str, photo_id: str
    ) -> ChatConversationOut:
        """La description et la photo d'un groupe ; dans un groupe animé, son créateur seul les change."""
        conversation, member = await self._membership(me, conversation_id)
        if conversation.kind != ChatKind.GROUP.value:
            raise RuleViolationError("Seul un groupe a une description et une photo.")
        self._check_animator(conversation, me)
        await self._check_writable(conversation, member, me)
        if description.strip() != conversation.description:
            await self._screen_texts(description)
        photo = await self._own_photo(me, photo_id) if photo_id else None
        conversation.description = description.strip()
        old = conversation.photo_id
        conversation.photo_id = photo
        await self._messages.save()
        if old is not None and old != photo:
            await self._discard([old])
        await self._tell(conversation, {"type": "conversation", "conversation_id": conversation.id.hex})
        return await self.conversation(me, conversation_id)

    async def set_write_mode(self, me: AccountOut, conversation_id: str, mode: WriteMode) -> ChatConversationOut:
        """Qui écrit dans le groupe : son créateur seul le décide."""
        conversation, _ = await self._membership(me, conversation_id)
        self._check_owner(conversation, me)
        if mode is WriteMode.EVERYONE:
            present = [m for m in await self._messages.members(conversation.id) if m.status in _PRESENT]
            if len(present) > rules.MAX_GROUP:
                raise RuleViolationError(
                    tr("Tout le monde n'écrit que dans un groupe de {count} personnes au plus.", count=rules.MAX_GROUP)
                )
        if conversation.write_mode != mode.value:
            conversation.write_mode = mode.value
            await self._system(conversation, f"write_mode:{me.handle}:{mode.value}")
        return await self.conversation(me, conversation_id)

    async def set_writer(
        self, me: AccountOut, conversation_id: str, handle: str, can_write: bool
    ) -> ChatConversationOut:
        """Donner la parole à un membre, ou la lui retirer (sans bruit)."""
        conversation, _ = await self._membership(me, conversation_id)
        self._check_owner(conversation, me)
        if conversation.write_mode != WriteMode.CHOSEN.value:
            raise RuleViolationError("Choisis d'abord « Moi et ceux que je choisis ».")
        target = await self._identity.get_by_handle(rules.clean_handle(handle))
        member = await self._messages.member(conversation.id, target.id)
        if member is None or member.status != "active":
            raise NotFoundError("Cette personne n'est pas dans le groupe.")
        if target.id == me.id:
            raise RuleViolationError("Tu écris déjà : c'est ton groupe.")
        await self._give_word(conversation, member, me, target, can_write)
        return await self.conversation(me, conversation_id)

    async def request_write(self, me: AccountOut, conversation_id: str, sentence: str) -> ChatConversationOut:
        """« Demander à écrire » : une phrase, que seul le créateur lit ; refusée, elle revient une semaine après."""
        conversation, member = await self._membership(me, conversation_id)
        if conversation.kind != ChatKind.GROUP.value or conversation.write_mode != WriteMode.CHOSEN.value:
            raise RuleViolationError("Dans ce groupe, seul son créateur écrit.")
        if member.status != "active":
            raise RuleViolationError("Accepte d'abord l'invitation au groupe.")
        if self._writes(conversation, member):
            raise RuleViolationError("Tu écris déjà dans ce groupe.")
        at = now()
        request = await self._messages.write_request(conversation.id, me.id)
        if request is not None and request.status == "pending":
            raise RuleViolationError("Ta demande attend sa réponse.")
        if (
            request is not None
            and request.status == "refused"
            and request.decided_at is not None
            and at - request.decided_at < rules.ASK_AGAIN_AFTER
        ):
            raise RuleViolationError("Tu pourras redemander une semaine après la réponse.")
        if request is None:
            await self._messages.add_write_request(
                WriteRequest(
                    conversation_id=conversation.id, account_id=me.id, sentence=sentence.strip(), created_at=at
                )
            )
        else:
            request.sentence, request.status, request.created_at, request.decided_at = (
                sentence.strip(),
                "pending",
                at,
                None,
            )
        await self._messages.save()
        if self._live is not None:
            # Le même évènement que pour tout changement du groupe : toutes les versions de l'app le comprennent.
            await self._live.send(
                [conversation.created_by], {"type": "conversation", "conversation_id": conversation.id.hex}
            )
        return await self.conversation(me, conversation_id)

    async def write_requests(self, me: AccountOut, conversation_id: str) -> list[ChatWriteRequestOut]:
        """Les demandes pour écrire en attente, la plus ancienne d'abord : pour le créateur seul."""
        conversation, _ = await self._membership(me, conversation_id)
        self._check_owner(conversation, me)
        return [
            ChatWriteRequestOut(
                person=await self._person(request.account_id),
                sentence=request.sentence,
                created_at=request.created_at,
            )
            for request in await self._messages.pending_write_requests(conversation.id)
        ]

    async def answer_write_request(
        self, me: AccountOut, conversation_id: str, handle: str, accept: bool
    ) -> list[ChatWriteRequestOut]:
        """Donner la parole à qui l'a demandée, ou refuser : il le voit à sa demande, sans message à tous."""
        conversation, _ = await self._membership(me, conversation_id)
        self._check_owner(conversation, me)
        target = await self._identity.get_by_handle(rules.clean_handle(handle))
        request = await self._messages.write_request(conversation.id, target.id)
        if request is None or request.status != "pending":
            raise NotFoundError("Cette demande n'existe plus.")
        member = await self._messages.member(conversation.id, target.id)
        if accept and member is not None and member.status == "active":
            if conversation.write_mode != WriteMode.CHOSEN.value:
                raise RuleViolationError("Choisis d'abord « Moi et ceux que je choisis ».")
            await self._give_word(conversation, member, me, target, True)
        else:
            request.status, request.decided_at = "refused", now()
            await self._messages.save()
            if self._live is not None:
                await self._live.send([target.id], {"type": "conversation", "conversation_id": conversation.id.hex})
        return await self.write_requests(me, conversation_id)

    async def give_aura(self, me: AccountOut, message_id: str, points: int | None) -> ChatMessageOut:
        """Mon aura sur un message d'un groupe (de −5 à +5, une seule fois, remplacée par la suivante) ; `None` la
        retire. Elle reste dans le groupe : ni les paliers ni le fil ne la voient."""
        message, conversation, member = await self._message(me, message_id)
        if conversation.kind != ChatKind.GROUP.value:
            raise RuleViolationError("L'aura se donne aux messages d'un groupe.")
        if member.status != "active" or message.kind == ChatMessageKind.SYSTEM.value or message.author_id == me.id:
            raise RuleViolationError("Tu ne peux pas donner d'aura à ce message.")
        if points is not None and (problem := rules.message_aura_problem(points)):
            raise RuleViolationError(tr(problem))
        existing = await self._messages.aura(message.id, me.id)
        if existing is not None and points is not None:
            existing.points = points
        elif existing is not None:
            await self._messages.remove_aura(existing)
        elif points is not None:
            await self._messages.add_aura(MessageAura(message_id=message.id, account_id=me.id, points=points))
        await self._messages.save()
        await self._tell(
            conversation,
            {"type": "message_updated", "conversation_id": conversation.id.hex, "message_id": message.id.hex},
        )
        return (await self._outs([message], conversation, member, me))[0]

    async def set_invite(self, me: AccountOut, conversation_id: str, on: bool) -> ChatConversationOut:
        """Le lien d'invitation du groupe : un nouveau code (l'ancien ne marche plus), ou plus de lien."""
        conversation, _ = await self._membership(me, conversation_id)
        if conversation.kind != ChatKind.GROUP.value:
            raise RuleViolationError("Seul un groupe a un lien d'invitation.")
        self._check_owner(conversation, me)
        conversation.invite_code = secrets.token_urlsafe(rules.INVITE_CODE_BYTES) if on else None
        await self._messages.save()
        return await self.conversation(me, conversation_id)

    async def invite(self, me: AccountOut, code: str) -> ChatInviteOut:
        """Ce qu'on voit d'un groupe avant de le rejoindre par son lien."""
        conversation = await self._invited(me, code)
        present = [m for m in await self._messages.members(conversation.id) if m.status in _PRESENT]
        mine = next((m for m in present if m.account_id == me.id), None)
        return ChatInviteOut(
            title=conversation.title,
            description=conversation.description,
            photo_url=await self._photo_url(conversation),
            owner=await self._person(conversation.created_by),
            member_count=len(present),
            write_mode=WriteMode(conversation.write_mode),
            conversation_id=conversation.id.hex if mine is not None else "",
        )

    async def join(self, me: AccountOut, code: str) -> ChatConversationOut:
        """Rejoindre un groupe par son lien : on y entre tout de suite, sans demande."""
        conversation = await self._invited(me, code)
        member = await self._messages.member(conversation.id, me.id)
        if member is not None and member.status == "active":
            return await self.conversation(me, conversation.id.hex)
        present = [m for m in await self._messages.members(conversation.id) if m.status in _PRESENT]
        limit = rules.group_limit(conversation.write_mode)
        if len(present) >= limit:
            raise RuleViolationError(tr("Un groupe réunit {count} personnes au plus.", count=limit))
        at = now()
        if member is not None:
            # Qui revient après être parti ne retrouve pas ce qui s'est écrit avant ; l'invité, lui, le lisait déjà.
            if member.status not in _PRESENT:
                member.cleared_at = at
            member.status, member.hidden, member.can_write = "active", False, False
        else:
            await self._messages.add_member(
                Member(conversation_id=conversation.id, account_id=me.id, status="active", joined_at=at)
            )
        await self._messages.save()
        await self._ensure_owner(conversation)
        if conversation.write_mode == WriteMode.EVERYONE.value:
            await self._system(conversation, f"joined:{me.handle}")
        return await self.conversation(me, conversation.id.hex)

    # ------------------------------------------------------------------ appels

    async def may_write(self, sender: AccountOut, recipient: AccountOut) -> bool:
        """Vrai si `sender` peut écrire à `recipient` : les appels audio suivent la même règle. Ni l'un ni l'autre n'a
        bloqué l'autre ; une conversation à deux que `recipient` a acceptée reste ouverte ; sinon « Qui peut
        m'écrire » décide (une demande refusée ferme la porte)."""
        if sender.id == recipient.id or await self._follows.separated(sender.id, recipient.id):
            return False
        existing = await self._messages.by_pair(rules.pair_key(sender.id, recipient.id))
        if existing is not None:
            theirs = await self._messages.member(existing.id, recipient.id)
            if theirs is not None and theirs.status == "active":
                return True
            if theirs is not None and theirs.status == "refused":
                return False
        try:
            await self._incoming(sender, recipient)
        except RuleViolationError:
            return False
        return True

    # ------------------------------------------------------------------ effacement d'un compte

    async def forget(self, account_id: uuid.UUID) -> None:
        # Ses fichiers partent avec ses messages : les photos, vidéos et vocaux envoyés, les photos de ses groupes.
        files = set(await self._messages.media_by_author(account_id))
        # Les groupes qu'il animait passent à quelqu'un qui y écrit, sinon au plus ancien membre.
        for conversation in await self._messages.groups_created_by(account_id):
            if conversation.photo_id is not None:
                files.add(conversation.photo_id)
                conversation.photo_id = None
            await self._hand_over(conversation, account_id, announce=False)
        await self._messages.forget(account_id)
        await self._discard(list(files))

    async def written(self, me: AccountOut) -> list[dict[str, str]]:
        """Mes messages, pour la copie de mes données : ce que j'ai écrit, quand, et dans quel groupe. Ceux des autres
        leur appartiennent."""
        return [
            {
                "ecrit_le": message.created_at.isoformat(),
                "conversation": conversation.title or ("à deux" if conversation.kind == ChatKind.DIRECT.value else ""),
                "genre": message.kind.removeprefix(rules.WITHDRAWN),
                "texte": message.text,
            }
            for message, conversation in await self._messages.by_author(me.id)
        ]

    # ------------------------------------------------------------------ outils

    async def _prefs(self, account_id: uuid.UUID) -> MessagePrefs:
        return await self._messages.prefs(account_id) or MessagePrefs(
            account_id=account_id, who_can_write=WhoCanWrite.EVERYONE.value, read_receipts=True, blur_unknown=True
        )

    async def _account(self, account_id: uuid.UUID) -> AccountOut | None:
        if account_id not in self._accounts:
            try:
                self._accounts[account_id] = await self._identity.get_account(account_id)
            except NotFoundError:
                self._accounts[account_id] = None
        return self._accounts[account_id]

    async def _person(self, account_id: uuid.UUID) -> PersonOut:
        """Une personne telle que les autres la voient (auteur, membre, avatar, « Vu ») : absente ou effacée, « Compte
        supprimé », sans identifiant ni photo (IdentityService.visible)."""
        if account_id not in self._people:
            account = await self._identity.visible(account_id)
            self._people[account_id] = PersonOut(
                handle=account.handle, display_name=account.display_name, avatar_url=account.avatar_url
            )
        return self._people[account_id]

    async def _team(self, project_id: uuid.UUID) -> ProjectTeam | None:
        if project_id not in self._teams:
            self._teams[project_id] = await self._projects.team(project_id)
        return self._teams[project_id]

    async def _incoming(self, sender: AccountOut, recipient: AccountOut) -> str:
        """Où arrive ce que `sender` écrit à `recipient` : sa boîte (il le suit), ses demandes, ou nulle part."""
        prefs = await self._prefs(recipient.id)
        follows_sender = await self._follows.is_following(recipient.id, sender.id)
        if prefs.who_can_write == WhoCanWrite.NOBODY.value:
            raise RuleViolationError(tr("{name} ne reçoit pas de nouveaux messages.", name=recipient.display_name))
        if prefs.who_can_write == WhoCanWrite.FOLLOWING.value and not follows_sender:
            raise RuleViolationError(
                tr("Seuls les comptes que {name} suit peuvent lui écrire.", name=recipient.display_name)
            )
        return "active" if follows_sender else "request"

    async def _membership(self, me: AccountOut, conversation_id: str) -> tuple[Conversation, Member]:
        try:
            conversation = await self._messages.conversation(uuid.UUID(conversation_id))
        except ValueError:
            conversation = None
        member = await self._messages.member(conversation.id, me.id) if conversation is not None else None
        if conversation is None or member is None or member.status not in _PRESENT:
            raise NotFoundError("Cette conversation n'existe pas.")
        if not await self._visible(conversation, me):
            raise NotFoundError("Cette conversation n'existe pas.")
        await self._ensure_owner(conversation)
        return conversation, member

    async def _unseen(self, conversation: Conversation, me: AccountOut) -> set[uuid.UUID]:
        """Dans un groupe, les messages des comptes que j'ai bloqués ne me sont pas montrés."""
        if conversation.kind != ChatKind.GROUP.value:
            return set()
        if me.id not in self._blocked:
            self._blocked[me.id] = await self._follows.blocked_ids(me.id)
        return self._blocked[me.id]

    async def _screen_texts(self, *texts: str) -> None:
        """Le nom et la présentation d'un groupe se lisent avant d'y entrer : examinés comme un texte publié."""
        if self._gate is not None and (refusal := await self._gate.text_refusal(*texts)):
            raise RuleViolationError(refusal)

    def _count_invitations(self, me: AccountOut, statuses: Sequence[str]) -> None:
        """Les inconnus invités comptent un par un : personne ne peut en inviter des centaines par jour."""
        strangers = sum(1 for status in statuses if status == "request")
        if self._attempts is None or not strangers:
            return
        key = f"invitation:{me.id}"
        if self._attempts.blocked([(key, INVITATIONS)]):
            raise TooManyAttemptsError(TOO_MANY_INVITATIONS)
        self._attempts.record([key] * strangers)

    async def _visible(self, conversation: Conversation, me: AccountOut) -> bool:
        """Bloqué par l'autre, je ne le vois plus ; hors de l'équipe d'un projet, sa conversation non plus."""
        if conversation.kind == ChatKind.DIRECT.value:
            other = await self._other_member(conversation, me)
            return other is None or not await self._follows.has_blocked(other.account_id, me.id)
        if conversation.kind == ChatKind.PROJECT.value and conversation.project_id is not None:
            team = await self._team(conversation.project_id)
            return team is not None and me.id in team.member_ids
        return True

    async def _other_member(self, conversation: Conversation, me: AccountOut) -> Member | None:
        return next((m for m in await self._messages.members(conversation.id) if m.account_id != me.id), None)

    async def _other(self, conversation: Conversation, me: AccountOut) -> AccountOut | None:
        member = await self._other_member(conversation, me)
        return await self._account(member.account_id) if member is not None else None

    async def _is_request(self, conversation: Conversation, member: Member, me: AccountOut) -> bool:
        if member.status == "request":
            return True
        if conversation.kind == ChatKind.DIRECT.value:
            other = await self._other_member(conversation, me)
            return other is not None and await self._messages.restricts(me.id, other.account_id)
        return False

    async def _unaccepted(self, conversation: Conversation, me: AccountOut) -> bool:
        """À deux : l'autre n'a pas (encore) accepté ma demande ; je peux alors tout retirer, quand je veux."""
        if conversation.kind != ChatKind.DIRECT.value:
            return False
        other = await self._other_member(conversation, me)
        return other is not None and other.status in ("request", "refused")

    async def _check_writable(self, conversation: Conversation, member: Member, me: AccountOut) -> None:
        if member.status == "request":
            raise RuleViolationError("Accepte la demande pour répondre.")
        if conversation.kind == ChatKind.PROJECT.value and conversation.project_id is not None:
            # Sans accès à Collab (sauf invité de ce projet), la conversation se lit seulement.
            await self._projects.require_write(me.id, conversation.project_id)
        reason = await self._cannot_write(conversation, member, me)
        if reason:
            raise RuleViolationError(reason)

    async def _cannot_write(self, conversation: Conversation, member: Member, me: AccountOut) -> str:
        if conversation.kind == ChatKind.PROJECT.value and conversation.project_id is not None:
            if not await self._projects.can_write(me.id, conversation.project_id):
                return tr("Ce projet est en lecture seule pour toi.")
            return ""
        if conversation.kind == ChatKind.GROUP.value and not self._writes(conversation, member):
            if conversation.write_mode == WriteMode.CHOSEN.value:
                return tr("Tu lis ce groupe : demande à son créateur pour y écrire.")
            return tr("Tu lis ce groupe : seul son créateur y écrit.")
        if conversation.kind != ChatKind.DIRECT.value:
            return ""
        other = await self._other(conversation, me)
        if other is None:
            return tr("Ce compte n'existe plus.")
        if await self._follows.has_blocked(me.id, other.id):
            return tr("Tu as bloqué {name}.", name=other.display_name)
        return ""

    @staticmethod
    def _animated(conversation: Conversation) -> bool:
        return conversation.kind == ChatKind.GROUP.value and conversation.write_mode != WriteMode.EVERYONE.value

    @staticmethod
    def _writes(conversation: Conversation, member: Member) -> bool:
        if conversation.kind != ChatKind.GROUP.value:
            return True
        return rules.writes(
            conversation.write_mode,
            is_owner=member.account_id == conversation.created_by,
            given_word=member.can_write,
        )

    def _check_owner(self, conversation: Conversation, me: AccountOut) -> None:
        if conversation.kind != ChatKind.GROUP.value or conversation.created_by != me.id:
            raise RuleViolationError("Seul le créateur du groupe peut faire ça.")

    def _check_animator(self, conversation: Conversation, me: AccountOut) -> None:
        """Dans un groupe animé, son créateur seul le règle (nom, photo, membres, thème, surnoms)."""
        if self._animated(conversation) and conversation.created_by != me.id:
            raise RuleViolationError("Seul le créateur du groupe peut faire ça.")

    async def _give_word(
        self, conversation: Conversation, member: Member, me: AccountOut, target: AccountOut, can_write: bool
    ) -> None:
        request = await self._messages.write_request(conversation.id, target.id)
        if request is not None and request.status == "pending":
            request.status, request.decided_at = ("accepted" if can_write else "refused"), now()
        changed = member.can_write != can_write
        member.can_write = can_write
        await self._messages.save()
        if changed and can_write:
            await self._system(conversation, f"writer:{me.handle}:{target.handle}")
        elif self._live is not None:
            await self._live.send([target.id], {"type": "conversation", "conversation_id": conversation.id.hex})

    async def _ensure_owner(self, conversation: Conversation) -> None:
        """Un groupe dont le créateur n'est plus là (parti quand il n'y restait que des invités, ou avant que les
        groupes ne se transmettent) passe à quelqu'un qui y est : sinon personne ne pourrait plus le régler."""
        if conversation.kind != ChatKind.GROUP.value:
            return
        owner = await self._messages.member(conversation.id, conversation.created_by)
        if owner is None or owner.status != "active":
            await self._hand_over(conversation, conversation.created_by, announce=False)

    async def _hand_over(self, conversation: Conversation, leaving: uuid.UUID, *, announce: bool = True) -> None:
        """Le créateur s'en va : le groupe passe à qui y écrit déjà, sinon au plus ancien membre."""
        present = [
            m for m in await self._messages.members(conversation.id) if m.status == "active" and m.account_id != leaving
        ]
        if not present:
            return
        successor = next((m for m in present if m.can_write), present[0])
        conversation.created_by = successor.account_id
        await self._messages.save()
        if announce:
            heir = await self._person(successor.account_id)
            await self._system(conversation, f"owner:{heir.handle}")

    async def _invited(self, me: AccountOut, code: str) -> Conversation:
        conversation = await self._messages.by_invite(code.strip()) if code.strip() else None
        if conversation is None or conversation.kind != ChatKind.GROUP.value:
            raise NotFoundError("Ce lien d'invitation ne marche plus.")
        if await self._follows.separated(me.id, conversation.created_by):
            raise NotFoundError("Ce lien d'invitation ne marche plus.")
        return conversation

    async def _own_photo(self, me: AccountOut, media_id: str) -> uuid.UUID:
        media = await self._own_media(me, media_id)
        if media.kind is not MediaKind.IMAGE:
            raise RuleViolationError("La photo du groupe est une photo.")
        if self._screening is not None and self._screening.enabled:
            outcome = await self._screening.screen([media])
            if outcome is None:
                raise RuleViolationError("L'examen des photos ne répond pas : réessaie dans un moment.")
            if outcome.verdict is not Verdict.CLEAR:
                raise RuleViolationError("Cette photo ne peut pas être celle du groupe : notre examen l'a refusée.")
        return media.id

    async def _photo_url(self, conversation: Conversation) -> str:
        if conversation.photo_id is None:
            return ""
        try:
            return (await self._media.get(conversation.photo_id)).url
        except NotFoundError:
            return ""

    async def _in(self, conversation: Conversation, message_id: str) -> Message:
        try:
            message = await self._messages.message(uuid.UUID(message_id))
        except ValueError:
            message = None
        if message is None or message.conversation_id != conversation.id or message.kind.startswith(rules.WITHDRAWN):
            raise NotFoundError("Ce message n'existe pas.")
        return message

    async def _message(self, me: AccountOut, message_id: str) -> tuple[Message, Conversation, Member]:
        try:
            message = await self._messages.message(uuid.UUID(message_id))
        except ValueError:
            message = None
        if message is None or message.kind.startswith(rules.WITHDRAWN):
            raise NotFoundError("Ce message n'existe pas.")
        conversation, member = await self._membership(me, message.conversation_id.hex)
        if member.cleared_at is not None and message.created_at <= member.cleared_at:
            raise NotFoundError("Ce message n'existe pas.")
        return message, conversation, member

    async def _own_media(self, me: AccountOut, media_id: str) -> MediaOut:
        try:
            return await self._media.owned_by(uuid.UUID(media_id), me.id)
        except ValueError as error:
            raise NotFoundError("Ce média n'existe pas.") from error

    async def _shareable(self, me: AccountOut, content_id: str) -> uuid.UUID:
        try:
            work = await self._contents.get(uuid.UUID(content_id))
        except ValueError as error:
            raise NotFoundError("Cette œuvre n'existe pas.") from error
        if await self._follows.separated(me.id, work.creator_id):
            raise NotFoundError("Cette œuvre n'existe pas.")
        return work.id

    @staticmethod
    def _kind(text: str, media: list[MediaOut], content_id: uuid.UUID | None) -> ChatMessageKind:
        sounds = [m for m in media if m.kind is MediaKind.AUDIO]
        if sounds and (len(media) > 1 or content_id is not None):
            raise RuleViolationError("Un message vocal part seul.")
        if media and content_id is not None:
            raise RuleViolationError("Partage l'œuvre dans un message à part.")
        if sounds:
            return ChatMessageKind.VOICE
        if media:
            return ChatMessageKind.MEDIA
        if content_id is not None:
            return ChatMessageKind.WORK
        if not text:
            raise RuleViolationError("Écris un message.")
        return ChatMessageKind.TEXT

    async def _screen(self, media: list[MediaOut]) -> bool:
        """Les photos et vidéos passent l'examen automatique : refusées, elles ne partent pas ; sensibles (ou si
        l'examen ne répond pas), elles arrivent floutées."""
        visual = [m for m in media if m.kind is not MediaKind.AUDIO]
        if not visual or self._screening is None or not self._screening.enabled:
            return False
        outcome = await self._screening.screen(visual)
        if outcome is None:
            return True
        if outcome.verdict is Verdict.REFUSED:
            raise RuleViolationError(
                "Cette photo ou cette vidéo ne peut pas être envoyée : notre examen automatique l'a refusée."
            )
        return outcome.verdict is Verdict.SENSITIVE

    async def _delivered(self, conversation: Conversation, member: Member, message: Message) -> None:
        """Le message est posé : la conversation remonte et réapparaît chez ceux qui l'avaient supprimée."""
        conversation.last_message_at = message.created_at
        member.last_read_at = message.created_at
        member.hidden = False
        for other in await self._messages.members(conversation.id):
            if other.account_id != member.account_id and other.status in _PRESENT:
                other.hidden = False

    async def _erase(self, conversation: Conversation, message: Message) -> None:
        legacy = message.legacy_id is not None
        media = await self._messages.delete_message(message)
        last = await self._messages.last_message(conversation.id, None, now())
        conversation.last_message_at = last.created_at if last else conversation.created_at
        await self._messages.save()
        if not legacy:
            await self._discard(media)
        await self._tell(
            conversation,
            {"type": "message_deleted", "conversation_id": conversation.id.hex, "message_id": message.id.hex},
        )

    async def _discard(self, media: Sequence[uuid.UUID]) -> None:
        for media_id in media:
            if not await self._messages.media_in_use(media_id):
                await self._media.discard(media_id)

    async def _purge_expired(self) -> None:
        """Les messages éphémères passés s'effacent, sans trace."""
        for message in await self._messages.expired(now()):
            conversation = await self._messages.conversation(message.conversation_id)
            if conversation is not None:
                await self._erase(conversation, message)

    async def _system(self, conversation: Conversation, text: str) -> None:
        at = now()
        message = await self._messages.add_message(
            Message(conversation_id=conversation.id, kind=ChatMessageKind.SYSTEM.value, text=text, created_at=at)
        )
        conversation.last_message_at = at
        await self._messages.save()
        await self._tell(
            conversation, {"type": "message", "conversation_id": conversation.id.hex, "message_id": message.id.hex}
        )

    async def _tell(self, conversation: Conversation, event: dict[str, str]) -> None:
        """Prévient en direct les membres de la conversation (toutes leurs connexions, la mienne comprise)."""
        if self._live is None:
            return
        members = [m.account_id for m in await self._messages.members(conversation.id) if m.status in _PRESENT]
        await self._live.send(members, event)

    async def _push_message(self, conversation: Conversation, me: AccountOut) -> None:
        """« Nouveau message » sur le téléphone de ceux qui ne sont pas connectés en direct, hors sourdine (et hors
        ceux qui me restreignent : mes messages arrivent chez eux sans bruit)."""
        if self._push is None:
            return
        recipients = []
        in_group = conversation.kind == ChatKind.GROUP.value
        blockers = await self._follows.blocker_ids(me.id) if in_group else set()
        for other in await self._messages.members(conversation.id):
            if other.account_id == me.id or other.status not in _PRESENT or other.muted:
                continue
            # Invité dans un groupe sans y être entré, ou qui m'a bloqué : mes messages n'y font pas de bruit.
            if in_group and (other.status != "active" or other.account_id in blockers):
                continue
            if self._live is not None and self._live.is_connected(other.account_id):
                continue
            if conversation.kind == ChatKind.DIRECT.value and await self._messages.restricts(other.account_id, me.id):
                continue
            recipients.append(other.account_id)
        if recipients:
            self._push.new_message(recipients, me.display_name, conversation.id.hex)

    async def _tell_read(self, conversation: Conversation, member: Member, me: AccountOut) -> None:
        # Dans un groupe animé, personne ne voit qui a lu : rien à annoncer (et des milliers de lecteurs le feraient).
        if self._live is None or member.status != "active" or self._animated(conversation):
            return
        if not (await self._prefs(me.id)).read_receipts:
            return
        members = await self._messages.members(conversation.id)
        others = [m.account_id for m in members if m.account_id != me.id and m.status in _PRESENT]
        await self._live.send(others, {"type": "read", "conversation_id": conversation.id.hex})

    # ------------------------------------------------------------------ projets

    async def _sync_projects(self, me: AccountOut) -> None:
        """Chaque projet dont je fais partie a sa conversation d'équipe, avec toute l'équipe à jour."""
        changed = False
        for team in await self._projects.teams_of(me.id):
            self._teams[team.project_id] = team
            conversation = await self._messages.by_project(team.project_id)
            if conversation is None:
                at = now()
                conversation = await self._messages.add_conversation(
                    Conversation(
                        kind=ChatKind.PROJECT.value,
                        project_id=team.project_id,
                        title=team.title,
                        created_by=team.member_ids[0],
                        created_at=at,
                        last_message_at=at,
                    ),
                    [Member(account_id=m, status="active", joined_at=at) for m in team.member_ids],
                )
                changed = True
            else:
                changed = await self._sync_members(conversation, team) or changed
            changed = await self._import_legacy(conversation) or changed
        if changed:
            await self._messages.save()

    async def _sync_team(self, conversation: Conversation) -> None:
        """Avant d'écrire dans la conversation d'un projet : ses membres suivent l'équipe du moment. Qui a quitté le
        projet ne reçoit plus « Nouveau message » ; qui vient d'arriver le reçoit, sans attendre d'ouvrir sa boîte."""
        if conversation.kind != ChatKind.PROJECT.value or conversation.project_id is None:
            return
        team = await self._team(conversation.project_id)
        if team is not None and await self._sync_members(conversation, team):
            await self._messages.save()

    async def _sync_members(self, conversation: Conversation, team: ProjectTeam) -> bool:
        """Les membres de la conversation = l'équipe du projet. Rend vrai si quelque chose a changé (à enregistrer)."""
        changed = False
        present = {m.account_id: m for m in await self._messages.members(conversation.id)}
        for account_id in team.member_ids:
            if account_id not in present:
                await self._messages.add_member(
                    Member(conversation_id=conversation.id, account_id=account_id, joined_at=now())
                )
                changed = True
            elif present[account_id].status != "active":
                present[account_id].status = "active"
                changed = True
        for account_id, member in present.items():
            if account_id not in team.member_ids and member.status != "left":
                member.status = "left"
                changed = True
        return changed

    async def _import_legacy(self, conversation: Conversation) -> bool:
        """Reprend les messages de l'ancienne discussion d'équipe (et ceux que l'app y écrit encore)."""
        if conversation.project_id is None:
            return False
        legacy = await self._projects.legacy_messages(conversation.project_id, conversation.imported_until)
        for old in legacy:
            if await self._messages.imported(old.id):
                continue
            await self._messages.add_message(
                Message(
                    conversation_id=conversation.id,
                    author_id=None if old.is_system else old.author_id,
                    kind=ChatMessageKind.SYSTEM.value
                    if old.is_system
                    else (ChatMessageKind.MEDIA.value if old.media_id else ChatMessageKind.TEXT.value),
                    text=old.text,
                    created_at=old.created_at,
                    legacy_id=old.id,
                ),
                [MessageMedia(media_id=old.media_id)] if old.media_id else [],
            )
            conversation.last_message_at = max(conversation.last_message_at, old.created_at)
        if legacy:
            conversation.imported_until = legacy[-1].created_at
            await self._messages.save()
        return bool(legacy)

    # ------------------------------------------------------------------ rendu

    async def _view(self, conversation: Conversation, member: Member, me: AccountOut) -> ChatConversationOut | None:
        if not await self._visible(conversation, me):
            return None
        at = now()
        everyone = await self._messages.members(conversation.id)
        # À deux, l'autre reste lui-même après avoir refusé : celui qui écrit n'en sait rien.
        direct = conversation.kind == ChatKind.DIRECT.value
        members = [m for m in everyone if direct or m.status in _PRESENT]
        others = [m for m in members if m.account_id != me.id]
        unseen = await self._unseen(conversation, me)
        project: list[ChatProjectOut] = []
        blocked_by_me = restricted = False
        if conversation.kind == ChatKind.DIRECT.value:
            other = others[0] if others else None
            person = (
                await self._person(other.account_id)
                if other
                else PersonOut(handle="", display_name=tr("Compte supprimé"))
            )
            title = other.nickname if other and other.nickname else person.display_name
            subtitle = f"@{person.handle}" if person.handle else ""
            avatars = [person]
            blocked_by_me = other is not None and await self._follows.has_blocked(me.id, other.account_id)
            restricted = other is not None and await self._messages.restricts(me.id, other.account_id)
        elif conversation.kind == ChatKind.PROJECT.value and conversation.project_id is not None:
            team = await self._team(conversation.project_id)
            title = team.title if team else conversation.title
            count = len(team.member_ids) if team else len(members)
            subtitle = " · ".join(p for p in (team.kind if team else "", _members(count)) if p)
            avatars = [await self._person(m.account_id) for m in others[:3]]
            if team is not None:
                project = [
                    ChatProjectOut(
                        id=team.project_id.hex,
                        title=team.title,
                        kind=team.kind,
                        city=team.city,
                        shoot_start=team.shoot_start,
                        shoot_end=team.shoot_end,
                        cover_url=team.cover_url,
                    )
                ]
        else:
            avatars = [await self._person(m.account_id) for m in others[:3]]
            names = [(m.nickname or (await self._person(m.account_id)).display_name).split(" ")[0] for m in others[:4]]
            title = conversation.title or ", ".join(names)
            subtitle = await self._group_subtitle(conversation, members, me)
        animated = self._animated(conversation)
        is_owner = conversation.kind == ChatKind.GROUP.value and conversation.created_by == me.id
        if animated:
            # Celui qui anime, puis ceux qui écrivent, puis les autres ; moi toujours décrit.
            members.sort(key=lambda m: (m.account_id != conversation.created_by, not m.can_write))
        shown = members[: rules.MEMBERS_SHOWN]
        if member not in shown and member.status in _PRESENT:
            shown.append(member)
        last = await self._messages.last_message(conversation.id, member.cleared_at, at, unseen)
        reason = await self._cannot_write(conversation, member, me)
        is_request = await self._is_request(conversation, member, me)
        my_request = ""
        if animated and not self._writes(conversation, member):
            request = await self._messages.write_request(conversation.id, me.id)
            if request is not None and request.status in ("pending", "refused"):
                my_request = request.status
        pending_requests = (
            len(await self._messages.pending_write_requests(conversation.id)) if animated and is_owner else 0
        )
        return ChatConversationOut(
            id=conversation.id.hex,
            kind=ChatKind(conversation.kind),
            title=title,
            subtitle=subtitle,
            avatars=avatars,
            project=project,
            members=[
                ChatMemberOut(
                    person=await self._person(m.account_id),
                    nickname=m.nickname,
                    is_me=m.account_id == me.id,
                    pending=m.status in ("request", "refused"),
                    role=self._role(conversation, m),
                )
                for m in shown
            ],
            is_request=is_request,
            awaiting=await self._unaccepted(conversation, me),
            last_text=await self._preview(last, conversation, me) if last else "",
            last_at=last.created_at if last else conversation.last_message_at,
            unread=await self._messages.unread(
                conversation.id, me.id, _latest(member.last_read_at, member.cleared_at), at, unseen
            ),
            muted=member.muted,
            theme=conversation.theme,
            ephemeral_seconds=conversation.ephemeral_seconds,
            # Pas de « Vu » dans un groupe animé : ses lecteurs n'ont pas à se montrer.
            reads=[] if animated else await self._reads(conversation, others, me),
            can_write=not is_request and not reason,
            cannot_write=reason,
            blocked_by_me=blocked_by_me,
            restricted=restricted,
            write_mode=WriteMode(conversation.write_mode),
            is_owner=is_owner,
            member_count=len(members),
            my_write_request=my_request,
            write_requests=pending_requests,
            invite_link=(conversation.invite_code or "") if is_owner else "",
            description=conversation.description,
            photo_url=await self._photo_url(conversation),
        )

    @staticmethod
    def _role(conversation: Conversation, member: Member) -> MemberRole:
        if conversation.kind != ChatKind.GROUP.value:
            return MemberRole.WRITER
        if member.account_id == conversation.created_by:
            return MemberRole.OWNER
        return MemberRole.WRITER if MessageService._writes(conversation, member) else MemberRole.READER

    async def _group_subtitle(self, conversation: Conversation, members: list[Member], me: AccountOut) -> str:
        """« 5 membres » ; dans un groupe animé, qui y écrit : « Sami K. et 2 autres écrivent · 1 240 membres »."""
        count = _members(len(members))
        if not self._animated(conversation):
            return count
        if conversation.created_by == me.id:
            return tr("Tu l'animes · {members}", members=count)
        owner = await self._person(conversation.created_by)
        others = sum(1 for m in members if m.account_id != conversation.created_by and self._writes(conversation, m))
        if others == 0:
            return tr("{name} écrit · {members}", name=owner.display_name, members=count)
        if others == 1:
            return tr("{name} et 1 autre écrivent · {members}", name=owner.display_name, members=count)
        return tr("{name} et {count} autres écrivent · {members}", name=owner.display_name, count=others, members=count)

    async def _reads(self, conversation: Conversation, others: list[Member], me: AccountOut) -> list[ChatReadOut]:
        """Le « Vu » des autres : jamais dans une demande pas encore acceptée, ni si l'un de nous l'a coupé, ni de
        quelqu'un qui me restreint."""
        if not (await self._prefs(me.id)).read_receipts:
            return []
        reads = []
        for other in others:
            if (
                other.status != "active"
                or other.last_read_at is None
                or not (await self._prefs(other.account_id)).read_receipts
            ):
                continue
            if await self._messages.restricts(other.account_id, me.id):
                continue
            if await self._identity.is_absent(other.account_id):
                continue  # pas de « Vu » d'un compte absent
            person = await self._person(other.account_id)
            reads.append(
                ChatReadOut(
                    handle=person.handle, name=other.nickname or person.display_name, read_at=other.last_read_at
                )
            )
        return reads

    async def _preview(self, message: Message, conversation: Conversation, me: AccountOut) -> str:
        """Le dernier message en une ligne, pour la boîte de réception."""
        if message.kind == ChatMessageKind.SYSTEM.value:
            return await self._system_text(message)
        mine = message.author_id == me.id
        author = await self._person(message.author_id) if message.author_id else None
        name = tr("Toi") if mine else (author.display_name.split(" ")[0] if author else "")
        if message.kind == ChatMessageKind.MEDIA.value:
            return await self._media_preview(message, mine, name)
        if message.kind == ChatMessageKind.VOICE.value:
            text = tr("Message vocal")
        elif message.kind == ChatMessageKind.WORK.value:
            work = await self._work(message.content_id, me) if message.content_id else None
            text = (
                tr("A partagé une œuvre : {title}", title=work.title)
                if work and work.available
                else tr("A partagé une œuvre")
            )
        else:
            text = message.text.strip().split("\n")[0]
        if mine:
            return tr("Toi : {text}", text=_isolated(text))
        if conversation.kind != ChatKind.DIRECT.value:
            return tr("{name} : {text}", name=_isolated(name), text=_isolated(text))
        return text

    async def _media_preview(self, message: Message, mine: bool, name: str) -> str:
        """« Lina a envoyé 3 photos », « Tu as envoyé une vidéo »."""
        items = (await self._messages.media_of([message.id])).get(message.id, [])
        count = max(1, len(items))
        videos = 0
        for item in items:
            try:
                videos += (await self._media.get(item.media_id)).kind is MediaKind.VIDEO
            except NotFoundError:
                continue
        if items and videos == len(items):
            if mine:
                return tr("Tu as envoyé une vidéo") if count == 1 else tr("Tu as envoyé {count} vidéos", count=count)
            if count == 1:
                return tr("{name} a envoyé une vidéo", name=name)
            return tr("{name} a envoyé {count} vidéos", name=name, count=count)
        if mine:
            return tr("Tu as envoyé une photo") if count == 1 else tr("Tu as envoyé {count} photos", count=count)
        if count == 1:
            return tr("{name} a envoyé une photo", name=name)
        return tr("{name} a envoyé {count} photos", name=name, count=count)

    async def _system_text(self, message: Message) -> str:
        """Un message de l'app, dans la langue de qui le lit."""
        return _handles_kept(self._system_line(message))

    def _system_line(self, message: Message) -> str:
        if message.legacy_id is not None:
            return self._projects.system_text(message.text)
        event, _, rest = message.text.partition(":")
        handle, _, value = rest.partition(":")
        if event == "theme":
            return tr("@{handle} a changé le thème de la conversation", handle=handle)
        if event == "ephemeral":
            if value == "0":
                return tr("@{handle} a désactivé les messages éphémères", handle=handle)
            duration = tr("24 heures") if value == str(24 * 3600) else tr("7 jours")
            return tr("@{handle} a activé les messages éphémères : {duration}", handle=handle, duration=duration)
        if event == "title":
            return tr("@{handle} a renommé le groupe « {title} »", handle=handle, title=value)
        if event == "nickname":
            return tr("@{handle} a changé le surnom de @{target}", handle=handle, target=value)
        if event == "added":
            names = ", ".join(f"@{h}" for h in value.split(",") if h)
            return tr("@{handle} a ajouté {names}", handle=handle, names=names)
        if event == "left":
            return tr("@{handle} a quitté le groupe", handle=handle)
        if event == "created":
            return tr("@{handle} a créé le groupe", handle=handle)
        if event == "joined":
            return tr("@{handle} a rejoint le groupe", handle=handle)
        if event == "owner":
            return tr("@{handle} anime maintenant le groupe", handle=handle)
        if event == "writer":
            return tr("@{handle} a donné la parole à @{target}", handle=handle, target=value)
        if event == "write_mode":
            if value == WriteMode.EVERYONE.value:
                return tr("@{handle} a ouvert le groupe : tout le monde y écrit", handle=handle)
            if value == WriteMode.CHOSEN.value:
                return tr("@{handle} choisit maintenant qui écrit dans le groupe", handle=handle)
            return tr("@{handle} écrit seul dans le groupe désormais", handle=handle)
        return ""

    async def _work(self, content_id: uuid.UUID, me: AccountOut) -> ChatWorkOut:
        """Une œuvre partagée, telle que je peux la voir : effacée, retirée ou réservée à ses abonnés, elle est
        indisponible."""
        unavailable = ChatWorkOut(
            id=content_id.hex,
            available=False,
            title="",
            creator=PersonOut(handle="", display_name=""),
            domain="",
            media_kind="",
            cover_url="",
            duration=0,
        )
        try:
            work = await self._contents.get(content_id)
        except NotFoundError:
            return unavailable
        creator = await self._account(work.creator_id)
        if creator is None or await self._identity.is_absent(creator.id):
            return unavailable  # l'œuvre d'un compte absent ne s'affiche plus
        if await self._follows.separated(me.id, creator.id):
            return unavailable
        if creator.is_private and creator.id != me.id and not await self._follows.is_following(me.id, creator.id):
            return unavailable
        media = work.media
        return ChatWorkOut(
            id=work.id.hex,
            available=True,
            title=work.title.strip().split("\n")[0][:120],
            creator=await self._person(creator.id),
            domain=work.domain,
            media_kind=media.kind.value,
            cover_url=media.poster_url or (media.url if media.kind is MediaKind.IMAGE else ""),
            duration=media.duration,
        )

    async def _outs(
        self, messages: Sequence[Message], conversation: Conversation, member: Member, me: AccountOut
    ) -> list[ChatMessageOut]:
        ids = [m.id for m in messages]
        media = await self._messages.media_of(ids)
        reactions = await self._messages.reactions(ids)
        auras = await self._messages.auras(ids)
        blur_requests = member.status == "request" and (await self._prefs(me.id)).blur_unknown
        unaccepted = await self._unaccepted(conversation, me)
        at = now()
        out = []
        for message in messages:
            mine = message.author_id == me.id
            reply = await self._reply(message.reply_to_id, conversation, member)
            gathered: dict[str, list[bool]] = {}
            for reaction in reactions.get(message.id, []):
                gathered.setdefault(reaction.emoji, []).append(reaction.account_id == me.id)
            out.append(
                ChatMessageOut(
                    id=message.id.hex,
                    conversation_id=conversation.id.hex,
                    kind=ChatMessageKind(message.kind),
                    author=[await self._person(message.author_id)] if message.author_id else [],
                    is_mine=mine,
                    text=await self._system_text(message)
                    if message.kind == ChatMessageKind.SYSTEM.value
                    else message.text,
                    media=[
                        await self._media_out(item, blurred=not mine and (item.sensitive or blur_requests))
                        for item in media.get(message.id, [])
                    ],
                    work=[await self._work(message.content_id, me)] if message.content_id else [],
                    reply_to=[reply] if reply else [],
                    reactions=[ChatReactionOut(emoji=e, count=len(who), mine=any(who)) for e, who in gathered.items()],
                    aura=ChatAuraOut(
                        total=sum(a.points for a in auras.get(message.id, [])),
                        mine=next((a.points for a in auras.get(message.id, []) if a.account_id == me.id), 0),
                    ),
                    forwarded=message.forwarded,
                    edited=message.edited_at is not None,
                    ephemeral=message.expires_at is not None,
                    editable=mine
                    and message.kind == ChatMessageKind.TEXT.value
                    and rules.can_edit(message.created_at, at),
                    deletable=mine and rules.can_delete(message.created_at, at, unaccepted=unaccepted),
                    delete_until=message.created_at + rules.DELETE_WINDOW,
                    created_at=message.created_at,
                )
            )
        return out

    async def _reply(
        self, reply_id: uuid.UUID | None, conversation: Conversation, member: Member
    ) -> ChatReplyOut | None:
        if reply_id is None:
            return None
        quoted = await self._messages.message(reply_id)
        if quoted is None or quoted.conversation_id != conversation.id or quoted.kind.startswith(rules.WITHDRAWN):
            return None
        if member.cleared_at is not None and quoted.created_at <= member.cleared_at:
            return None
        author = await self._person(quoted.author_id) if quoted.author_id else None
        if quoted.kind == ChatMessageKind.VOICE.value:
            items = (await self._messages.media_of([quoted.id])).get(quoted.id, [])
            seconds = 0
            if items:
                try:
                    seconds = round((await self._media.get(items[0].media_id)).duration)
                except NotFoundError:
                    seconds = 0
            preview = tr("Message vocal · {duration}", duration=f"{seconds // 60}:{seconds % 60:02d}")
        elif quoted.kind == ChatMessageKind.MEDIA.value:
            preview = quoted.text.strip().split("\n")[0] or tr("Photo ou vidéo")
        elif quoted.kind == ChatMessageKind.WORK.value:
            preview = tr("Une œuvre")
        else:
            preview = quoted.text.strip().split("\n")[0]
        return ChatReplyOut(id=quoted.id.hex, author_name=author.display_name if author else "", preview=preview[:140])

    async def _media_out(self, item: MessageMedia, *, blurred: bool) -> ChatMediaOut:
        try:
            media = await self._media.get(item.media_id)
        except NotFoundError:
            return ChatMediaOut(
                id=item.media_id.hex,
                kind="image",
                url="",
                width=0,
                height=0,
                duration=0,
                poster_url="",
                dominant_color="",
                blurred=False,
            )
        return ChatMediaOut(
            id=media.id.hex,
            kind=media.kind.value,
            url=media.url,
            width=media.width,
            height=media.height,
            duration=media.duration,
            poster_url=media.poster_url,
            dominant_color=media.dominant_color,
            blurred=blurred and media.kind is not MediaKind.AUDIO,
            eco_url=media.eco_url,
            standard_url=media.standard_url,
            stream_url=media.stream_url,
        )


# Les langues écrites de droite à gauche.
_RIGHT_TO_LEFT = frozenset({"ar", "he", "fa", "ur"})


def _isolated(text: str) -> str:
    """Un texte cité dans une phrase de l'app (« أنت: Je vous envoie trois essais ce soir. ») : de droite à gauche, il est
    isolé (U+2068…U+2069) pour garder son propre sens ; sinon son point final passe au mauvais bout de la ligne."""
    if current_language().split("-")[0] in _RIGHT_TO_LEFT:
        return f"\u2068{text}\u2069"
    return text


def _handles_kept(text: str) -> str:
    """Une phrase de l'app qui nomme des identifiants (« أضاف @camille @jade ») : de droite à gauche, le « @ » se
    détache de l'identifiant à l'affichage (« camille@ ») ; une marque invisible de sens de lecture (U+200E) le garde
    devant."""
    if current_language().split("-")[0] in _RIGHT_TO_LEFT:
        return text.replace("@", "\u200e@")
    return text


def _members(count: int) -> str:
    """« 1 membre », « 5 membres »."""
    return tr("1 membre") if count == 1 else tr("{count} membres", count=count)


def _latest(*dates: datetime | None) -> datetime | None:
    known = [d for d in dates if d is not None]
    return max(known) if known else None

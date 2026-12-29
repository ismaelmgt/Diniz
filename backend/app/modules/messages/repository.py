import uuid
from collections.abc import Collection, Sequence
from datetime import datetime

from sqlalchemy import ColumnElement, delete, func, or_, select, update
from sqlalchemy.ext.asyncio import AsyncSession

from app.modules.messages import rules
from app.modules.messages.models import (
    Conversation,
    Member,
    Message,
    MessageAura,
    MessageMedia,
    MessagePrefs,
    Pin,
    Reaction,
    Restriction,
    WriteRequest,
)


def _shown(without: Collection[uuid.UUID] = ()) -> list[ColumnElement[bool]]:
    """Ce qui se montre : ni un message retiré par la modération, ni ceux des comptes `without` (bloqués)."""
    conditions = [~Message.kind.startswith(rules.WITHDRAWN)]
    if without:
        conditions.append(or_(Message.author_id.is_(None), Message.author_id.not_in(without)))
    return conditions


class MessageRepository:
    def __init__(self, session: AsyncSession) -> None:
        self._session = session

    async def save(self) -> None:
        await self._session.commit()

    # Conversations et membres

    async def conversation(self, conversation_id: uuid.UUID) -> Conversation | None:
        return await self._session.get(Conversation, conversation_id)

    async def by_pair(self, key: str) -> Conversation | None:
        return await self._session.scalar(select(Conversation).where(Conversation.pair_key == key))

    async def by_project(self, project_id: uuid.UUID) -> Conversation | None:
        return await self._session.scalar(select(Conversation).where(Conversation.project_id == project_id))

    async def by_invite(self, code: str) -> Conversation | None:
        return await self._session.scalar(select(Conversation).where(Conversation.invite_code == code))

    async def add_conversation(self, conversation: Conversation, members: Sequence[Member]) -> Conversation:
        self._session.add(conversation)
        await self._session.flush()
        for member in members:
            member.conversation_id = conversation.id
            self._session.add(member)
        await self._session.flush()
        return conversation

    async def add_member(self, member: Member) -> None:
        self._session.add(member)
        await self._session.flush()

    async def member(self, conversation_id: uuid.UUID, account_id: uuid.UUID) -> Member | None:
        return await self._session.scalar(
            select(Member).where(Member.conversation_id == conversation_id, Member.account_id == account_id)
        )

    async def members(self, conversation_id: uuid.UUID) -> Sequence[Member]:
        query = select(Member).where(Member.conversation_id == conversation_id).order_by(Member.joined_at)
        return (await self._session.scalars(query)).all()

    async def memberships(self, account_id: uuid.UUID) -> Sequence[tuple[Member, Conversation]]:
        """Mes conversations (hors celles que j'ai quittées ou refusées), la plus récente d'abord."""
        query = (
            select(Member, Conversation)
            .join(Conversation, Conversation.id == Member.conversation_id)
            .where(Member.account_id == account_id, Member.status.in_(("active", "request")))
            .order_by(Conversation.last_message_at.desc())
        )
        return [(m, c) for m, c in (await self._session.execute(query)).all()]

    async def delete_conversation(self, conversation_id: uuid.UUID) -> None:
        """Efface la conversation et tout ce qu'elle contient, des deux côtés, sans retour."""
        ids = select(Message.id).where(Message.conversation_id == conversation_id)
        await self._session.execute(delete(Reaction).where(Reaction.message_id.in_(ids)))
        await self._session.execute(delete(MessageAura).where(MessageAura.message_id.in_(ids)))
        await self._session.execute(delete(WriteRequest).where(WriteRequest.conversation_id == conversation_id))
        await self._session.execute(delete(MessageMedia).where(MessageMedia.message_id.in_(ids)))
        await self._session.execute(delete(Message).where(Message.conversation_id == conversation_id))
        await self._session.execute(delete(Member).where(Member.conversation_id == conversation_id))
        await self._session.execute(delete(Pin).where(Pin.conversation_id == conversation_id))
        await self._session.execute(delete(Conversation).where(Conversation.id == conversation_id))

    # Messages

    async def message(self, message_id: uuid.UUID) -> Message | None:
        return await self._session.get(Message, message_id)

    async def messages(
        self,
        conversation_id: uuid.UUID,
        *,
        since: datetime | None,
        now: datetime,
        before: Message | None = None,
        after: Message | None = None,
        without: Collection[uuid.UUID] = (),
        limit: int,
    ) -> list[Message]:
        """Une page de messages, du plus ancien au plus récent : les derniers, ceux d'avant `before`, ou ceux
        d'après `after`. Sans ceux d'avant `since` (supprimée de mon côté) ni les éphémères passés."""
        query = select(Message).where(
            Message.conversation_id == conversation_id,
            or_(Message.expires_at.is_(None), Message.expires_at > now),
            *_shown(without),
        )
        if since is not None:
            query = query.where(Message.created_at > since)
        if after is not None:
            query = query.where(
                or_(
                    Message.created_at > after.created_at,
                    (Message.created_at == after.created_at) & (Message.id > after.id),
                )
            )
            rows = (await self._session.scalars(query.order_by(Message.created_at, Message.id).limit(limit))).all()
            return list(rows)
        if before is not None:
            query = query.where(
                or_(
                    Message.created_at < before.created_at,
                    (Message.created_at == before.created_at) & (Message.id < before.id),
                )
            )
        rows = (
            await self._session.scalars(query.order_by(Message.created_at.desc(), Message.id.desc()).limit(limit))
        ).all()
        return list(reversed(rows))

    async def last_message(
        self,
        conversation_id: uuid.UUID,
        since: datetime | None,
        now: datetime,
        without: Collection[uuid.UUID] = (),
    ) -> Message | None:
        page = await self.messages(conversation_id, since=since, now=now, without=without, limit=1)
        return page[0] if page else None

    async def unread(
        self,
        conversation_id: uuid.UUID,
        account_id: uuid.UUID,
        since: datetime | None,
        now: datetime,
        without: Collection[uuid.UUID] = (),
    ) -> int:
        query = select(func.count()).where(
            Message.conversation_id == conversation_id,
            or_(Message.author_id.is_(None), Message.author_id != account_id),
            or_(Message.expires_at.is_(None), Message.expires_at > now),
            *_shown(without),
        )
        if since is not None:
            query = query.where(Message.created_at > since)
        return int(await self._session.scalar(query) or 0)

    async def add_message(self, message: Message, media: Sequence[MessageMedia] = ()) -> Message:
        self._session.add(message)
        await self._session.flush()
        for position, item in enumerate(media):
            item.message_id = message.id
            item.position = position
            self._session.add(item)
        await self._session.flush()
        return message

    async def media_of(self, message_ids: Sequence[uuid.UUID]) -> dict[uuid.UUID, list[MessageMedia]]:
        found: dict[uuid.UUID, list[MessageMedia]] = {}
        if not message_ids:
            return found
        query = select(MessageMedia).where(MessageMedia.message_id.in_(message_ids)).order_by(MessageMedia.position)
        for item in (await self._session.scalars(query)).all():
            found.setdefault(item.message_id, []).append(item)
        return found

    async def media_in_use(self, media_id: uuid.UUID) -> bool:
        """Un message le montre encore, ou un groupe l'a pour photo."""
        shown = await self._session.scalar(select(func.count()).where(MessageMedia.media_id == media_id))
        return bool(shown or await self._session.scalar(select(func.count()).where(Conversation.photo_id == media_id)))

    async def all_media(self, conversation_id: uuid.UUID) -> Sequence[uuid.UUID]:
        """Les fichiers envoyés dans une conversation (hors l'ancienne discussion d'un projet)."""
        query = (
            select(MessageMedia.media_id)
            .join(Message, Message.id == MessageMedia.message_id)
            .where(Message.conversation_id == conversation_id, Message.legacy_id.is_(None))
        )
        return (await self._session.scalars(query)).all()

    async def media_by_author(self, account_id: uuid.UUID) -> Sequence[uuid.UUID]:
        query = (
            select(MessageMedia.media_id)
            .join(Message, Message.id == MessageMedia.message_id)
            .where(Message.author_id == account_id, Message.legacy_id.is_(None))
        )
        return (await self._session.scalars(query)).all()

    async def by_author(self, account_id: uuid.UUID) -> Sequence[tuple[Message, Conversation]]:
        """Tout ce qu'un compte a écrit, dans l'ordre (la copie de ses données)."""
        query = (
            select(Message, Conversation)
            .join(Conversation, Conversation.id == Message.conversation_id)
            .where(Message.author_id == account_id)
            .order_by(Message.created_at)
        )
        return [(m, c) for m, c in (await self._session.execute(query)).all()]

    async def withdraw(self, message_id: uuid.UUID) -> bool:
        """La modération retire un message : il ne paraît plus nulle part. Faux s'il n'existe plus."""
        message = await self.message(message_id)
        if message is None:
            return False
        if not message.kind.startswith(rules.WITHDRAWN):
            message.kind = rules.WITHDRAWN + message.kind
        await self.save()
        return True

    async def give_back(self, message_id: uuid.UUID) -> None:
        """Un recours accepté : le message retiré reparaît, à sa place."""
        message = await self.message(message_id)
        if message is not None:
            message.kind = message.kind.removeprefix(rules.WITHDRAWN)
            await self.save()

    async def delete_message(self, message: Message) -> list[uuid.UUID]:
        """Efface le message sans trace (ses réactions, ses médias, la citation dans les réponses) ; rend ses médias."""
        media = [m.media_id for m in (await self.media_of([message.id])).get(message.id, [])]
        await self._session.execute(delete(Reaction).where(Reaction.message_id == message.id))
        await self._session.execute(delete(MessageAura).where(MessageAura.message_id == message.id))
        await self._session.execute(delete(MessageMedia).where(MessageMedia.message_id == message.id))
        await self._session.execute(update(Message).where(Message.reply_to_id == message.id).values(reply_to_id=None))
        await self._session.delete(message)
        await self._session.flush()
        return media

    async def expired(self, now: datetime) -> Sequence[Message]:
        query = select(Message).where(Message.expires_at.is_not(None), Message.expires_at <= now)
        return (await self._session.scalars(query)).all()

    async def search(
        self,
        conversation_id: uuid.UUID,
        words: str,
        since: datetime | None,
        now: datetime,
        without: Collection[uuid.UUID] = (),
    ) -> list[Message]:
        query = select(Message).where(
            Message.conversation_id == conversation_id,
            func.lower(Message.text).contains(words.lower()),
            Message.kind != "system",
            or_(Message.expires_at.is_(None), Message.expires_at > now),
            *_shown(without),
        )
        if since is not None:
            query = query.where(Message.created_at > since)
        rows = (await self._session.scalars(query.order_by(Message.created_at.desc()).limit(100))).all()
        return list(rows)

    async def with_kind(
        self,
        conversation_id: uuid.UUID,
        kinds: Sequence[str],
        since: datetime | None,
        now: datetime,
        without: Collection[uuid.UUID] = (),
    ) -> list[Message]:
        query = select(Message).where(
            Message.conversation_id == conversation_id,
            Message.kind.in_(kinds),
            or_(Message.expires_at.is_(None), Message.expires_at > now),
            *_shown(without),
        )
        if since is not None:
            query = query.where(Message.created_at > since)
        return list((await self._session.scalars(query.order_by(Message.created_at.desc()).limit(200))).all())

    async def imported(self, legacy_id: uuid.UUID) -> bool:
        return bool(await self._session.scalar(select(func.count()).where(Message.legacy_id == legacy_id)))

    # Réactions

    async def reactions(self, message_ids: Sequence[uuid.UUID]) -> dict[uuid.UUID, list[Reaction]]:
        found: dict[uuid.UUID, list[Reaction]] = {}
        if not message_ids:
            return found
        query = select(Reaction).where(Reaction.message_id.in_(message_ids)).order_by(Reaction.created_at)
        for reaction in (await self._session.scalars(query)).all():
            found.setdefault(reaction.message_id, []).append(reaction)
        return found

    async def reaction(self, message_id: uuid.UUID, account_id: uuid.UUID) -> Reaction | None:
        return await self._session.scalar(
            select(Reaction).where(Reaction.message_id == message_id, Reaction.account_id == account_id)
        )

    async def add_reaction(self, reaction: Reaction) -> None:
        self._session.add(reaction)
        await self._session.flush()

    async def remove_reaction(self, reaction: Reaction) -> None:
        await self._session.delete(reaction)
        await self._session.flush()

    # Aura des messages

    async def auras(self, message_ids: Sequence[uuid.UUID]) -> dict[uuid.UUID, list[MessageAura]]:
        found: dict[uuid.UUID, list[MessageAura]] = {}
        if not message_ids:
            return found
        query = select(MessageAura).where(MessageAura.message_id.in_(message_ids))
        for aura in (await self._session.scalars(query)).all():
            found.setdefault(aura.message_id, []).append(aura)
        return found

    async def aura(self, message_id: uuid.UUID, account_id: uuid.UUID) -> MessageAura | None:
        return await self._session.scalar(
            select(MessageAura).where(MessageAura.message_id == message_id, MessageAura.account_id == account_id)
        )

    async def add_aura(self, aura: MessageAura) -> None:
        self._session.add(aura)
        await self._session.flush()

    async def remove_aura(self, aura: MessageAura) -> None:
        await self._session.delete(aura)
        await self._session.flush()

    # Demandes pour écrire

    async def write_request(self, conversation_id: uuid.UUID, account_id: uuid.UUID) -> WriteRequest | None:
        return await self._session.scalar(
            select(WriteRequest).where(
                WriteRequest.conversation_id == conversation_id, WriteRequest.account_id == account_id
            )
        )

    async def pending_write_requests(self, conversation_id: uuid.UUID) -> Sequence[WriteRequest]:
        """Celles de membres encore là : qui est parti ne demande plus rien."""
        query = (
            select(WriteRequest)
            .join(
                Member,
                (Member.conversation_id == WriteRequest.conversation_id)
                & (Member.account_id == WriteRequest.account_id),
            )
            .where(
                WriteRequest.conversation_id == conversation_id,
                WriteRequest.status == "pending",
                Member.status == "active",
            )
            .order_by(WriteRequest.created_at)
        )
        return (await self._session.scalars(query)).all()

    async def drop_pending_request(self, conversation_id: uuid.UUID, account_id: uuid.UUID) -> None:
        await self._session.execute(
            delete(WriteRequest).where(
                WriteRequest.conversation_id == conversation_id,
                WriteRequest.account_id == account_id,
                WriteRequest.status == "pending",
            )
        )

    async def groups_created_by(self, account_id: uuid.UUID) -> Sequence[Conversation]:
        query = select(Conversation).where(Conversation.kind == "group", Conversation.created_by == account_id)
        return (await self._session.scalars(query)).all()

    async def add_write_request(self, request: WriteRequest) -> None:
        self._session.add(request)
        await self._session.flush()

    # Réglages et restrictions

    # Épingles

    async def pins(self, account_id: uuid.UUID) -> set[uuid.UUID]:
        """Les conversations que j'ai épinglées."""
        return set((await self._session.scalars(select(Pin.conversation_id).where(Pin.account_id == account_id))).all())

    async def pin(self, account_id: uuid.UUID, conversation_id: uuid.UUID) -> None:
        if await self._session.get(Pin, (account_id, conversation_id)) is None:
            self._session.add(Pin(account_id=account_id, conversation_id=conversation_id))

    async def unpin(self, account_id: uuid.UUID, conversation_id: uuid.UUID) -> None:
        await self._session.execute(
            delete(Pin).where(Pin.account_id == account_id, Pin.conversation_id == conversation_id)
        )

    async def prefs(self, account_id: uuid.UUID) -> MessagePrefs | None:
        return await self._session.get(MessagePrefs, account_id)

    async def save_prefs(self, prefs: MessagePrefs) -> None:
        await self._session.merge(prefs)
        await self._session.flush()

    async def restricts(self, account_id: uuid.UUID, other_id: uuid.UUID) -> bool:
        return bool(
            await self._session.scalar(
                select(func.count()).where(Restriction.account_id == account_id, Restriction.restricted_id == other_id)
            )
        )

    async def restrict(self, account_id: uuid.UUID, other_id: uuid.UUID) -> None:
        if not await self.restricts(account_id, other_id):
            self._session.add(Restriction(account_id=account_id, restricted_id=other_id))
            await self._session.flush()

    async def unrestrict(self, account_id: uuid.UUID, other_id: uuid.UUID) -> None:
        await self._session.execute(
            delete(Restriction).where(Restriction.account_id == account_id, Restriction.restricted_id == other_id)
        )

    # Effacement d'un compte

    async def forget(self, account_id: uuid.UUID) -> None:
        """Ses messages, ses réactions, sa place dans les conversations, ses réglages : tout part."""
        mine = select(Message.id).where(Message.author_id == account_id)
        await self._session.execute(delete(Reaction).where(Reaction.message_id.in_(mine)))
        await self._session.execute(delete(Reaction).where(Reaction.account_id == account_id))
        await self._session.execute(delete(MessageAura).where(MessageAura.message_id.in_(mine)))
        await self._session.execute(delete(MessageAura).where(MessageAura.account_id == account_id))
        await self._session.execute(delete(WriteRequest).where(WriteRequest.account_id == account_id))
        await self._session.execute(delete(MessageMedia).where(MessageMedia.message_id.in_(mine)))
        await self._session.execute(update(Message).where(Message.reply_to_id.in_(mine)).values(reply_to_id=None))
        await self._session.execute(delete(Message).where(Message.author_id == account_id))
        await self._session.execute(delete(Member).where(Member.account_id == account_id))
        await self._session.execute(delete(Pin).where(Pin.account_id == account_id))
        await self._session.execute(delete(MessagePrefs).where(MessagePrefs.account_id == account_id))
        await self._session.execute(
            delete(Restriction).where(
                or_(Restriction.account_id == account_id, Restriction.restricted_id == account_id)
            )
        )
        await self._session.commit()

import uuid
from datetime import datetime

from sqlalchemy import delete, func, select, update
from sqlalchemy.ext.asyncio import AsyncSession
from sqlalchemy.orm import aliased

from app.modules.content.models import (
    Content,
    ContentCredit,
    ContentDress,
    ContentMedia,
    ContentModeration,
    ContentPage,
    ContentReply,
    ContentWarning,
)

# Les réponses de l'écho vivent dans l'écho : ni dans les fils, ni dans l'atelier de leur auteur.
_NOT_A_REPLY = Content.id.not_in(select(ContentReply.content_id))
# Une œuvre masquée ou retirée par la modération n'apparaît dans aucune liste.
_VISIBLE = Content.id.not_in(select(ContentModeration.content_id))


class ContentRepository:
    def __init__(self, session: AsyncSession) -> None:
        self._session = session

    async def add(self, content: Content) -> Content:
        self._session.add(content)
        await self._session.commit()
        await self._session.refresh(content)
        return content

    async def get(self, content_id: uuid.UUID) -> Content | None:
        return await self._session.get(Content, content_id)

    async def ids_by_creator(self, creator_id: uuid.UUID) -> list[uuid.UUID]:
        """Toutes ses œuvres : suites de l'infini et œuvres retirées par la modération comprises."""
        query = select(Content.id).where(Content.creator_id == creator_id).order_by(Content.created_at.desc())
        return list(await self._session.scalars(query))

    async def by_creator(self, creator_id: uuid.UUID, limit: int) -> list[Content]:
        query = (
            select(Content)
            .where(Content.creator_id == creator_id, _NOT_A_REPLY, _VISIBLE)
            .order_by(Content.created_at.desc())
            .limit(limit)
        )
        return list(await self._session.scalars(query))

    async def recent(self, limit: int, domain: str | None, with_continuations: bool = False) -> list[Content]:
        """Les œuvres récentes ; `with_continuations` : les suites de l'infini comprises (classements des salons)."""
        query = select(Content).where(_VISIBLE).order_by(Content.created_at.desc()).limit(limit)
        if not with_continuations:
            query = query.where(_NOT_A_REPLY)
        if domain is not None:
            query = query.where(Content.domain == domain)
        return list(await self._session.scalars(query))

    async def recent_ids(
        self, limit: int, domain: str | None, with_continuations: bool = False
    ) -> list[tuple[uuid.UUID, str]]:
        """Comme `recent`, en identifiants et salons seulement : de quoi classer une fenêtre sans lire les œuvres."""
        query = select(Content.id, Content.domain).where(_VISIBLE).order_by(Content.created_at.desc()).limit(limit)
        if not with_continuations:
            query = query.where(_NOT_A_REPLY)
        if domain is not None:
            query = query.where(Content.domain == domain)
        return [(row[0], row[1]) for row in await self._session.execute(query)]

    async def briefs(
        self,
        *,
        ids: list[uuid.UUID] | None = None,
        creators: list[uuid.UUID] | None = None,
        limit: int | None = None,
        with_replies: bool = False,
    ) -> list[tuple[uuid.UUID, uuid.UUID, str, datetime, uuid.UUID | None]]:
        """(id, créateur, domaine, date, battle) des œuvres visibles hors suites de l'infini, les plus récentes
        d'abord : de quoi choisir un fil sans construire chaque œuvre."""
        query = (
            select(Content.id, Content.creator_id, Content.domain, Content.created_at, Content.battle_id)
            .where(_VISIBLE)
            .order_by(Content.created_at.desc())
        )
        if ids is None and not with_replies:
            query = query.where(_NOT_A_REPLY)
        if ids is not None:
            query = query.where(Content.id.in_(ids))
        if creators is not None:
            query = query.where(Content.creator_id.in_(creators))
        if limit is not None:
            query = query.limit(limit)
        return [(i, c, d, t, b) for i, c, d, t, b in (await self._session.execute(query)).all()]

    async def battle_candidates(self, domain: str, limit: int) -> list[tuple[uuid.UUID, uuid.UUID, datetime]]:
        """(id, créateur, date) des œuvres d'un salon ouvertes aux battles, les plus récentes d'abord : des œuvres
        publiées (pas des participations à une battle), visibles, hors suites de l'infini."""
        query = (
            select(Content.id, Content.creator_id, Content.created_at)
            .where(
                _VISIBLE,
                _NOT_A_REPLY,
                Content.domain == domain,
                Content.battle_open.is_(True),
                Content.battle_id.is_(None),
            )
            .order_by(Content.created_at.desc())
            .limit(limit)
        )
        return [(i, c, t) for i, c, t in (await self._session.execute(query)).all()]

    async def remixes_of(self, content_id: uuid.UUID, limit: int = 50) -> list[Content]:
        """Les remix visibles d'une œuvre, les plus récents d'abord."""
        rows = await self._session.scalars(
            select(Content)
            .where(Content.remix_of_id == content_id, _VISIBLE)
            .order_by(Content.created_at.desc())
            .limit(limit)
        )
        return list(rows)

    async def remixes_received(self, creator_id: uuid.UUID, limit: int) -> list[Content]:
        """Les remix des œuvres de ce créateur (par d'autres), les plus récents d'abord : pour ses Mentions."""
        original = aliased(Content)
        rows = await self._session.scalars(
            select(Content)
            .join(original, original.id == Content.remix_of_id)
            .where(original.creator_id == creator_id, Content.creator_id != creator_id, _VISIBLE)
            .order_by(Content.created_at.desc())
            .limit(limit)
        )
        return list(rows)

    async def battle_entry_ids(self, battle_id: uuid.UUID) -> list[uuid.UUID]:
        return list(await self._session.scalars(select(Content.id).where(Content.battle_id == battle_id, _VISIBLE)))

    async def creators_in(self, domain: str) -> list[uuid.UUID]:
        return list(await self._session.scalars(select(Content.creator_id).where(Content.domain == domain).distinct()))

    async def add_media(self, content_id: uuid.UUID, media_ids: list[uuid.UUID]) -> None:
        for position, media_id in enumerate(media_ids, start=1):
            self._session.add(ContentMedia(content_id=content_id, media_id=media_id, position=position))
        await self._session.commit()

    async def extra_media(self, content_id: uuid.UUID) -> list[uuid.UUID]:
        rows = await self._session.scalars(
            select(ContentMedia.media_id).where(ContentMedia.content_id == content_id).order_by(ContentMedia.position)
        )
        return list(rows)

    async def credits(self, content_id: uuid.UUID) -> list[ContentCredit]:
        rows = await self._session.scalars(
            select(ContentCredit).where(ContentCredit.content_id == content_id).order_by(ContentCredit.position)
        )
        return list(rows)

    async def visible_many(self, content_ids: list[uuid.UUID]) -> list[Content]:
        """Ces œuvres, sauf celles masquées ou retirées par la modération."""
        if not content_ids:
            return []
        return list(await self._session.scalars(select(Content).where(Content.id.in_(content_ids), _VISIBLE)))

    async def by_creators(self, creator_ids: list[uuid.UUID], limit: int) -> dict[uuid.UUID, list[Content]]:
        """`by_creator` pour plusieurs comptes en une requête : les `limit` plus récentes de chacun."""
        found: dict[uuid.UUID, list[Content]] = {i: [] for i in creator_ids}
        if not creator_ids:
            return found
        query = (
            select(Content)
            .where(Content.creator_id.in_(creator_ids), _NOT_A_REPLY, _VISIBLE)
            .order_by(Content.created_at.desc())
        )
        for content in await self._session.scalars(query):
            if len(found[content.creator_id]) < limit:
                found[content.creator_id].append(content)
        return found

    async def credited_many(self, account_ids: list[uuid.UUID], limit: int) -> dict[uuid.UUID, list[Content]]:
        """`credited` pour plusieurs comptes en une requête."""
        found: dict[uuid.UUID, list[Content]] = {i: [] for i in account_ids}
        if not account_ids:
            return found
        query = (
            select(ContentCredit.account_id, Content)
            .join(Content, Content.id == ContentCredit.content_id)
            .where(ContentCredit.account_id.in_(account_ids), ContentCredit.status == "confirmed", _VISIBLE)
            .order_by(Content.created_at.desc())
        )
        seen: set[tuple[uuid.UUID, uuid.UUID]] = set()
        for account_id, content in (await self._session.execute(query)).all():
            if (account_id, content.id) not in seen and len(found[account_id]) < limit:
                seen.add((account_id, content.id))
                found[account_id].append(content)
        return found

    async def credits_of(self, content_ids: list[uuid.UUID]) -> dict[uuid.UUID, list[ContentCredit]]:
        """Les crédits de plusieurs œuvres en une requête, chacune dans l'ordre de ses crédits."""
        found: dict[uuid.UUID, list[ContentCredit]] = {i: [] for i in content_ids}
        if not content_ids:
            return found
        query = select(ContentCredit).where(ContentCredit.content_id.in_(content_ids)).order_by(ContentCredit.position)
        for credit in await self._session.scalars(query):
            found[credit.content_id].append(credit)
        return found

    async def credited(self, account_id: uuid.UUID, limit: int) -> list[Content]:
        """Œuvres où ce compte est crédité et l'a confirmé (pas forcément les siennes)."""
        ids = select(ContentCredit.content_id).where(
            ContentCredit.account_id == account_id, ContentCredit.status == "confirmed"
        )
        query = select(Content).where(Content.id.in_(ids), _VISIBLE).order_by(Content.created_at.desc()).limit(limit)
        return list(await self._session.scalars(query))

    async def set_domain(self, content: Content, domain: str) -> None:
        content.domain = domain
        await self._session.commit()

    async def update(self, content: Content, title: str, credits: list[tuple[uuid.UUID, str]]) -> list[uuid.UUID]:
        """Remplace les crédits ; une personne déjà créditée au même rôle garde sa réponse.

        Renvoie les comptes nouvellement crédités, qui doivent confirmer.
        """
        content.title = title
        before = {(c.account_id, c.role): c.status for c in await self.credits(content.id)}
        await self._session.execute(delete(ContentCredit).where(ContentCredit.content_id == content.id))
        added = []
        for position, (account_id, role) in enumerate(credits):
            status = before.get((account_id, role)) or ("confirmed" if account_id == content.creator_id else "pending")
            if (account_id, role) not in before and status == "pending":
                added.append(account_id)
            self._session.add(
                ContentCredit(content_id=content.id, account_id=account_id, role=role, position=position, status=status)
            )
        await self._session.commit()
        return added

    async def pending_credits(self, account_id: uuid.UUID) -> list[ContentCredit]:
        """Crédits qui attendent la confirmation de ce compte."""
        rows = await self._session.scalars(
            select(ContentCredit)
            .where(ContentCredit.account_id == account_id, ContentCredit.status == "pending")
            .order_by(ContentCredit.id)
        )
        return list(rows)

    async def credits_received(self, account_id: uuid.UUID, limit: int) -> list[tuple[ContentCredit, datetime]]:
        """Les crédits reçus (pas ceux refusés), avec la date de l'œuvre, les plus récents d'abord."""
        rows = await self._session.execute(
            select(ContentCredit, Content.created_at)
            .join(Content, Content.id == ContentCredit.content_id)
            .where(ContentCredit.account_id == account_id, ContentCredit.status != "declined")
            .order_by(Content.created_at.desc())
            .limit(limit)
        )
        return [(row[0], row[1]) for row in rows]

    async def credit(self, credit_id: uuid.UUID) -> ContentCredit | None:
        return await self._session.get(ContentCredit, credit_id)

    async def save(self) -> None:
        await self._session.commit()

    async def delete(self, content: Content) -> None:
        # Ses réponses restent, sans mère ; elle-même quitte la chaîne à laquelle elle répondait.
        await self._session.execute(
            update(ContentReply).where(ContentReply.parent_id == content.id).values(parent_id=None)
        )
        await self._session.execute(delete(ContentReply).where(ContentReply.content_id == content.id))
        await self._session.execute(delete(ContentMedia).where(ContentMedia.content_id == content.id))
        await self._session.execute(delete(ContentCredit).where(ContentCredit.content_id == content.id))
        await self._session.execute(delete(ContentDress).where(ContentDress.content_id == content.id))
        await self._session.execute(delete(ContentPage).where(ContentPage.content_id == content.id))
        await self._session.delete(content)
        await self._session.commit()

    async def existing(self, content_ids: list[uuid.UUID]) -> set[uuid.UUID]:
        if not content_ids:
            return set()
        return set(await self._session.scalars(select(Content.id).where(Content.id.in_(content_ids), _VISIBLE)))

    # ─── L'écho : les réponses ───

    async def add_reply(self, content_id: uuid.UUID, parent_id: uuid.UUID) -> None:
        self._session.add(ContentReply(content_id=content_id, parent_id=parent_id))
        await self._session.commit()

    async def reply(self, content_id: uuid.UUID) -> ContentReply | None:
        return await self._session.get(ContentReply, content_id)

    async def replies_to(self, parent_id: uuid.UUID, limit: int) -> list[Content]:
        """Les réponses à une œuvre, la plus récente d'abord."""
        query = (
            select(Content)
            .join(ContentReply, ContentReply.content_id == Content.id)
            .where(ContentReply.parent_id == parent_id, _VISIBLE)
            .order_by(ContentReply.created_at.desc())
            .limit(limit)
        )
        return list(await self._session.scalars(query))

    async def echo_mothers(self, limit: int) -> list[uuid.UUID]:
        """Les mères de l'écho : les œuvres qui ont reçu au moins une réponse et n'en sont pas une elles-mêmes
        (ou plus : leur mère a été supprimée), celle qui a reçu une réponse le plus récemment d'abord."""
        last = func.max(ContentReply.created_at).label("last")
        answered = (
            select(ContentReply.parent_id.label("mother_id"), last)
            .where(ContentReply.parent_id.is_not(None))
            .group_by(ContentReply.parent_id)
            .subquery()
        )
        still_replying = select(ContentReply.content_id).where(ContentReply.parent_id.is_not(None))
        query = (
            select(answered.c.mother_id)
            .where(
                answered.c.mother_id.not_in(still_replying),
                answered.c.mother_id.not_in(select(ContentModeration.content_id)),
            )
            .order_by(answered.c.last.desc())
            .limit(limit)
        )
        return [mother for mother in await self._session.scalars(query) if mother is not None]

    async def replies_by(self, creator_id: uuid.UUID, limit: int) -> list[Content]:
        """Les réponses de ce créateur, la plus récente d'abord."""
        query = (
            select(Content)
            .join(ContentReply, ContentReply.content_id == Content.id)
            .where(Content.creator_id == creator_id, _VISIBLE)
            .order_by(Content.created_at.desc())
            .limit(limit)
        )
        return list(await self._session.scalars(query))

    async def thread_links(self, parent_ids: list[uuid.UUID]) -> list[tuple[uuid.UUID, uuid.UUID, datetime]]:
        """Les suites directes de ces œuvres : (suite, œuvre continuée, date), la plus ancienne d'abord."""
        if not parent_ids:
            return []
        query = (
            select(ContentReply.content_id, ContentReply.parent_id, ContentReply.created_at)
            .where(ContentReply.parent_id.in_(parent_ids))
            .order_by(ContentReply.created_at)
        )
        rows = (await self._session.execute(query)).all()
        return [(row[0], row[1], row[2]) for row in rows if row[1] is not None]

    async def reply_children(self, parent_ids: list[uuid.UUID]) -> list[uuid.UUID]:
        """Les réponses directes à ces œuvres (pour compter une chaîne entière)."""
        if not parent_ids:
            return []
        return list(
            await self._session.scalars(select(ContentReply.content_id).where(ContentReply.parent_id.in_(parent_ids)))
        )

    async def set_dress(self, content_id: uuid.UUID, style: str) -> None:
        self._session.add(ContentDress(content_id=content_id, style=style))
        await self._session.commit()

    async def set_page(
        self, content_id: uuid.UUID, layout: str, paper: str, heading: str, body: str, more_json: str = "[]"
    ) -> None:
        self._session.add(
            ContentPage(
                content_id=content_id, layout=layout, paper=paper, heading=heading, body=body, more_json=more_json
            )
        )
        await self._session.commit()

    async def page(self, content_id: uuid.UUID) -> ContentPage | None:
        return await self._session.get(ContentPage, content_id)

    async def dress(self, content_id: uuid.UUID) -> str:
        found = await self._session.get(ContentDress, content_id)
        return found.style if found else ""

    async def in_thread(self, content_id: uuid.UUID) -> bool:
        """Cette œuvre fait-elle partie d'un fil de l'infini (elle continue une œuvre, ou elle a été continuée) ?"""
        query = select(ContentReply.content_id).where(
            (ContentReply.content_id == content_id) | (ContentReply.parent_id == content_id)
        )
        return (await self._session.scalars(query.limit(1))).first() is not None

    async def detach_foreign_replies(self) -> int:
        """Les suites faites par quelqu'un d'autre que l'auteur de l'œuvre deviennent des œuvres ordinaires."""
        child, parent = aliased(Content), aliased(Content)
        query = (
            select(ContentReply.content_id)
            .join(child, child.id == ContentReply.content_id)
            .join(parent, parent.id == ContentReply.parent_id)
            .where(child.creator_id != parent.creator_id)
        )
        ids = list(await self._session.scalars(query))
        if ids:
            await self._session.execute(delete(ContentReply).where(ContentReply.content_id.in_(ids)))
            await self._session.commit()
        return len(ids)

    async def media_in_use(self, media_id: uuid.UUID) -> bool:
        """Ce média fait-il partie d'une œuvre publiée (premier média, carrousel ou son) ?"""
        in_items = select(Content.id).where((Content.media_id == media_id) | (Content.sound_media_id == media_id))
        in_gallery = select(ContentMedia.id).where(ContentMedia.media_id == media_id)
        return (await self._session.scalars(in_items.limit(1))).first() is not None or (
            await self._session.scalars(in_gallery.limit(1))
        ).first() is not None

    # ─── Modération ───

    async def moderation_state(self, content_id: uuid.UUID) -> str | None:
        found = await self._session.get(ContentModeration, content_id)
        return found.state if found else None

    async def in_moderation_state(self, state: str) -> set[uuid.UUID]:
        rows = await self._session.scalars(select(ContentModeration.content_id).where(ContentModeration.state == state))
        return set(rows)

    async def warning(self, content_id: uuid.UUID) -> str | None:
        found = await self._session.get(ContentWarning, content_id)
        return found.kind if found else None

    async def set_warning(self, content_id: uuid.UUID, kind: str | None) -> None:
        await self._session.execute(delete(ContentWarning).where(ContentWarning.content_id == content_id))
        if kind is not None:
            self._session.add(ContentWarning(content_id=content_id, kind=kind))
        await self._session.commit()

    async def set_moderation(self, content_id: uuid.UUID, state: str | None) -> None:
        await self._session.execute(delete(ContentModeration).where(ContentModeration.content_id == content_id))
        if state is not None:
            self._session.add(ContentModeration(content_id=content_id, state=state))
        await self._session.commit()

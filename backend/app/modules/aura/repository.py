import uuid
from collections.abc import Sequence
from datetime import datetime

from sqlalchemy import case, delete, func, select, true
from sqlalchemy.ext.asyncio import AsyncSession

from app.modules.aura.models import AuraGift


class AuraRepository:
    def __init__(self, session: AsyncSession) -> None:
        self._session = session

    async def add(self, gift: AuraGift) -> AuraGift:
        self._session.add(gift)
        await self._session.commit()
        await self._session.refresh(gift)
        return gift

    async def positive_gifts_in_domain(self, giver_id: uuid.UUID, domain: str) -> int:
        total = await self._session.scalar(
            select(func.count()).where(AuraGift.giver_id == giver_id, AuraGift.domain == domain, AuraGift.points > 0)
        )
        return int(total or 0)

    async def totals(
        self, content_ids: list[uuid.UUID], before: datetime | None = None
    ) -> dict[uuid.UUID, tuple[float, float]]:
        """Somme des poids positifs et négatifs (en valeur absolue) par œuvre, éventuellement avant une date."""
        if not content_ids:
            return {}
        rows = await self._session.execute(
            select(
                AuraGift.content_id,
                func.coalesce(func.sum(case((AuraGift.weight > 0, AuraGift.weight), else_=0.0)), 0.0),
                func.coalesce(func.sum(case((AuraGift.weight < 0, -AuraGift.weight), else_=0.0)), 0.0),
            )
            .where(
                AuraGift.content_id.in_(content_ids),
                AuraGift.source == "gift",
                AuraGift.created_at < before if before is not None else true(),
            )
            .group_by(AuraGift.content_id)
        )
        return {cid: (float(plus), float(minus)) for cid, plus, minus in rows.all()}

    async def received_in_domain(
        self, domain: str, until: datetime, frozen: set[uuid.UUID] | None = None
    ) -> list[tuple[uuid.UUID, uuid.UUID, float, datetime]]:
        """Dons d'un domaine jusqu'à une date : (donneur, créateur, poids, date), hors œuvres gelées."""
        rows = await self._session.execute(
            select(AuraGift.giver_id, AuraGift.creator_id, AuraGift.weight, AuraGift.created_at).where(
                AuraGift.domain == domain,
                AuraGift.created_at <= until,
                AuraGift.content_id.not_in(frozen) if frozen else true(),
            )
        )
        return [(g, c, float(w), at) for g, c, w, at in rows.all()]

    async def domains_received(self, creator_id: uuid.UUID) -> list[str]:
        rows = await self._session.scalars(select(AuraGift.domain).where(AuraGift.creator_id == creator_id).distinct())
        return sorted(rows)

    async def support_profile(
        self, giver_id: uuid.UUID, creator_id: uuid.UUID, since: datetime
    ) -> tuple[int, float, float]:
        """(dons positifs au créateur, points positifs au créateur, points positifs au total) depuis une date."""
        base = (AuraGift.giver_id == giver_id, AuraGift.points > 0, AuraGift.created_at >= since)
        to_creator = await self._session.execute(
            select(func.count(), func.coalesce(func.sum(AuraGift.points), 0.0)).where(
                *base, AuraGift.creator_id == creator_id
            )
        )
        count, points = to_creator.one()
        total = await self._session.scalar(select(func.coalesce(func.sum(AuraGift.points), 0.0)).where(*base))
        return int(count), float(points), float(total or 0.0)

    async def positive_weights(
        self, content_ids: list[uuid.UUID], since: datetime, until: datetime
    ) -> dict[uuid.UUID, float]:
        """Poids positifs reçus par des œuvres pendant une période (dons uniquement)."""
        if not content_ids:
            return {}
        rows = await self._session.execute(
            select(AuraGift.content_id, func.coalesce(func.sum(AuraGift.weight), 0.0))
            .where(
                AuraGift.content_id.in_(content_ids),
                AuraGift.source == "gift",
                AuraGift.weight > 0,
                AuraGift.created_at >= since,
                AuraGift.created_at <= until,
            )
            .group_by(AuraGift.content_id)
        )
        return {cid: float(w) for cid, w in rows.all()}

    async def weights_by_giver(
        self, content_ids: list[uuid.UUID], since: datetime, until: datetime
    ) -> dict[uuid.UUID, dict[uuid.UUID, float]]:
        """Pour chaque donateur, le poids net donné à chacune de ces œuvres pendant une période (dons uniquement)."""
        if not content_ids:
            return {}
        rows = await self._session.execute(
            select(AuraGift.giver_id, AuraGift.content_id, func.coalesce(func.sum(AuraGift.weight), 0.0))
            .where(
                AuraGift.content_id.in_(content_ids),
                AuraGift.source == "gift",
                AuraGift.created_at >= since,
                AuraGift.created_at <= until,
            )
            .group_by(AuraGift.giver_id, AuraGift.content_id)
        )
        out: dict[uuid.UUID, dict[uuid.UUID, float]] = {}
        for giver, content, weight in rows.all():
            out.setdefault(giver, {})[content] = float(weight)
        return out

    async def votes_by_giver(
        self, content_ids: list[uuid.UUID], since: datetime, until: datetime
    ) -> dict[uuid.UUID, dict[uuid.UUID, tuple[float, float]]]:
        """Pour chaque donateur, (points, poids) donnés en positif à chacune de ces œuvres pendant une période."""
        if not content_ids:
            return {}
        rows = await self._session.execute(
            select(AuraGift.giver_id, AuraGift.content_id, func.sum(AuraGift.points), func.sum(AuraGift.weight))
            .where(
                AuraGift.content_id.in_(content_ids),
                AuraGift.source == "gift",
                AuraGift.points > 0,
                AuraGift.created_at >= since,
                AuraGift.created_at <= until,
            )
            .group_by(AuraGift.giver_id, AuraGift.content_id)
        )
        out: dict[uuid.UUID, dict[uuid.UUID, tuple[float, float]]] = {}
        for giver, content, points, weight in rows.all():
            out.setdefault(giver, {})[content] = (float(points), float(weight))
        return out

    async def given_by(
        self, giver_id: uuid.UUID, content_ids: list[uuid.UUID]
    ) -> dict[uuid.UUID, tuple[float, datetime]]:
        """Le don de ce compte sur chacune de ces œuvres : (points signés, date du premier don). Sans don : absente."""
        if not content_ids:
            return {}
        rows = await self._session.execute(
            select(AuraGift.content_id, func.sum(AuraGift.points), func.min(AuraGift.created_at))
            .where(AuraGift.giver_id == giver_id, AuraGift.content_id.in_(content_ids), AuraGift.source == "gift")
            .group_by(AuraGift.content_id)
        )
        return {content: (float(points), first) for content, points, first in rows.all()}

    async def gifts_received(self, creator_id: uuid.UUID, since: datetime | None) -> Sequence[AuraGift]:
        """Dons reçus par un créateur (hors enjeux de battle), du plus récent au plus ancien."""
        rows = await self._session.scalars(
            select(AuraGift)
            .where(
                AuraGift.creator_id == creator_id,
                AuraGift.source == "gift",
                AuraGift.created_at >= since if since is not None else true(),
            )
            .order_by(AuraGift.created_at.desc())
        )
        return rows.all()

    async def gifts_given(self, giver_id: uuid.UUID, since: datetime | None) -> Sequence[AuraGift]:
        rows = await self._session.scalars(
            select(AuraGift)
            .where(
                AuraGift.giver_id == giver_id,
                AuraGift.source == "gift",
                AuraGift.created_at >= since if since is not None else true(),
            )
            .order_by(AuraGift.created_at.desc())
        )
        return rows.all()

    async def positive_by(
        self, giver_ids: set[uuid.UUID], since: datetime
    ) -> list[tuple[uuid.UUID, uuid.UUID, datetime]]:
        """(œuvre, donateur, dernier don) des œuvres auxquelles ces comptes ont donné de l'aura positive depuis
        `since` (leur don net, repris compris, reste positif)."""
        if not giver_ids:
            return []
        rows = await self._session.execute(
            select(AuraGift.content_id, AuraGift.giver_id, func.max(AuraGift.created_at))
            .where(AuraGift.giver_id.in_(giver_ids), AuraGift.source == "gift", AuraGift.created_at >= since)
            .group_by(AuraGift.content_id, AuraGift.giver_id)
            .having(func.sum(AuraGift.points) > 0)
        )
        return [(content_id, giver_id, at) for content_id, giver_id, at in rows.all()]

    async def gifts_on(self, content_id: uuid.UUID) -> Sequence[AuraGift]:
        rows = await self._session.scalars(
            select(AuraGift).where(AuraGift.content_id == content_id, AuraGift.source == "gift")
        )
        return rows.all()

    async def withdraw(self, giver_id: uuid.UUID, content_id: uuid.UUID) -> Sequence[AuraGift]:
        """Retire les dons de ce compte sur cette œuvre et les renvoie (la place se libère sur l'œuvre)."""
        gifts = (
            await self._session.scalars(
                select(AuraGift).where(
                    AuraGift.giver_id == giver_id, AuraGift.content_id == content_id, AuraGift.source == "gift"
                )
            )
        ).all()
        await self._session.execute(
            delete(AuraGift).where(
                AuraGift.giver_id == giver_id, AuraGift.content_id == content_id, AuraGift.source == "gift"
            )
        )
        await self._session.commit()
        return gifts

    async def forget_content(self, content_id: uuid.UUID) -> None:
        await self._session.execute(delete(AuraGift).where(AuraGift.content_id == content_id))
        await self._session.commit()

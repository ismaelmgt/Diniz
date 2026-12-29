import uuid
from collections.abc import Sequence
from datetime import UTC, datetime

from sqlalchemy import delete, func, select
from sqlalchemy.ext.asyncio import AsyncSession

from app.modules.licences.models import Licence, LicenceConsent, LicenceOffer, LicenceRevenue, LicenceSeller


class LicenceRepository:
    def __init__(self, session: AsyncSession) -> None:
        self._session = session

    # L'offre et les accords

    async def offer(self, content_id: uuid.UUID) -> LicenceOffer | None:
        return await self._session.get(LicenceOffer, content_id)

    async def set_offer(self, content_id: uuid.UUID, personal: str, commercial: str) -> None:
        offer = await self._session.get(LicenceOffer, content_id)
        if offer is None:
            self._session.add(LicenceOffer(content_id=content_id, personal_tier=personal, commercial_tier=commercial))
        else:
            offer.personal_tier, offer.commercial_tier, offer.updated_at = personal, commercial, datetime.now(UTC)
        await self._session.flush()

    async def consents(self, content_id: uuid.UUID) -> set[uuid.UUID]:
        query = select(LicenceConsent.account_id).where(LicenceConsent.content_id == content_id)
        return set(await self._session.scalars(query))

    async def clear_consents(self, content_id: uuid.UUID) -> None:
        await self._session.execute(delete(LicenceConsent).where(LicenceConsent.content_id == content_id))

    async def consent(self, content_id: uuid.UUID, account_id: uuid.UUID) -> None:
        if await self._session.get(LicenceConsent, (content_id, account_id)) is None:
            self._session.add(LicenceConsent(content_id=content_id, account_id=account_id))
        await self._session.flush()

    # Les vendeurs (18 ans ou plus)

    async def seller(self, account_id: uuid.UUID) -> LicenceSeller | None:
        return await self._session.get(LicenceSeller, account_id)

    async def adults(self, account_ids: list[uuid.UUID]) -> set[uuid.UUID]:
        if not account_ids:
            return set()
        query = select(LicenceSeller.account_id).where(
            LicenceSeller.account_id.in_(account_ids), LicenceSeller.adult.is_(True)
        )
        return set(await self._session.scalars(query))

    async def declare(self, account_id: uuid.UUID, adult: bool) -> None:
        found = await self._session.get(LicenceSeller, account_id)
        if found is None:
            self._session.add(LicenceSeller(account_id=account_id, adult=adult))
        else:
            found.adult, found.declared_at = adult, datetime.now(UTC)
        await self._session.commit()

    # Les licences vendues

    async def licence(self, licence_id: uuid.UUID) -> Licence | None:
        return await self._session.get(Licence, licence_id)

    async def of_buyer(self, buyer_id: uuid.UUID) -> Sequence[Licence]:
        query = select(Licence).where(Licence.buyer_id == buyer_id).order_by(Licence.created_at.desc())
        return (await self._session.scalars(query)).all()

    async def next_number(self, year: int) -> str:
        prefix = f"DZ-{year}-"
        count = await self._session.scalar(select(func.count()).where(Licence.number.like(prefix + "%")))
        return f"{prefix}{(count or 0) + 1:06d}"

    async def add(self, licence: Licence, revenue: Sequence[LicenceRevenue]) -> Licence:
        self._session.add(licence)
        await self._session.flush()
        for line in revenue:
            line.licence_id = licence.id
        self._session.add_all(revenue)
        await self._session.commit()
        await self._session.refresh(licence)
        return licence

    # Les revenus

    async def sales_of(self, account_id: uuid.UUID, month: str) -> Sequence[tuple[LicenceRevenue, Licence]]:
        """Mes parts des ventes de ce mois, la plus récente d'abord."""
        query = (
            select(LicenceRevenue, Licence)
            .join(Licence, Licence.id == LicenceRevenue.licence_id)
            .where(
                LicenceRevenue.account_id == account_id,
                LicenceRevenue.role == "creator",
                LicenceRevenue.month == month,
            )
            .order_by(Licence.created_at.desc())
        )
        return [(line, licence) for line, licence in (await self._session.execute(query)).all()]

    async def revenue_of(self, licence_id: uuid.UUID) -> Sequence[LicenceRevenue]:
        query = select(LicenceRevenue).where(LicenceRevenue.licence_id == licence_id)
        return (await self._session.scalars(query)).all()

    async def save(self) -> None:
        await self._session.commit()

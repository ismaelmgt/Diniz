import uuid
from collections.abc import Sequence

from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.modules.store.models import StoreTransaction


class StoreRepository:
    def __init__(self, session: AsyncSession) -> None:
        self._session = session

    async def transaction(self, platform: str, transaction_id: str) -> StoreTransaction | None:
        query = select(StoreTransaction).where(
            StoreTransaction.platform == platform, StoreTransaction.transaction_id == transaction_id
        )
        return await self._session.scalar(query)

    async def account_of_original(self, platform: str, original_id: str) -> uuid.UUID | None:
        """Le compte d'un abonnement déjà connu (ses renouvellements gardent le même identifiant d'origine)."""
        query = (
            select(StoreTransaction.account_id)
            .where(StoreTransaction.platform == platform, StoreTransaction.original_transaction_id == original_id)
            .order_by(StoreTransaction.created_at)
            .limit(1)
        )
        return await self._session.scalar(query)

    async def subscriptions_of(self, account_id: uuid.UUID) -> Sequence[StoreTransaction]:
        query = select(StoreTransaction).where(
            StoreTransaction.account_id == account_id, StoreTransaction.kind == "subscription"
        )
        return (await self._session.scalars(query)).all()

    async def refunded(self, ids: list[uuid.UUID]) -> set[uuid.UUID]:
        if not ids:
            return set()
        query = select(StoreTransaction.id).where(StoreTransaction.id.in_(ids), StoreTransaction.state == "refunded")
        return set(await self._session.scalars(query))

    async def add(self, row: StoreTransaction) -> StoreTransaction:
        """Ajoute la transaction sans valider la session : l'achat (une licence) se valide avec ce qu'il crée."""
        self._session.add(row)
        await self._session.flush()
        return row

    async def save(self) -> None:
        await self._session.commit()

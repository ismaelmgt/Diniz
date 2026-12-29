import uuid

from sqlalchemy.ext.asyncio import AsyncSession

from app.core.config import Settings
from app.core.errors import ConflictError, NotFoundError
from app.core.references import forget
from app.modules.aura.service import AuraService
from app.modules.battles.service import BattleService
from app.modules.calls.service import CallService
from app.modules.content.schemas import ContentOut
from app.modules.content.service import ContentService
from app.modules.identity.schemas import AccountOut


class WorkService:
    """Gestion d'une œuvre par son créateur, au-dessus des modules qui s'en servent (aura, battles, appels)."""

    def __init__(
        self,
        contents: ContentService,
        aura: AuraService,
        battles: BattleService,
        calls: CallService,
        session: AsyncSession | None = None,
    ) -> None:
        self._contents = contents
        self._aura = aura
        self._battles = battles
        self._calls = calls
        self._session = session

    @classmethod
    def for_session(cls, session: AsyncSession, settings: Settings) -> "WorkService":
        return cls(
            ContentService.for_session(session, settings),
            AuraService.for_session(session, settings),
            BattleService.for_session(session, settings),
            CallService.for_session(session, settings),
            session,
        )

    async def set_salon(self, owner: AccountOut, content_id: uuid.UUID, domain: str) -> ContentOut:
        """Proposer au Créatif ou en retirer. Le salon d'une participation (battle, appel) est fixé par l'événement."""
        content = await self._contents.get(content_id)
        if content.creator_id != owner.id:
            raise NotFoundError("Cette œuvre n'existe pas ou n'est pas à toi.")
        if content.battle_id or await self._calls.locks_content(content.id):
            raise ConflictError(
                "Cette œuvre participe à une battle ou un appel : son domaine est fixé par l'événement."
            )
        return await self._contents.set_salon(owner, content.id, domain)

    async def delete(self, owner: AccountOut, content_id: uuid.UUID) -> None:
        """Supprimer son œuvre. Interdit pendant une battle ou un appel en cours (le classement des autres en dépend).

        Son aura disparaît du créateur, avec les dons qu'elle avait reçus.
        """
        content = await self._contents.get(content_id)
        if content.creator_id != owner.id:
            raise NotFoundError("Cette œuvre n'existe pas ou n'est pas à toi.")
        if await self._battles.locks_content(content.battle_id) or await self._calls.locks_content(content.id):
            raise ConflictError("Cette œuvre concourt dans une battle ou un appel en cours : supprime-la après la fin.")
        await self._aura.forget_content(content.id)
        await self._contents.delete(owner, content.id)
        if self._session is not None:
            # Rien ne la désigne plus : enregistrements, notifications, fils… (app/core/references.py).
            await forget(self._session, "content", content.id)
            await self._session.commit()

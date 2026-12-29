"""Le droit d'accès à Collab, lu par les projets, l'atelier et la messagerie de projet (par ce service seulement).

Collab est ouvert à tous depuis le 27 nov. 2026 (`collab_free_for_all`, vrai par défaut). Le code d'achat, en sommeil,
garde les règles d'avant, qui ne jouent que si ce réglage est faux. Sans abonnement :
- on voit Collab et on lit une invitation reçue ;
- l'invitation offerte : on rejoint gratuitement un seul projet, celui où l'on est invité (jamais par candidature) ;
  dans ce projet on a tout, pour toujours ; la place prise ne revient plus ;
- après la fin d'un abonnement, rien n'est effacé : ses projets se lisent, sans écriture.

Payer ne donne rien ailleurs : ni l'aura, ni le fil, ni les battles, ni la modération ne lisent ce module (contrat
d'import-linter dans pyproject.toml).
"""

import uuid
from datetime import UTC, datetime

from sqlalchemy.ext.asyncio import AsyncSession

from app.core.config import Settings
from app.core.errors import CollabRequiredError
from app.modules.collab_access.repository import CollabAccessRepository
from app.modules.collab_access.schemas import CollabOut
from app.modules.identity.service import IdentityService


def _now() -> datetime:
    return datetime.now(UTC)


def _aware(moment: datetime) -> datetime:
    return moment if moment.tzinfo else moment.replace(tzinfo=UTC)


# Les refus ne parlent ni d'abonnement ni d'achat : Collab est gratuit pour tous (`collab_free_for_all`, vrai par
# défaut) ; ils n'arrivent que sur un serveur réglé autrement, et disent seulement ce qui est fermé.


def collab_required() -> CollabRequiredError:
    """Une route de Collab, fermée à ce compte."""
    return CollabRequiredError("Collab n'est pas ouvert à ce compte.")


def read_only() -> CollabRequiredError:
    """Écrire dans un projet où l'on n'a plus que la lecture."""
    return CollabRequiredError("Ce projet est en lecture seule pour toi.")


def guest_pass_used() -> CollabRequiredError:
    """Accepter une seconde invitation quand la place d'invité a déjà servi."""
    return CollabRequiredError("Ta place d'invité a déjà servi : on ne rejoint qu'un projet sur invitation.")


class CollabAccessService:
    def __init__(
        self,
        access: CollabAccessRepository,
        free_for_all: bool = False,
        identity: IdentityService | None = None,
        licences_open: bool = False,
    ) -> None:
        self._access = access
        self._free = free_for_all
        self._licences_open = licences_open
        # L'équipe de modération a Collab sans payer : elle doit tout voir.
        self._identity = identity

    @classmethod
    def for_session(cls, session: AsyncSession, settings: Settings) -> "CollabAccessService":
        return cls(
            CollabAccessRepository(session),
            settings.collab_free_for_all,
            IdentityService.for_session(session),
            settings.licences_open,
        )

    async def _staff(self, account_ids: list[uuid.UUID]) -> set[uuid.UUID]:
        return await self._identity.staff_ids(account_ids) if self._identity is not None else set()

    # ─── Lire ───

    async def status(self, account_id: uuid.UUID) -> CollabOut:
        row = await self._access.get(account_id)
        until = _aware(row.until) if row is not None and row.until is not None else None
        subscribed = until is not None and until > _now()
        staff = bool(await self._staff([account_id]))
        return CollabOut(
            active=self._free or subscribed or staff,
            until=until.isoformat() if subscribed and until is not None else "",
            plan=row.plan if subscribed and row is not None else "",
            platform=row.platform if subscribed and row is not None else "",
            guest_project_id=str(row.guest_project_id) if row is not None and row.guest_project_id else "",
            guest_pass_available=row is None or row.guest_project_id is None,
            store_open=not self._free,
            licences_open=self._licences_open,
        )

    async def is_active(self, account_id: uuid.UUID) -> bool:
        """Abonnement en cours."""
        if self._free:
            return True
        if await self._staff([account_id]):
            return True
        return bool(await self._access.active_ids([account_id], _now()))

    async def active_ids(self, account_ids: list[uuid.UUID]) -> set[uuid.UUID]:
        """Parmi ces comptes, les abonnés : eux seuls sont dans Talents et montrent leur face Collab."""
        if self._free:
            return set(account_ids)
        ids = list(dict.fromkeys(account_ids))
        return await self._access.active_ids(ids, _now()) | await self._staff(ids)

    async def can_write(self, account_id: uuid.UUID, project_id: uuid.UUID) -> bool:
        """Écrire dans ce projet (version, note, message, signature) : abonné, ou invité offert de ce projet."""
        if await self.is_active(account_id):
            return True
        row = await self._access.get(account_id)
        return row is not None and row.guest_project_id == project_id

    async def require_active(self, account_id: uuid.UUID) -> None:
        if not await self.is_active(account_id):
            raise collab_required()

    async def require_write(self, account_id: uuid.UUID, project_id: uuid.UUID) -> None:
        if not await self.can_write(account_id, project_id):
            raise read_only()

    # ─── L'invitation offerte ───

    async def join_by_invitation(self, account_id: uuid.UUID, project_id: uuid.UUID) -> None:
        """Accepter une invitation : un abonné entre ; sinon l'invitation offerte, si elle est libre, est prise pour
        ce projet (pour toujours). Ne valide pas la session : l'acceptation le fait."""
        if await self.is_active(account_id):
            return
        row = await self._access.get(account_id)
        if row is not None and row.guest_project_id is not None:
            if row.guest_project_id == project_id:
                return  # il revient dans le projet de son invitation offerte
            raise guest_pass_used()
        await self._access.put(account_id, guest_project_id=project_id, guest_taken_at=_now())

    # ─── L'abonnement (module store seulement) ───

    async def set_subscription(self, account_id: uuid.UUID, until: datetime | None, plan: str, platform: str) -> None:
        """La fin de l'abonnement en cours, recalculée par le module store. Valide la session."""
        await self._access.put(account_id, until=until, plan=plan if until else "", platform=platform if until else "")
        await self._access.save()

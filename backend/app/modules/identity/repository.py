import uuid
from collections.abc import Sequence
from datetime import datetime

from sqlalchemy import delete, func, or_, select
from sqlalchemy.ext.asyncio import AsyncSession

from app.modules.identity.models import (
    AccessToken,
    Account,
    EmailCode,
    RecoveryCode,
    SessionInfo,
    StaffRole,
    Suspension,
)


class AccountRepository:
    def __init__(self, session: AsyncSession) -> None:
        self._session = session

    async def get(self, account_id: uuid.UUID) -> Account | None:
        return await self._session.get(Account, account_id)

    async def many(self, account_ids: list[uuid.UUID]) -> list[Account]:
        if not account_ids:
            return []
        return list(await self._session.scalars(select(Account).where(Account.id.in_(account_ids))))

    async def get_by_handle(self, handle: str) -> Account | None:
        return await self._session.scalar(select(Account).where(Account.handle == handle))

    async def search(self, needle: str, limit: int, at: datetime) -> list[Account]:
        """Comptes actifs dont l'identifiant ou le nom contient la saisie (sans tenir compte de la casse) : ni en cours
        de suppression, ni effacés, ni suspendus à `at`."""
        escaped = needle.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
        pattern = f"%{escaped}%"
        suspended = select(Suspension.account_id).where(Suspension.until > at)
        rows = await self._session.scalars(
            select(Account)
            .where(
                Account.deletion_requested_at.is_(None),
                Account.erased_at.is_(None),
                Account.id.not_in(suspended),
                or_(Account.handle.ilike(pattern, escape="\\"), Account.display_name.ilike(pattern, escape="\\")),
            )
            .limit(limit)
        )
        return list(rows)

    async def get_by_token_hash(self, token_hash: str) -> Account | None:
        return await self._session.scalar(
            select(Account)
            .join(AccessToken, AccessToken.account_id == Account.id)
            .where(AccessToken.token_hash == token_hash)
        )

    async def add_with_token(self, account: Account, token_hash: str, device: str = "") -> Account:
        self._session.add(account)
        await self._session.flush()
        self._session.add(AccessToken(token_hash=token_hash, account_id=account.id))
        self._session.add(SessionInfo(token_hash=token_hash, account_id=account.id, device=device))
        await self._session.commit()
        await self._session.refresh(account)
        return account

    async def add_token(self, account_id: uuid.UUID, token_hash: str, device: str = "") -> None:
        self._session.add(AccessToken(token_hash=token_hash, account_id=account_id))
        self._session.add(SessionInfo(token_hash=token_hash, account_id=account_id, device=device))
        await self._session.commit()

    async def delete_token(self, token_hash: str) -> None:
        await self._session.execute(delete(AccessToken).where(AccessToken.token_hash == token_hash))
        await self._session.execute(delete(SessionInfo).where(SessionInfo.token_hash == token_hash))
        await self._session.commit()

    async def existing_token_hashes(self, token_hashes: Sequence[str]) -> set[str]:
        """Parmi ces empreintes, celles des jetons encore valables."""
        if not token_hashes:
            return set()
        query = select(AccessToken.token_hash).where(AccessToken.token_hash.in_(list(token_hashes)))
        return set(await self._session.scalars(query))

    async def delete_other_tokens(self, account_id: uuid.UUID, keep_hash: str) -> None:
        await self._session.execute(
            delete(AccessToken).where(AccessToken.account_id == account_id, AccessToken.token_hash != keep_hash)
        )
        await self._session.execute(
            delete(SessionInfo).where(SessionInfo.account_id == account_id, SessionInfo.token_hash != keep_hash)
        )
        await self._session.commit()

    async def delete_all_tokens(self, account_id: uuid.UUID) -> None:
        await self._session.execute(delete(AccessToken).where(AccessToken.account_id == account_id))
        await self._session.execute(delete(SessionInfo).where(SessionInfo.account_id == account_id))
        await self._session.commit()

    # ------------------------------------------------------------ connexions (appareils)
    async def session_info(self, token_hash: str) -> SessionInfo | None:
        return await self._session.scalar(select(SessionInfo).where(SessionInfo.token_hash == token_hash))

    async def add_session_info(self, info: SessionInfo) -> None:
        """Une connexion d'avant les appareils (jeton sans fiche) : sa fiche, créée à sa prochaine requête."""
        self._session.add(info)
        await self._session.commit()

    async def creations(self) -> list[tuple[uuid.UUID, datetime]]:
        """Chaque compte non effacé et sa date de création (le Moniteur de l'équipe : des comptes, jamais un nom)."""
        rows = await self._session.execute(select(Account.id, Account.created_at).where(Account.erased_at.is_(None)))
        return [(a, c) for a, c in rows.all()]

    async def session_uses(self, since: datetime) -> list[tuple[uuid.UUID, datetime, str]]:
        """Le dernier usage de chaque appareil depuis `since`, et son nom d'appareil (le Moniteur de l'équipe)."""
        rows = await self._session.execute(
            select(SessionInfo.account_id, SessionInfo.last_used_at, SessionInfo.device).where(
                SessionInfo.last_used_at >= since
            )
        )
        return [(a, t, d or "") for a, t, d in rows.all()]

    async def sessions_of(self, account_id: uuid.UUID) -> list[SessionInfo]:
        """Les connexions encore valables du compte, la plus récemment utilisée d'abord."""
        rows = await self._session.scalars(
            select(SessionInfo)
            .join(AccessToken, AccessToken.token_hash == SessionInfo.token_hash)
            .where(SessionInfo.account_id == account_id)
            .order_by(SessionInfo.last_used_at.desc())
        )
        return list(rows.all())

    async def session_by_id(self, account_id: uuid.UUID, session_id: uuid.UUID) -> SessionInfo | None:
        return await self._session.scalar(
            select(SessionInfo).where(SessionInfo.id == session_id, SessionInfo.account_id == account_id)
        )

    # ------------------------------------------------------------ codes de secours
    async def replace_recovery_codes(self, account_id: uuid.UUID, hashes: list[str]) -> None:
        await self._session.execute(delete(RecoveryCode).where(RecoveryCode.account_id == account_id))
        self._session.add_all(RecoveryCode(account_id=account_id, code_hash=h) for h in hashes)
        await self._session.commit()

    async def recovery_codes_left(self, account_id: uuid.UUID) -> int:
        found = await self._session.scalar(
            select(func.count()).select_from(RecoveryCode).where(RecoveryCode.account_id == account_id)
        )
        return int(found or 0)

    async def take_recovery_code(self, account_id: uuid.UUID, code_hash: str) -> bool:
        """Utilise un code : vrai s'il existait (il ne servira plus), faux sinon."""
        found = await self._session.scalar(
            select(RecoveryCode).where(RecoveryCode.account_id == account_id, RecoveryCode.code_hash == code_hash)
        )
        if found is None:
            return False
        await self._session.delete(found)
        await self._session.commit()
        return True

    async def absent_ids(self, at: datetime) -> set[uuid.UUID]:
        rows = await self._session.scalars(
            select(Account.id).where(or_(Account.deletion_requested_at.is_not(None), Account.erased_at.is_not(None)))
        )
        suspended = await self._session.scalars(select(Suspension.account_id).where(Suspension.until > at))
        return set(rows.all()) | set(suspended.all())

    async def private_ids(self) -> set[uuid.UUID]:
        return set((await self._session.scalars(select(Account.id).where(Account.is_private.is_(True)))).all())

    async def staff_role(self, account_id: uuid.UUID) -> str | None:
        found = await self._session.get(StaffRole, account_id)
        return found.role if found else None

    async def staff_ids(self, account_ids: list[uuid.UUID]) -> set[uuid.UUID]:
        if not account_ids:
            return set()
        rows = await self._session.scalars(select(StaffRole.account_id).where(StaffRole.account_id.in_(account_ids)))
        return set(rows.all())

    async def set_staff_role(self, account_id: uuid.UUID, role: str | None) -> None:
        await self._session.execute(delete(StaffRole).where(StaffRole.account_id == account_id))
        if role is not None:
            self._session.add(StaffRole(account_id=account_id, role=role))
        await self._session.commit()

    async def suspended_until(self, account_id: uuid.UUID) -> datetime | None:
        found = await self._session.get(Suspension, account_id)
        return found.until if found else None

    async def suspensions(self, at: datetime) -> Sequence[Suspension]:
        """Les suspensions en cours à `at`, celle qui finit la première d'abord."""
        rows = await self._session.scalars(select(Suspension).where(Suspension.until > at).order_by(Suspension.until))
        return rows.all()

    async def set_suspension(self, account_id: uuid.UUID, until: datetime | None) -> None:
        await self._session.execute(delete(Suspension).where(Suspension.account_id == account_id))
        if until is not None:
            self._session.add(Suspension(account_id=account_id, until=until))
        await self._session.commit()

    async def due_for_erasure(self, before: datetime) -> list[uuid.UUID]:
        rows = await self._session.scalars(
            select(Account.id).where(
                Account.deletion_requested_at.is_not(None), Account.deletion_requested_at <= before
            )
        )
        return list(rows.all())

    async def erased_ids(self) -> list[uuid.UUID]:
        rows = await self._session.scalars(select(Account.id).where(Account.erased_at.is_not(None)))
        return list(rows.all())

    async def add(self, account: Account) -> Account:
        self._session.add(account)
        await self._session.commit()
        await self._session.refresh(account)
        return account

    async def save(self) -> None:
        await self._session.commit()

    # ─── Les e-mails ───

    async def get_by_email_key(self, key: str) -> Account | None:
        """Le compte dont la boîte vérifiée est celle-ci, quelle que soit la variante écrite."""
        return await self._session.scalar(
            select(Account).where(
                Account.email_key == key, Account.email_verified_at.is_not(None), Account.erased_at.is_(None)
            )
        )

    async def verified_emails(self, accounts: list[uuid.UUID] | None) -> list[tuple[uuid.UUID, str]]:
        query = select(Account.id, Account.email).where(
            Account.email_verified_at.is_not(None), Account.erased_at.is_(None), Account.deletion_requested_at.is_(None)
        )
        if accounts is not None:
            query = query.where(Account.id.in_(accounts))
        return [
            (account_id, email)
            for account_id, email in (await self._session.execute(query.order_by(Account.created_at))).all()
        ]

    async def forget_email_codes(self, expired_before: datetime) -> int:
        result = await self._session.execute(delete(EmailCode).where(EmailCode.expires_at < expired_before))
        await self._session.commit()
        return int(getattr(result, "rowcount", 0) or 0)

    async def add_email_code(self, code: EmailCode) -> EmailCode:
        self._session.add(code)
        await self._session.commit()
        return code

    async def latest_email_code(self, email: str, purpose: str, account_id: uuid.UUID | None) -> EmailCode | None:
        query = select(EmailCode).where(EmailCode.email == email, EmailCode.purpose == purpose)
        if account_id is not None:
            query = query.where(EmailCode.account_id == account_id)
        return await self._session.scalar(query.order_by(EmailCode.created_at.desc()).limit(1))

    async def latest_email_code_for(self, account_id: uuid.UUID, purpose: str) -> EmailCode | None:
        return await self._session.scalar(
            select(EmailCode)
            .where(EmailCode.account_id == account_id, EmailCode.purpose == purpose)
            .order_by(EmailCode.created_at.desc())
            .limit(1)
        )

import uuid
from collections.abc import Sequence
from datetime import UTC, datetime

from sqlalchemy import delete, func, select
from sqlalchemy.ext.asyncio import AsyncSession

from app.modules.atelier.models import (
    Accord,
    AccordShare,
    AccordSignature,
    AIPolicy,
    ProjectVersion,
    ValidatedVersion,
    VersionDeposit,
    VersionNote,
)


class AtelierRepository:
    def __init__(self, session: AsyncSession) -> None:
        self._session = session

    # Versions

    async def versions(self, project_id: uuid.UUID, *, withdrawn: bool = False) -> Sequence[ProjectVersion]:
        """Les versions du fil, la plus récente d'abord ; avec `withdrawn`, aussi celles retirées du fil."""
        query = select(ProjectVersion).where(ProjectVersion.project_id == project_id)
        if not withdrawn:
            query = query.where(ProjectVersion.withdrawn_at.is_(None))
        return (await self._session.scalars(query.order_by(ProjectVersion.number.desc()))).all()

    async def version(self, version_id: uuid.UUID) -> ProjectVersion | None:
        """Une version du fil ; `None` si elle n'existe pas ou a été retirée."""
        version = await self._session.get(ProjectVersion, version_id)
        return version if version is not None and version.withdrawn_at is None else None

    async def withdraw(self, version: ProjectVersion) -> None:
        """La version quitte le fil (elle garde son numéro et reste au registre) ; validée, elle ne l'est plus."""
        version.withdrawn_at = datetime.now(UTC)
        await self._session.execute(delete(ValidatedVersion).where(ValidatedVersion.version_id == version.id))
        await self._session.commit()

    async def signed_anything(self, project_id: uuid.UUID) -> bool:
        query = select(AccordSignature.account_id).where(AccordSignature.project_id == project_id).limit(1)
        return (await self._session.scalars(query)).first() is not None

    async def next_number(self, project_id: uuid.UUID) -> int:
        last = await self._session.scalar(
            select(func.max(ProjectVersion.number)).where(ProjectVersion.project_id == project_id)
        )
        return (last or 0) + 1

    async def add_version(self, version: ProjectVersion) -> ProjectVersion:
        self._session.add(version)
        await self._session.commit()
        await self._session.refresh(version)
        return version

    # Notes

    async def notes(self, version_id: uuid.UUID) -> Sequence[VersionNote]:
        """Les notes d'une version, dans l'ordre du morceau."""
        query = (
            select(VersionNote)
            .where(VersionNote.version_id == version_id)
            .order_by(VersionNote.at_ms, VersionNote.created_at)
        )
        return (await self._session.scalars(query)).all()

    async def note_counts(self, version_ids: Sequence[uuid.UUID]) -> dict[uuid.UUID, int]:
        if not version_ids:
            return {}
        query = (
            select(VersionNote.version_id, func.count())
            .where(VersionNote.version_id.in_(version_ids))
            .group_by(VersionNote.version_id)
        )
        return {version_id: count for version_id, count in (await self._session.execute(query)).all()}

    async def note(self, note_id: uuid.UUID) -> VersionNote | None:
        return await self._session.get(VersionNote, note_id)

    async def add_note(self, note: VersionNote) -> VersionNote:
        self._session.add(note)
        await self._session.commit()
        await self._session.refresh(note)
        return note

    async def delete_note(self, note_id: uuid.UUID) -> None:
        await self._session.execute(delete(VersionNote).where(VersionNote.id == note_id))
        await self._session.commit()

    # Validation

    async def validated(self, project_id: uuid.UUID) -> ValidatedVersion | None:
        return await self._session.get(ValidatedVersion, project_id)

    async def validate(self, project_id: uuid.UUID, version_id: uuid.UUID, by_id: uuid.UUID) -> None:
        current = await self.validated(project_id)
        if current is None:
            self._session.add(ValidatedVersion(project_id=project_id, version_id=version_id, validated_by=by_id))
        else:
            current.version_id, current.validated_by, current.validated_at = version_id, by_id, datetime.now(UTC)
        await self._session.commit()

    # Accord de répartition

    async def accord(self, project_id: uuid.UUID) -> Accord | None:
        return await self._session.get(Accord, project_id)

    async def shares(self, project_id: uuid.UUID) -> Sequence[AccordShare]:
        query = select(AccordShare).where(AccordShare.project_id == project_id).order_by(AccordShare.position)
        return (await self._session.scalars(query)).all()

    async def replace_shares(self, project_id: uuid.UUID, shares: Sequence[AccordShare]) -> Accord:
        """Les nouvelles parts : une révision de plus, et plus aucune signature (chacun signe la nouvelle)."""
        accord = await self.accord(project_id)
        if accord is None:
            accord = Accord(project_id=project_id, revision=1)
            self._session.add(accord)
        else:
            accord.revision += 1
            accord.updated_at = datetime.now(UTC)
        await self._session.execute(delete(AccordShare).where(AccordShare.project_id == project_id))
        await self._session.execute(delete(AccordSignature).where(AccordSignature.project_id == project_id))
        self._session.add_all(shares)
        await self._session.commit()
        await self._session.refresh(accord)
        return accord

    async def signatures(self, project_id: uuid.UUID) -> Sequence[AccordSignature]:
        query = select(AccordSignature).where(AccordSignature.project_id == project_id)
        return (await self._session.scalars(query)).all()

    async def sign(self, project_id: uuid.UUID, account_id: uuid.UUID, revision: int, digest: str) -> None:
        await self._session.merge(
            AccordSignature(project_id=project_id, account_id=account_id, revision=revision, digest=digest)
        )
        await self._session.commit()

    async def accord_projects_of(self, account_id: uuid.UUID) -> set[uuid.UUID]:
        """Les projets où ce compte a une part ou une signature."""
        shared = select(AccordShare.project_id).where(AccordShare.account_id == account_id)
        signed = select(AccordSignature.project_id).where(AccordSignature.account_id == account_id)
        return set((await self._session.scalars(shared)).all()) | set((await self._session.scalars(signed)).all())

    async def has_share(self, project_id: uuid.UUID, account_id: uuid.UUID) -> bool:
        query = select(AccordShare.id).where(AccordShare.project_id == project_id, AccordShare.account_id == account_id)
        return (await self._session.scalars(query.limit(1))).first() is not None

    async def take_signature(self, project_id: uuid.UUID, account_id: uuid.UUID) -> AccordSignature | None:
        """Retire la signature de ce compte sur ce projet et la rend (sans valider)."""
        found = await self._session.get(AccordSignature, (project_id, account_id))
        if found is not None:
            await self._session.delete(found)
            await self._session.flush()
        return found

    async def put_signature(self, signature: AccordSignature) -> None:
        """Ajoute une signature (sans valider)."""
        self._session.add(signature)
        await self._session.flush()

    # Protection : dépôts au registre et politique IA

    async def deposits(self, version_ids: Sequence[uuid.UUID]) -> dict[uuid.UUID, VersionDeposit]:
        if not version_ids:
            return {}
        query = select(VersionDeposit).where(VersionDeposit.version_id.in_(version_ids))
        return {d.version_id: d for d in (await self._session.scalars(query)).all()}

    async def save_deposit(self, deposit: VersionDeposit) -> VersionDeposit:
        merged = await self._session.merge(deposit)
        await self._session.commit()
        return merged

    async def policy(self, project_id: uuid.UUID) -> str:
        saved = await self._session.get(AIPolicy, project_id)
        return saved.policy if saved is not None else "forbidden"

    async def set_policy(self, project_id: uuid.UUID, policy: str) -> None:
        await self._session.merge(AIPolicy(project_id=project_id, policy=policy, updated_at=datetime.now(UTC)))
        await self._session.commit()

    async def versions_with(self, project_id: uuid.UUID, sha256: str) -> Sequence[ProjectVersion]:
        query = (
            select(ProjectVersion)
            .where(
                ProjectVersion.project_id == project_id,
                ProjectVersion.sha256 == sha256,
                ProjectVersion.withdrawn_at.is_(None),
            )
            .order_by(ProjectVersion.number)
        )
        return (await self._session.scalars(query)).all()

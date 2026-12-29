import uuid
from collections.abc import Sequence
from datetime import datetime

from sqlalchemy import func, select
from sqlalchemy.ext.asyncio import AsyncSession

from app.modules.projects.models import (
    ProAccess,
    Project,
    ProjectMessage,
    ProjectRead,
    ProjectRole,
    ProjectWork,
    ProProfile,
    RoleApplication,
)


class ProjectRepository:
    def __init__(self, session: AsyncSession) -> None:
        self._session = session

    async def add(self, project: Project, roles: list[ProjectRole]) -> Project:
        self._session.add(project)
        await self._session.flush()
        for role in roles:
            role.project_id = project.id
            self._session.add(role)
        await self._session.commit()
        return project

    async def get(self, project_id: uuid.UUID) -> Project | None:
        """Le projet ; `None` s'il n'existe pas ou a été supprimé."""
        project = await self._session.get(Project, project_id)
        return project if project is not None and project.deleted_at is None else None

    async def open_projects(self, limit: int) -> Sequence[Project]:
        query = (
            select(Project)
            .where(Project.is_open.is_(True), Project.deleted_at.is_(None))
            .order_by(Project.created_at.desc())
            .limit(limit)
        )
        return (await self._session.scalars(query)).all()

    async def projects_of(self, account_id: uuid.UUID) -> Sequence[Project]:
        member_of = select(ProjectRole.project_id).where(ProjectRole.member_id == account_id)
        query = (
            select(Project)
            .where((Project.owner_id == account_id) | Project.id.in_(member_of), Project.deleted_at.is_(None))
            .order_by(Project.created_at.desc())
        )
        return (await self._session.scalars(query)).all()

    async def roles(self, project_id: uuid.UUID) -> Sequence[ProjectRole]:
        query = select(ProjectRole).where(ProjectRole.project_id == project_id).order_by(ProjectRole.position)
        return (await self._session.scalars(query)).all()

    async def role(self, role_id: uuid.UUID) -> ProjectRole | None:
        return await self._session.get(ProjectRole, role_id)

    async def application(self, application_id: uuid.UUID) -> RoleApplication | None:
        return await self._session.get(RoleApplication, application_id)

    async def pending_for(self, role_id: uuid.UUID, account_id: uuid.UUID) -> RoleApplication | None:
        return await self._session.scalar(
            select(RoleApplication).where(
                RoleApplication.role_id == role_id,
                RoleApplication.applicant_id == account_id,
                RoleApplication.status == "pending",
            )
        )

    async def applications_for_project(self, project_id: uuid.UUID) -> Sequence[RoleApplication]:
        roles = select(ProjectRole.id).where(ProjectRole.project_id == project_id)
        query = (
            select(RoleApplication)
            .where(
                RoleApplication.role_id.in_(roles),
                RoleApplication.status == "pending",
                RoleApplication.invited.is_(False),
            )
            .order_by(RoleApplication.created_at)
        )
        return (await self._session.scalars(query)).all()

    async def project_invitations(self, project_id: uuid.UUID) -> Sequence[RoleApplication]:
        """Invitations envoyées pour ce projet, quel que soit leur état (les plus récentes d'abord)."""
        roles = select(ProjectRole.id).where(ProjectRole.project_id == project_id)
        query = (
            select(RoleApplication)
            .where(RoleApplication.role_id.in_(roles), RoleApplication.invited.is_(True))
            .order_by(RoleApplication.created_at.desc())
        )
        return (await self._session.scalars(query)).all()

    async def invitations_for(self, account_id: uuid.UUID) -> Sequence[RoleApplication]:
        query = (
            select(RoleApplication)
            .where(
                RoleApplication.applicant_id == account_id,
                RoleApplication.status == "pending",
                RoleApplication.invited.is_(True),
            )
            .order_by(RoleApplication.created_at.desc())
        )
        return (await self._session.scalars(query)).all()

    async def my_role_ids_applied(self, account_id: uuid.UUID, role_ids: list[uuid.UUID]) -> set[uuid.UUID]:
        if not role_ids:
            return set()
        rows = await self._session.scalars(
            select(RoleApplication.role_id).where(
                RoleApplication.applicant_id == account_id,
                RoleApplication.role_id.in_(role_ids),
                RoleApplication.status == "pending",
            )
        )
        return set(rows.all())

    async def decline_others(self, role_id: uuid.UUID, keep: uuid.UUID) -> None:
        rows = await self._session.scalars(
            select(RoleApplication).where(
                RoleApplication.role_id == role_id, RoleApplication.status == "pending", RoleApplication.id != keep
            )
        )
        for row in rows:
            row.status = "declined"

    async def last_declined(self, role_id: uuid.UUID, account_id: uuid.UUID) -> RoleApplication | None:
        """La dernière candidature de ce compte à ce rôle que le porteur a déclinée."""
        return await self._session.scalar(
            select(RoleApplication)
            .where(
                RoleApplication.role_id == role_id,
                RoleApplication.applicant_id == account_id,
                RoleApplication.invited.is_(False),
                RoleApplication.status == "declined",
            )
            .order_by(RoleApplication.created_at.desc())
            .limit(1)
        )

    async def withdraw_pending(self, project_id: uuid.UUID) -> None:
        """Les invitations et candidatures encore en attente sur ce projet passent à « retirée »."""
        roles = select(ProjectRole.id).where(ProjectRole.project_id == project_id)
        rows = await self._session.scalars(
            select(RoleApplication).where(RoleApplication.role_id.in_(roles), RoleApplication.status == "pending")
        )
        for row in rows:
            row.status = "withdrawn"

    async def add_application(self, application: RoleApplication) -> RoleApplication:
        self._session.add(application)
        await self._session.commit()
        await self._session.refresh(application)
        return application

    async def messages(self, project_id: uuid.UUID, limit: int) -> Sequence[ProjectMessage]:
        query = (
            select(ProjectMessage)
            .where(ProjectMessage.project_id == project_id)
            .order_by(ProjectMessage.created_at.desc())
            .limit(limit)
        )
        return list(reversed((await self._session.scalars(query)).all()))

    async def messages_after(self, project_id: uuid.UUID, after: datetime | None) -> Sequence[ProjectMessage]:
        query = select(ProjectMessage).where(ProjectMessage.project_id == project_id)
        if after is not None:
            query = query.where(ProjectMessage.created_at > after)
        return (await self._session.scalars(query.order_by(ProjectMessage.created_at))).all()

    async def messages_count(self, project_id: uuid.UUID) -> int:
        return int(await self._session.scalar(select(func.count()).where(ProjectMessage.project_id == project_id)) or 0)

    async def add_message(self, message: ProjectMessage) -> ProjectMessage:
        self._session.add(message)
        await self._session.commit()
        await self._session.refresh(message)
        return message

    async def profile(self, account_id: uuid.UUID) -> ProProfile | None:
        return await self._session.get(ProProfile, account_id)

    async def save_profile(self, profile: ProProfile) -> None:
        await self._session.merge(profile)
        await self._session.commit()

    async def last_message(self, project_id: uuid.UUID) -> ProjectMessage | None:
        return await self._session.scalar(
            select(ProjectMessage)
            .where(ProjectMessage.project_id == project_id)
            .order_by(ProjectMessage.created_at.desc())
            .limit(1)
        )

    async def unread(self, project_id: uuid.UUID, account_id: uuid.UUID) -> int:
        read = await self._session.get(ProjectRead, (account_id, project_id))
        query = select(func.count()).where(
            ProjectMessage.project_id == project_id, ProjectMessage.author_id != account_id
        )
        if read is not None:
            query = query.where(ProjectMessage.created_at > read.read_at)
        return int(await self._session.scalar(query) or 0)

    async def mark_read(self, project_id: uuid.UUID, account_id: uuid.UUID, at: datetime) -> None:
        await self._session.merge(ProjectRead(account_id=account_id, project_id=project_id, read_at=at))
        await self._session.commit()

    async def profiles(self) -> Sequence[ProProfile]:
        query = select(ProProfile).where(ProProfile.visibility != "nobody", ProProfile.enabled.is_(True))
        return (await self._session.scalars(query)).all()

    async def access(self, requester_id: uuid.UUID, target_id: uuid.UUID) -> ProAccess | None:
        return await self._session.scalar(
            select(ProAccess).where(ProAccess.requester_id == requester_id, ProAccess.target_id == target_id)
        )

    async def accesses(self, requester_id: uuid.UUID, target_ids: list[uuid.UUID]) -> dict[uuid.UUID, ProAccess]:
        """`access` pour plusieurs comptes en une requête."""
        if not target_ids:
            return {}
        query = select(ProAccess).where(ProAccess.requester_id == requester_id, ProAccess.target_id.in_(target_ids))
        found: dict[uuid.UUID, ProAccess] = {}
        for access in await self._session.scalars(query):
            found.setdefault(access.target_id, access)
        return found

    async def access_by_id(self, access_id: uuid.UUID) -> ProAccess | None:
        return await self._session.get(ProAccess, access_id)

    async def pending_access(self, target_id: uuid.UUID) -> Sequence[ProAccess]:
        query = (
            select(ProAccess)
            .where(ProAccess.target_id == target_id, ProAccess.status == "pending")
            .order_by(ProAccess.created_at.desc())
        )
        return (await self._session.scalars(query)).all()

    async def add_access(self, access: ProAccess) -> None:
        self._session.add(access)
        await self._session.commit()

    async def save(self) -> None:
        await self._session.commit()

    async def applicants_for_role(self, role_id: uuid.UUID) -> set[uuid.UUID]:
        """Les personnes déjà proposées sur ce rôle (candidature ou invitation en attente)."""
        query = select(RoleApplication.applicant_id).where(
            RoleApplication.role_id == role_id, RoleApplication.status == "pending"
        )
        return set((await self._session.scalars(query)).all())

    async def work_of(self, project_id: uuid.UUID) -> uuid.UUID | None:
        work = await self._session.get(ProjectWork, project_id)
        return work.content_id if work else None

    async def project_of_work(self, content_id: uuid.UUID) -> uuid.UUID | None:
        query = select(ProjectWork.project_id).where(ProjectWork.content_id == content_id).limit(1)
        return await self._session.scalar(query)

    async def set_work(self, project_id: uuid.UUID, content_id: uuid.UUID) -> None:
        work = await self._session.get(ProjectWork, project_id)
        if work is None:
            self._session.add(ProjectWork(project_id=project_id, content_id=content_id))
        else:
            work.content_id = content_id
        await self._session.commit()

    async def works_with_many(self, account_ids: list[uuid.UUID]) -> dict[uuid.UUID, list[tuple[Project, uuid.UUID]]]:
        """`works_with` pour plusieurs comptes en deux requêtes, chacun dans le même ordre."""
        found: dict[uuid.UUID, list[tuple[Project, uuid.UUID]]] = {i: [] for i in account_ids}
        if not account_ids:
            return found
        members = await self._session.execute(
            select(ProjectRole.project_id, ProjectRole.member_id).where(ProjectRole.member_id.in_(account_ids))
        )
        member_of: dict[uuid.UUID, set[uuid.UUID]] = {}
        for project_id, member_id in members.all():
            if member_id is not None:
                member_of.setdefault(project_id, set()).add(member_id)
        query = (
            select(Project, ProjectWork.content_id)
            .join(ProjectWork, ProjectWork.project_id == Project.id)
            .where(Project.owner_id.in_(account_ids) | Project.id.in_(list(member_of)))
            .order_by(ProjectWork.published_at.desc())
        )
        for project, content_id in (await self._session.execute(query)).all():
            for account_id in ({project.owner_id} | member_of.get(project.id, set())) & found.keys():
                found[account_id].append((project, content_id))
        return found

    async def roles_of(self, project_ids: list[uuid.UUID]) -> dict[uuid.UUID, list[ProjectRole]]:
        """Les rôles de plusieurs projets en une requête, chacun dans son ordre."""
        found: dict[uuid.UUID, list[ProjectRole]] = {i: [] for i in project_ids}
        if not project_ids:
            return found
        query = select(ProjectRole).where(ProjectRole.project_id.in_(project_ids)).order_by(ProjectRole.position)
        for role in await self._session.scalars(query):
            found[role.project_id].append(role)
        return found

    async def works_with(self, account_id: uuid.UUID) -> list[tuple[Project, uuid.UUID]]:
        """Les projets publiés où ce compte a sa place (porteur ou membre), avec leur œuvre."""
        member_of = select(ProjectRole.project_id).where(ProjectRole.member_id == account_id)
        query = (
            select(Project, ProjectWork.content_id)
            .join(ProjectWork, ProjectWork.project_id == Project.id)
            .where((Project.owner_id == account_id) | Project.id.in_(member_of))
            .order_by(ProjectWork.published_at.desc())
        )
        return [(project, content_id) for project, content_id in (await self._session.execute(query)).all()]

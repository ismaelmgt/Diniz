import re
import uuid
from datetime import UTC, datetime
from zoneinfo import ZoneInfo

from sqlalchemy.ext.asyncio import AsyncSession

from app.core.config import Settings
from app.core.errors import ConflictError, NotFoundError, RuleViolationError
from app.core.i18n import N_, tr
from app.modules.aura.service import AuraService
from app.modules.collab_access.service import CollabAccessService, collab_required
from app.modules.content.service import ContentService
from app.modules.follows.service import FollowService
from app.modules.identity.schemas import AccountOut
from app.modules.identity.service import IdentityService
from app.modules.media.schemas import MediaKind
from app.modules.media.service import MediaService
from app.modules.notifications.schemas import NotificationKind
from app.modules.notifications.service import NotificationService
from app.modules.projects import availability
from app.modules.projects.models import ProAccess, Project, ProjectMessage, ProjectRole, ProProfile, RoleApplication
from app.modules.projects.repository import ProjectRepository
from app.modules.projects.schemas import (
    AccessRequestOut,
    ApplicationOut,
    ApplicationStatus,
    ApplyIn,
    CollaborationOut,
    Compensation,
    InboxItemOut,
    InviteIn,
    LegacyTeamMessage,
    Level,
    Means,
    MessageIn,
    MessageOut,
    MyPlace,
    PersonOut,
    ProjectEditIn,
    ProjectIn,
    ProjectOut,
    ProjectScope,
    ProjectTeam,
    ProProfileIn,
    ProProfileOut,
    ProVisibility,
    Rhythm,
    RoleOut,
    RoleSuggestionOut,
    StructureStatus,
    TalentOut,
    Where,
)
from app.shared.domains import ArtDomain

LIST_LIMIT = 50
MESSAGES_LIMIT = 200


# Après un refus, on attend avant de réinviter la même personne au même projet, ou d'y recandidater au même rôle.
INVITE_COOLDOWN_DAYS = 30
# Les dates des projets se lisent à l'heure de Paris (le même jour qu'à Casablanca en pratique).
PARIS = ZoneInfo("Europe/Paris")


def _today() -> str:
    return datetime.now(PARIS).date().isoformat()


# Invitations en attente au plus, par projet.
MAX_PENDING_INVITATIONS = 20


def _aware(moment: datetime) -> datetime:
    """SQLite rend des dates sans fuseau : elles sont en UTC."""
    return moment if moment.tzinfo else moment.replace(tzinfo=UTC)


class ProjectService:
    """Projets ouverts : des rôles à pourvoir, des candidatures, une conversation d'équipe ; et le profil pro."""

    def __init__(
        self,
        projects: ProjectRepository,
        identity: IdentityService,
        contents: ContentService,
        follows: FollowService,
        media: MediaService,
        notifications: NotificationService,
        aura: AuraService,
        collab: CollabAccessService,
        structures_verified: bool = False,
    ) -> None:
        self._aura = aura
        # Collab est payant : chaque route de Collab demande l'abonnement (ou l'invitation offerte, dans son projet).
        self._collab = collab
        self._structures_verified = structures_verified
        self._notifications = notifications
        self._media = media
        self._projects = projects
        self._identity = identity
        self._contents = contents
        self._follows = follows

    @classmethod
    def for_session(cls, session: AsyncSession, settings: Settings) -> "ProjectService":
        return cls(
            ProjectRepository(session),
            IdentityService.for_session(session),
            ContentService.for_session(session, settings),
            FollowService.for_session(session),
            MediaService.for_session(session, settings),
            NotificationService.for_session(session),
            AuraService.for_session(session, settings),
            CollabAccessService.for_session(session, settings),
            settings.structures_verified_by_default,
        )

    # Projets

    async def create(self, me: AccountOut, data: ProjectIn) -> ProjectOut:
        await self._collab.require_active(me.id)
        await self._require_pro(me)
        _check_text_and_dates(data)
        if not data.my_role.strip() or any(not r.name.strip() for r in data.roles):
            raise RuleViolationError("Chaque rôle a besoin d'un nom.")
        cover = await self._image(me, data.cover_media_id) if data.cover_media_id else None
        references = [str(await self._image(me, m)) for m in data.reference_media_ids if m]
        roles = [ProjectRole(name=data.my_role.strip(), member_id=me.id, position=0)]
        for spec in data.roles:
            # Un rôle à plusieurs places devient autant de rôles identiques : chacun a son membre.
            for _ in range(spec.places):
                roles.append(
                    ProjectRole(
                        name=spec.name.strip(),
                        description=spec.description.strip(),
                        compensation=spec.compensation.value,
                        amount=spec.amount.strip(),
                        level=spec.level.value,
                        ask_sample=spec.ask_sample,
                        ask_motivation=spec.ask_motivation,
                        ask_availability=spec.ask_availability,
                        position=len(roles),
                    )
                )
        project = await self._projects.add(
            Project(
                owner_id=me.id,
                title=data.title.strip(),
                pitch=data.pitch.strip(),
                kind=data.kind.strip(),
                city=data.city.strip(),
                where=data.where.value,
                shoot_start=data.shoot_start,
                shoot_end=data.shoot_end,
                release=data.release.strip(),
                apply_until=data.apply_until,
                means=data.means.value,
                cover_media_id=cover,
                references=",".join(references),
            ),
            roles,
        )
        return await self._out(project, me)

    async def projects(self, me: AccountOut, scope: ProjectScope) -> list[ProjectOut]:
        if scope is ProjectScope.MINE:
            # Mes projets restent lisibles sans abonnement (en lecture seule après sa fin).
            projects = await self._projects.projects_of(me.id)
        else:
            await self._collab.require_active(me.id)
            # Le projet d'un porteur absent quitte la liste des projets ouverts (son équipe le garde, dans « Mes
            # projets », avec « Compte supprimé » pour porteur).
            hidden = await self._follows.hidden_for(me.id) | await self._identity.absent_ids()
            # Un projet dont les candidatures sont closes quitte Découvrir : plus personne ne peut y entrer.
            today = _today()
            projects = [
                p
                for p in await self._projects.open_projects(LIST_LIMIT)
                if p.owner_id not in hidden and not (p.apply_until and p.apply_until < today)
            ]
        pro = await self._me_as_pro(me)
        return [await self._out(p, me, pro) for p in projects]

    async def get(self, me: AccountOut, project_id: uuid.UUID) -> ProjectOut:
        """Un projet : ouvert aux abonnés ; sans abonnement, à son équipe (lecture seule) et à qui y est invité."""
        project = await self._project(me, project_id)
        if (
            await self._place(project, me) is MyPlace.OUTSIDE
            and not await self._collab.is_active(me.id)
            and not await self._invited(project, me.id)
        ):
            raise collab_required()
        return await self._out(project, me)

    async def edit(self, me: AccountOut, project_id: uuid.UUID, data: ProjectEditIn) -> ProjectOut:
        """Le porteur corrige son projet : titre, pitch, format, lieu, dates (repousser la date limite, aussi)."""
        project = await self._owned(me, project_id)
        await self._collab.require_write(me.id, project.id)
        _check_text_and_dates(data, keep_until=project.apply_until)
        project.title, project.pitch, project.kind = data.title.strip(), data.pitch.strip(), data.kind.strip()
        project.city, project.where, project.means = data.city.strip(), data.where.value, data.means.value
        project.shoot_start, project.shoot_end, project.release = data.shoot_start, data.shoot_end, data.release.strip()
        project.apply_until = data.apply_until
        await self._projects.save()
        return await self._out(project, me)

    async def reopen(self, me: AccountOut, project_id: uuid.UUID) -> ProjectOut:
        """Un projet fermé trop tôt se rouvre ; une date limite déjà passée s'efface (sinon personne n'entrerait)."""
        project = await self._owned(me, project_id)
        await self._collab.require_write(me.id, project.id)
        project.is_open = True
        if project.apply_until and project.apply_until < _today():
            project.apply_until = ""
        await self._projects.save()
        return await self._out(project, me)

    async def delete(self, me: AccountOut, project_id: uuid.UUID) -> None:
        """Le porteur supprime son projet : il n'existe plus pour personne. L'atelier a déjà vérifié qu'il n'y a ni
        version ni signature ; une œuvre publiée le garde aussi (les crédits de l'équipe y tiennent)."""
        project = await self._owned(me, project_id)
        if await self._projects.work_of(project.id):
            raise ConflictError("L'œuvre de ce projet est publiée : ferme-le plutôt, l'équipe garde ses crédits.")
        await self._projects.withdraw_pending(project.id)
        project.is_open = False
        project.deleted_at = datetime.now(UTC)
        await self._projects.save()

    async def release_member(self, project_id: uuid.UUID, account_id: uuid.UUID) -> None:
        """Ce compte quitte l'équipe (il part, ou le porteur le retire) : ses rôles redeviennent libres, ses
        candidatures en attente sur ce projet sont retirées. Appelé par l'atelier, qui ajuste l'accord."""
        for role in await self._projects.roles(project_id):
            if role.member_id == account_id:
                role.member_id = None
        await self._projects.save()

    async def _owned(self, me: AccountOut, project_id: uuid.UUID) -> Project:
        project = await self._project(me, project_id)
        if project.owner_id != me.id:
            raise NotFoundError("Ce projet n'existe pas ou n'est pas à toi.")
        return project

    async def close(self, me: AccountOut, project_id: uuid.UUID) -> ProjectOut:
        project = await self._project(me, project_id)
        if project.owner_id != me.id:
            raise NotFoundError("Ce projet n'existe pas ou n'est pas à toi.")
        await self._collab.require_write(me.id, project.id)
        project.is_open = False
        # Fermé : plus personne n'entre. Les invitations et candidatures en attente sont retirées.
        await self._projects.withdraw_pending(project.id)
        await self._projects.save()
        return await self._out(project, me)

    # L'œuvre du projet

    async def check_work(self, author_id: uuid.UUID, project_id: uuid.UUID) -> None:
        """Seul le porteur publie l'œuvre de son projet."""
        project = await self._projects.get(project_id)
        if project is None or project.owner_id != author_id:
            raise RuleViolationError("Seul le porteur du projet publie son œuvre.")

    async def work_published(self, author_id: uuid.UUID, project_id: uuid.UUID, content_id: uuid.UUID) -> None:
        """L'œuvre du projet est publiée : elle s'y rattache, les crédits de l'équipe sont confirmés (chacun a accepté
        d'y travailler), et la discussion d'équipe l'annonce."""
        await self.check_work(author_id, project_id)
        await self._projects.set_work(project_id, content_id)
        members = {
            r.member_id for r in await self._projects.roles(project_id) if r.member_id and r.member_id != author_id
        }
        await self._contents.confirm_team_credits(content_id, members)
        await self._projects.add_message(
            ProjectMessage(
                project_id=project_id, author_id=author_id, text=N_("L'œuvre du projet est publiée"), kind="system"
            )
        )

    # Candidatures et invitations

    async def apply(self, me: AccountOut, project_id: uuid.UUID, role_id: uuid.UUID, data: ApplyIn) -> ProjectOut:
        # Candidater demande l'abonnement : l'invitation offerte ne vaut que sur invitation.
        await self._collab.require_active(me.id)
        await self._require_pro(me)
        project = await self._project(me, project_id)
        role = await self._free_role(project, role_id)
        if project.owner_id == me.id:
            raise RuleViolationError("C'est ton projet : invite plutôt quelqu'un sur ce rôle.")
        if await self._place(project, me) is MyPlace.MEMBER:
            raise ConflictError("Tu fais déjà partie de l'équipe de ce projet.")
        if project.apply_until and project.apply_until < _today():
            raise ConflictError("Les candidatures de ce projet sont closes.")
        if role.ask_sample and not data.sample_media_id:
            raise RuleViolationError("Ce rôle demande un extrait de ton travail.")
        if role.ask_motivation and not data.message.strip():
            raise RuleViolationError("Ce rôle demande un mot de motivation.")
        if role.ask_availability and not data.available:
            raise RuleViolationError("Ce rôle demande d'être disponible aux dates du projet.")
        sample = None
        if data.sample_media_id:
            try:
                sample = uuid.UUID(data.sample_media_id)
            except ValueError as error:
                raise NotFoundError("Cet extrait n'existe pas.") from error
            await self._media.owned_by(sample, me.id)
        refused = await self._projects.last_declined(role.id, me.id)
        if refused is not None:
            wait = INVITE_COOLDOWN_DAYS - (datetime.now(UTC) - _aware(refused.created_at)).days
            if wait > 0:
                raise ConflictError(
                    tr("Ta candidature n'a pas été retenue : tu pourras la proposer à nouveau dans {n} jours.", n=wait)
                    if wait > 1
                    else tr(
                        "Ta candidature n'a pas été retenue : tu pourras la proposer à nouveau dans {n} jour.", n=wait
                    )
                )
        if await self._projects.pending_for(role.id, me.id) is None:
            await self._projects.add_application(
                RoleApplication(
                    role_id=role.id,
                    applicant_id=me.id,
                    message=data.message.strip(),
                    sample_media_id=sample,
                    available=data.available,
                )
            )
            await self._notifications.project_event(
                [project.owner_id], NotificationKind.PROJECT_APPLICATION, me.id, project.id, project.title
            )
        return await self._out(project, me)

    async def invite(self, me: AccountOut, project_id: uuid.UUID, role_id: uuid.UUID, data: InviteIn) -> ProjectOut:
        project = await self._project(me, project_id)
        if project.owner_id != me.id:
            raise NotFoundError("Ce projet n'existe pas ou n'est pas à toi.")
        await self._collab.require_active(me.id)
        role = await self._free_role(project, role_id)
        person = await self._identity.get_visible_by_handle(data.handle.strip().lower().removeprefix("@"))
        if person.id == me.id:
            raise RuleViolationError("Tu tiens déjà un rôle dans ton projet.")
        target = await self._projects.profile(person.id)
        if target is None or not target.enabled:
            raise ConflictError(
                tr("@{handle} n'a pas de profil Collab : les projets lui sont fermés.", handle=person.handle)
            )
        if await self._follows.separated(me.id, person.id):
            # Un blocage ne se devine pas : la même réponse que pour un compte qui n'existe pas.
            raise NotFoundError(tr("Aucun compte « {handle} ».", handle=data.handle.strip().lstrip("@")))
        roles = await self._projects.roles(project.id)
        if any(r.member_id == person.id for r in roles):
            raise ConflictError(tr("@{handle} fait déjà partie de l'équipe.", handle=person.handle))
        # Pas de relance à l'infini : une invitation en attente par personne et par projet,
        # un temps de repos après un refus, et un plafond d'invitations en attente.
        sent = await self._projects.project_invitations(project.id)
        pending = [i for i in sent if i.status == "pending"]
        if any(i.applicant_id == person.id for i in pending):
            raise ConflictError(tr("@{handle} a déjà une invitation en attente pour ce projet.", handle=person.handle))
        declined = [i for i in sent if i.applicant_id == person.id and i.status == "declined"]
        if declined:
            wait = INVITE_COOLDOWN_DAYS - (datetime.now(UTC) - _aware(declined[0].created_at)).days
            if wait > 0:
                raise ConflictError(
                    tr(
                        "@{handle} a décliné ton invitation : tu pourras l'inviter à nouveau dans {n} jours.",
                        handle=person.handle,
                        n=wait,
                    )
                    if wait > 1
                    else tr(
                        "@{handle} a décliné ton invitation : tu pourras l'inviter à nouveau dans {n} jour.",
                        handle=person.handle,
                        n=wait,
                    )
                )
        if len(pending) >= MAX_PENDING_INVITATIONS:
            raise ConflictError("Trop d'invitations en attente : attends des réponses ou retire-en quelques-unes.")
        await self._projects.add_application(
            RoleApplication(role_id=role.id, applicant_id=person.id, message=data.message.strip(), invited=True)
        )
        await self._notifications.project_event(
            [person.id], NotificationKind.PROJECT_INVITATION, me.id, project.id, project.title
        )
        return await self._out(project, me)

    async def withdraw(self, me: AccountOut, application_id: uuid.UUID) -> None:
        """Le porteur retire une invitation ; la personne qui a candidaté retire sa candidature."""
        application = await self._projects.application(application_id)
        role = await self._projects.role(application.role_id) if application else None
        project = await self._projects.get(role.project_id) if role else None
        if application is None or role is None or project is None or application.status != "pending":
            raise NotFoundError("Cette proposition n'est plus en attente.")
        author = project.owner_id if application.invited else application.applicant_id
        if author != me.id:
            raise NotFoundError("Cette proposition n'est plus en attente.")
        application.status = "withdrawn"
        await self._projects.save()

    async def applications(self, me: AccountOut, project_id: uuid.UUID) -> list[ApplicationOut]:
        project = await self._project(me, project_id)
        if project.owner_id != me.id:
            return []
        # Les candidatures reçues, puis les invitations envoyées encore en attente (marquées « invited »).
        received = list(await self._projects.applications_for_project(project.id))
        sent = [i for i in await self._projects.project_invitations(project.id) if i.status == "pending"]
        absent = await self._identity.absent_ids()
        return [await self._application_out(a) for a in received + sent if a.applicant_id not in absent]

    async def invitations(self, me: AccountOut) -> list[ApplicationOut]:
        """Les invitations reçues ; celle d'un projet dont le porteur est absent n'y paraît plus."""
        absent = await self._identity.absent_ids()
        out = []
        for invitation in await self._projects.invitations_for(me.id):
            role = await self._projects.role(invitation.role_id)
            project = await self._projects.get(role.project_id) if role else None
            if project is None or project.owner_id in absent or not project.is_open:
                continue
            out.append(await self._application_out(invitation))
        return out

    async def answer(self, me: AccountOut, application_id: uuid.UUID, accept: bool) -> ApplicationOut:
        """Le porteur répond à une candidature ; la personne invitée répond à une invitation."""
        application = await self._projects.application(application_id)
        role = await self._projects.role(application.role_id) if application else None
        project = await self._projects.get(role.project_id) if role else None
        if application is None or role is None or project is None:
            raise NotFoundError("Cette proposition n'existe plus.")
        answerer = application.applicant_id if application.invited else project.owner_id
        if answerer != me.id:
            raise NotFoundError("Cette proposition n'existe plus.")
        if application.status != "pending":
            raise ConflictError("Cette proposition a déjà reçu une réponse.")
        if accept:
            if not project.is_open:
                raise ConflictError("Ce projet est fermé.")
            if role.member_id is not None:
                raise ConflictError("Ce rôle vient d'être pris.")
            team = await self._projects.roles(project.id)
            if application.applicant_id == project.owner_id or any(
                r.member_id == application.applicant_id for r in team
            ):
                raise ConflictError("Cette personne fait déjà partie de l'équipe.")
            if application.invited:
                await self._require_pro(me)
                # Un abonné entre ; sinon l'invitation offerte, si elle est libre, est prise pour ce projet.
                await self._collab.join_by_invitation(me.id, project.id)
            else:
                await self._collab.require_write(me.id, project.id)
            role.member_id = application.applicant_id
            application.status = "accepted"
            await self._projects.decline_others(role.id, application.id)
            joined = await self._person(application.applicant_id)
            await self._projects.add_message(
                ProjectMessage(
                    project_id=project.id,
                    author_id=application.applicant_id,
                    text=f"@{joined.handle} a rejoint l'équipe · {role.name.lower()}",  # traduit à la lecture
                    kind="system",
                )
            )
        else:
            application.status = "declined"
        await self._projects.save()
        if accept:
            # L'invité qui accepte prévient le porteur ; le porteur qui accepte prévient la personne.
            # Un refus reste muet.
            if application.invited:
                await self._notifications.project_event(
                    [project.owner_id], NotificationKind.PROJECT_JOINED, me.id, project.id, project.title
                )
            else:
                await self._notifications.project_event(
                    [application.applicant_id], NotificationKind.PROJECT_WELCOME, me.id, project.id, project.title
                )
        return await self._application_out(application)

    # Conversation d'équipe

    async def messages(self, me: AccountOut, project_id: uuid.UUID) -> list[MessageOut]:
        project = await self._team_project(me, project_id)
        messages = [await self._message_out(m, me) for m in await self._projects.messages(project.id, MESSAGES_LIMIT)]
        await self._projects.mark_read(project.id, me.id, datetime.now(UTC))
        return messages

    async def post(self, me: AccountOut, project_id: uuid.UUID, data: MessageIn) -> MessageOut:
        project = await self._team_project(me, project_id)
        await self._collab.require_write(me.id, project.id)
        if not data.text.strip() and not data.media_id:
            raise RuleViolationError("Écris un message ou joins une photo.")
        media = await self._image(me, data.media_id) if data.media_id else None
        message = await self._projects.add_message(
            ProjectMessage(project_id=project.id, author_id=me.id, text=data.text.strip(), media_id=media)
        )
        await self._projects.mark_read(project.id, me.id, message.created_at)
        return await self._message_out(message, me)

    # Messagerie : la conversation d'équipe de chaque projet (appelé par le module messages)

    async def teams_of(self, account_id: uuid.UUID) -> list[ProjectTeam]:
        """Les projets dont ce compte est le porteur ou un membre."""
        return [await self._team(project) for project in await self._projects.projects_of(account_id)]

    async def team(self, project_id: uuid.UUID) -> ProjectTeam | None:
        project = await self._projects.get(project_id)
        return await self._team(project) if project is not None else None

    async def mark_team_read(self, account_id: uuid.UUID, project_id: uuid.UUID, at: datetime) -> None:
        """La conversation d'équipe lue dans la messagerie : les non-lus du projet (pastilles du Créatif) tombent."""
        await self._projects.mark_read(project_id, account_id, at)

    async def legacy_messages(self, project_id: uuid.UUID, after: datetime | None) -> list[LegacyTeamMessage]:
        """Les messages de l'ancienne discussion d'équipe écrits après `after`, dans l'ordre."""
        return [
            LegacyTeamMessage(
                id=m.id,
                author_id=m.author_id,
                text=m.text,
                media_id=m.media_id,
                is_system=m.kind == "system",
                created_at=m.created_at,
            )
            for m in await self._projects.messages_after(project_id, after)
        ]

    @staticmethod
    def system_text(text: str) -> str:
        """Un message de l'équipe écrit par Diniz, dans la langue de qui le lit."""
        return _system_text(text)

    async def _team(self, project: Project) -> ProjectTeam:
        members = [r.member_id for r in await self._projects.roles(project.id) if r.member_id is not None]
        return ProjectTeam(
            project_id=project.id,
            title=project.title,
            kind=project.kind,
            city=project.city,
            shoot_start=project.shoot_start,
            shoot_end=project.shoot_end,
            cover_url=await self._media_url(project.cover_media_id),
            member_ids=[project.owner_id, *dict.fromkeys(m for m in members if m != project.owner_id)],
        )

    async def inbox(self, me: AccountOut) -> list[InboxItemOut]:
        """Les discussions de mes projets, la plus récente d'abord, avec les non-lus."""
        items = []
        for project in await self._projects.projects_of(me.id):
            last = await self._projects.last_message(project.id)
            author = await self._person(last.author_id) if last else None
            items.append(
                InboxItemOut(
                    project_id=project.id,
                    title=project.title,
                    cover_url=await self._media_url(project.cover_media_id),
                    last_author="" if last is None or last.kind == "system" or author is None else author.handle,
                    last_text=(last.text or "Photo") if last else "",
                    last_at=last.created_at if last else project.created_at,
                    unread=await self._projects.unread(project.id, me.id),
                )
            )
        items.sort(key=lambda item: item.last_at, reverse=True)
        return items

    # Profil pro

    async def update_profile(self, me: AccountOut, data: ProProfileIn) -> ProProfileOut:
        roles = [r.strip() for r in data.roles if r.strip()][:5]
        before = await self._projects.profile(me.id)
        siret = "".join(data.siret.split())
        name = data.structure_name.strip()
        if siret and not valid_siret(siret):
            raise RuleViolationError(
                "Ce SIRET n'est pas valide : 14 chiffres, tels qu'ils figurent sur l'avis de situation."
            )
        if siret and not name:
            raise RuleViolationError("Indique le nom de la structure qui correspond à ce SIRET.")
        if not siret:
            name, status = "", StructureStatus.NONE.value
        elif before and before.siret == siret and before.structure_name == name:
            status = before.structure_status
        else:
            # Nouveau SIRET ou nouveau nom : vérifié à nouveau avant d'être montré.
            status = (StructureStatus.VERIFIED if self._structures_verified else StructureStatus.PENDING).value
        await self._projects.save_profile(
            ProProfile(
                account_id=me.id,
                roles="|".join(roles),
                city=data.city.strip(),
                available=data.available,
                available_from=data.available_from if data.available else "",
                # Toujours dans le même ordre : semaine, week-end, soir ; rémunéré, bénévole, échange.
                rhythms="|".join(r.value for r in Rhythm if r in data.rhythms) if data.available else "",
                terms="|".join(t.value for t in Compensation if t in data.terms) if data.available else "",
                visibility=data.visibility.value,
                structure_name=name,
                siret=siret,
                structure_status=status,
                enabled=before.enabled if before else True,
            )
        )
        return await self.profile(me, me.handle)

    async def set_enabled(self, me: AccountOut, enabled: bool) -> ProProfileOut:
        """Active ou désactive son profil pro ; le désactiver cache la face Pro sans rien effacer."""
        saved = await self._projects.profile(me.id)
        if saved is None:
            await self._projects.save_profile(ProProfile(account_id=me.id, enabled=enabled))
        else:
            saved.enabled = enabled
            await self._projects.save()
        return await self.profile(me, me.handle)

    async def profile(self, me: AccountOut, handle: str) -> ProProfileOut:
        person = await self._identity.get_visible_by_handle(handle.strip().lower().removeprefix("@"))
        if await self._follows.separated(me.id, person.id):
            raise NotFoundError(tr("Aucun compte « {handle} ».", handle=handle))
        saved = await self._projects.profile(person.id)
        visibility = ProVisibility(saved.visibility) if saved else ProVisibility.EVERYONE
        is_me = person.id == me.id
        if not is_me:
            # La face Collab des autres : réservée aux abonnés, et visible seulement si son compte est abonné.
            await self._collab.require_active(me.id)
        if not is_me and (saved is None or not saved.enabled or not await self._collab.is_active(person.id)):
            raise NotFoundError(tr("@{handle} n'a pas de profil Collab.", handle=person.handle))
        access = None if is_me else await self._projects.access(me.id, person.id)
        if not is_me and visibility is ProVisibility.NOBODY:
            raise NotFoundError("Ce profil Collab n'est pas visible.")
        if not is_me and visibility is ProVisibility.ACCEPTED and (access is None or access.status != "accepted"):
            # Face Pro réservée : seul le nom est montré, avec la possibilité de demander l'accès.
            return ProProfileOut(
                handle=person.handle,
                display_name=person.display_name,
                roles=[],
                city="",
                availability="",
                collaborations=[],
                common=[],
                is_me=False,
                visibility=visibility,
                locked=True,
                # Un refus reste muet : la demande paraît toujours envoyée.
                access_requested=access is not None and access.status in ("pending", "declined"),
                projects_count=0,
                partners_count=0,
                pending_access=0,
                structure=verified_structure(saved),
                structure_status=StructureStatus.VERIFIED if verified_structure(saved) else StructureStatus.NONE,
                siret="",
                enabled=True,
            )
        collaborations = await self._collaborations(person.id)
        mine = (
            {p.handle for c in await self._collaborations(me.id) for p in c.partners} if person.id != me.id else set()
        )
        theirs = {p.handle: p for c in collaborations for p in c.partners}
        return ProProfileOut(
            handle=person.handle,
            display_name=person.display_name,
            roles=[r for r in (saved.roles.split("|") if saved else []) if r],
            city=saved.city if saved else "",
            availability=_availability(saved),
            available=bool(saved and saved.available),
            available_from=saved.available_from if saved else "",
            rhythms=_split(saved.rhythms) if saved else [],
            terms=_split(saved.terms) if saved else [],
            collaborations=collaborations,
            common=[theirs[h] for h in sorted(mine & set(theirs)) if h != me.handle],
            is_me=is_me,
            visibility=visibility,
            locked=False,
            access_requested=False,
            projects_count=len([p for p in await self._projects.projects_of(person.id) if p.is_open]),
            partners_count=len(theirs),
            pending_access=len(await self._projects.pending_access(person.id)) if is_me else 0,
            structure=(saved.structure_name if saved else "") if is_me else verified_structure(saved),
            structure_status=(
                StructureStatus(saved.structure_status if saved else "none")
                if is_me
                else (StructureStatus.VERIFIED if verified_structure(saved) else StructureStatus.NONE)
            ),
            siret=(saved.siret if saved else "") if is_me else "",
            enabled=bool(saved and saved.enabled),
        )

    async def request_access(self, me: AccountOut, handle: str) -> ProProfileOut:
        person = await self._identity.get_visible_by_handle(handle.strip().lower().removeprefix("@"))
        if person.id != me.id:
            await self._collab.require_active(me.id)
        if person.id != me.id and await self._projects.access(me.id, person.id) is None:
            await self._projects.add_access(ProAccess(requester_id=me.id, target_id=person.id))
            await self._notifications.pro_access_requested(person.id, me.id)
        return await self.profile(me, person.handle)

    async def access_requests(self, me: AccountOut) -> list[AccessRequestOut]:
        absent = await self._identity.absent_ids()
        return [
            AccessRequestOut(id=a.id, requester=await self._person(a.requester_id), created_at=a.created_at)
            for a in await self._projects.pending_access(me.id)
            if a.requester_id not in absent
        ]

    async def answer_access(self, me: AccountOut, access_id: uuid.UUID, accept: bool) -> None:
        access = await self._projects.access_by_id(access_id)
        if access is None or access.target_id != me.id or access.status != "pending":
            raise NotFoundError("Cette demande n'existe plus.")
        access.status = "accepted" if accept else "declined"
        await self._projects.save()
        await self._notifications.pro_access_answered(me.id, access.requester_id, accepted=accept)

    async def talents(
        self, me: AccountOut, query: str, city: str, available: bool, common_only: bool
    ) -> list[TalentOut]:
        """Profils pro visibles : par rôle ou nom, ville, disponibilité, partenaires en commun. Un compte supprimé (ou
        en cours de suppression) ou suspendu n'y paraît jamais.

        D'abord le tri sur les champs du profil (rôles, ville, disponibilité, nom lu en une fois), puis les cartes des
        profils gardés, lues par lots : le nombre de requêtes ne dépend plus du nombre de profils. Toutes les cartes
        gardées sont calculées, pas seulement les 50 premières : leur ordre dépend de ce qu'elles contiennent
        (partenaires en commun, palier, collaborations)."""
        await self._collab.require_active(me.id)
        hidden = await self._follows.hidden_for(me.id) | await self._identity.absent_ids()
        mine = await self._partners_of(me.id)
        needle, place = query.strip().lower(), city.strip().lower()
        profiles = await self._subscribed(
            [s for s in await self._projects.profiles() if s.account_id != me.id and s.account_id not in hidden]
        )
        people = await self._identity.present_many([s.account_id for s in profiles])
        kept: list[ProProfile] = []
        for saved in profiles:
            person = people.get(saved.account_id)
            if person is None:
                continue
            haystack = " ".join([person.handle, person.display_name, verified_structure(saved), saved.roles]).lower()
            if needle and needle not in haystack:
                continue
            if place and place not in saved.city.lower():
                continue
            if available and not availability.is_available_now(saved.available, saved.available_from):
                continue
            kept.append(saved)
        cards = await self._talents(me, kept, mine)
        found = [cards[s.account_id] for s in kept if not (common_only and cards[s.account_id].common_count == 0)]
        found.sort(key=lambda t: (t.locked, -t.common_count, -t.palier, -t.collaborations_count))
        return found[:50]

    async def suggestions(self, me: AccountOut) -> list[RoleSuggestionOut]:
        """Pour chaque rôle libre de mes projets ouverts : les talents qui font ce rôle, d'abord ceux de la ville du
        projet et disponibles. Les membres du projet et les personnes déjà proposées sur ce rôle n'y sont pas, ni un
        compte supprimé ou suspendu. Les cartes de tous les talents retenus se lisent ensemble, par lots."""
        await self._collab.require_active(me.id)
        hidden = await self._follows.hidden_for(me.id) | await self._identity.absent_ids()
        mine = await self._partners_of(me.id)
        profiles = await self._subscribed(
            [p for p in await self._projects.profiles() if p.account_id != me.id and p.account_id not in hidden]
        )
        picks: list[tuple[Project, ProjectRole, list[ProProfile]]] = []
        for project in await self._projects.projects_of(me.id):
            if project.owner_id != me.id or not project.is_open:
                continue
            roles = await self._projects.roles(project.id)
            members = {r.member_id for r in roles if r.member_id}
            seen: set[str] = set()
            for role in roles:
                if role.member_id is not None or role.name.lower() in seen:
                    continue
                seen.add(role.name.lower())
                proposed = await self._projects.applicants_for_role(role.id)
                fits = [
                    p
                    for p in profiles
                    if p.account_id not in members
                    and p.account_id not in proposed
                    and _matches(role.name, {r.strip().lower() for r in p.roles.split("|") if r.strip()})
                ]
                town = _town(project.city)
                fits.sort(
                    key=lambda p: (
                        not (town and _town(p.city) == town),
                        not availability.is_available_now(p.available, p.available_from),
                    )
                )
                picks.append((project, role, fits[:10]))
        wanted = list({saved.account_id: saved for _, _, fits in picks for saved in fits}.values())
        talents = await self._talents(me, wanted, mine)
        result = []
        for project, role, fits in picks:
            found = [talents[s.account_id] for s in fits if not talents[s.account_id].locked]
            if found:
                result.append(
                    RoleSuggestionOut(
                        project_id=project.id,
                        project_title=project.title,
                        role_id=role.id,
                        role_name=role.name,
                        talents=found,
                    )
                )
        return result

    async def _talents(self, me: AccountOut, profiles: list[ProProfile], mine: set[str]) -> dict[uuid.UUID, TalentOut]:
        """Les cartes de talent de ces profils : rôles, ville, disponibilité, œuvre la plus forte et palier. Lues par
        lots (comptes, accès, collaborations, œuvres, aura, paliers) : quelques requêtes, quel que soit leur nombre."""
        ids = [s.account_id for s in profiles]
        people = await self._identity.present_many(ids)
        accesses = await self._projects.accesses(me.id, ids)
        locked = {
            s.account_id: s.visibility == "accepted"
            and (s.account_id not in accesses or accesses[s.account_id].status != "accepted")
            for s in profiles
        }
        open_ids = [i for i in ids if not locked[i]]
        collaborations = await self._collaboration_cards(open_ids)
        works = await self._contents.recent_digests(open_ids, 30)
        auras = await self._aura.summaries([w.id for i in open_ids for w in works[i]])
        best = {i: max(works[i], key=lambda w: auras[w.id].plus) for i in open_ids if works[i]}
        paliers = await self._aura.paliers([(i, ArtDomain(b.domain)) for i, b in best.items() if b.domain])
        cards = {}
        for saved in profiles:
            account_id = saved.account_id
            person = people.get(account_id) or await self._identity.get_account(account_id)
            closed = locked[account_id]
            done = [] if closed else collaborations[account_id]
            partners = [h for _, _, handles in done for h in handles if h in mine]
            top = best.get(account_id)
            cards[account_id] = TalentOut(
                handle=person.handle,
                display_name=person.display_name,
                avatar_url=person.avatar_url,
                roles=[] if closed else [r for r in saved.roles.split("|") if r],
                city="" if closed else saved.city,
                availability="" if closed else _availability(saved),
                locked=closed,
                collaborations_count=len(done),
                common_count=len(set(partners)),
                thumbnails=[thumbnail for _, thumbnail, _ in done[:3]],
                structure=verified_structure(saved),
                cover_url=top.media_url if top else "",
                cover_kind=top.media_kind if top else "",
                art=top.domain if top and top.domain else "",
                palier=paliers.get((account_id, ArtDomain(top.domain)), 0) if top and top.domain else 0,
                common_with=partners[0] if partners else "",
            )
        return cards

    async def _partners_of(self, account_id: uuid.UUID) -> set[str]:
        """Les identifiants de mes partenaires (ceux de mes collaborations), pour « en commun »."""
        return {h for _, _, handles in (await self._collaboration_cards([account_id]))[account_id] for h in handles}

    async def _collaboration_cards(
        self, account_ids: list[uuid.UUID]
    ) -> dict[uuid.UUID, list[tuple[uuid.UUID, str, list[str]]]]:
        """`_collaborations` pour plusieurs comptes, lu par lots, réduit à ce qu'une carte de talent en montre :
        (œuvre, vignette, identifiants des partenaires), dans le même ordre et selon les mêmes règles."""
        if not account_ids:
            return {}
        absent = await self._identity.absent_ids()
        projects = await self._projects.works_with_many(account_ids)
        roles = await self._projects.roles_of(list({p.id for works in projects.values() for p, _ in works}))
        project_works = await self._contents.visible_digests([c for works in projects.values() for _, c in works])
        credited = await self._contents.collaboration_digests(account_ids)
        named = {
            *account_ids,
            *(p.owner_id for works in projects.values() for p, _ in works),
            *(r.member_id for rs in roles.values() for r in rs if r.member_id),
            *(i for works in credited.values() for w in works for i in (w.creator_id, *w.credit_ids)),
        }
        people = await self._identity.present_many(list(named))

        def handle(account_id: uuid.UUID) -> str:
            """Comme `_person` : absent ou disparu, la carte « Compte supprimé » n'a pas d'identifiant."""
            return people[account_id].handle if account_id in people else ""

        result: dict[uuid.UUID, list[tuple[uuid.UUID, str, list[str]]]] = {}
        for account_id in account_ids:
            cards: list[tuple[uuid.UUID, str, list[str]]] = []
            # Les œuvres de ses projets d'abord (même sans crédit) : l'équipe est sa partenaire.
            for project, content_id in projects[account_id]:
                work = project_works.get(content_id)
                if work is None:
                    continue
                team = {project.owner_id, *(r.member_id for r in roles[project.id] if r.member_id)} - {account_id}
                team -= absent
                cards.append((work.id, work.media_url, [handle(p) for p in team]))
            # Puis ses crédits confirmés ; l'œuvre d'un compte absent ne s'affiche plus.
            own = handle(account_id)
            for work in credited[account_id]:
                if work.creator_id in absent:
                    continue
                partners = [handle(i) for i in work.credit_ids if i in people]
                if work.creator_id != account_id:
                    partners.insert(0, handle(work.creator_id))
                if any(c[0] == work.id for c in cards):
                    continue
                cards.append((work.id, work.media_url, [p for p in partners if p != own]))
            result[account_id] = cards
        return result

    # Outils

    async def _require_pro(self, me: AccountOut) -> None:
        """Les projets sont réservés aux profils pro activés (Paramètres, puis Compte)."""
        saved = await self._projects.profile(me.id)
        if saved is None or not saved.enabled:
            raise RuleViolationError(
                "Active ton profil Collab (Paramètres, Compte) pour lancer ou rejoindre un projet."
            )

    async def _subscribed(self, profiles: list[ProProfile]) -> list[ProProfile]:
        """Seuls les abonnés sont dans Talents (et dans les suggestions)."""
        active = await self._collab.active_ids([p.account_id for p in profiles])
        return [p for p in profiles if p.account_id in active]

    async def _invited(self, project: Project, account_id: uuid.UUID) -> bool:
        """Une invitation en attente pour moi dans ce projet : je peux la lire sans abonnement."""
        for invitation in await self._projects.invitations_for(account_id):
            role = await self._projects.role(invitation.role_id)
            if role is not None and role.project_id == project.id:
                return True
        return False

    # Collab payant : ce que l'atelier et la messagerie demandent

    async def can_write(self, account_id: uuid.UUID, project_id: uuid.UUID) -> bool:
        """Écrire dans ce projet (version, note, message, signature) : abonné, ou invité offert de ce projet."""
        return await self._collab.can_write(account_id, project_id)

    async def require_write(self, account_id: uuid.UUID, project_id: uuid.UUID) -> None:
        await self._collab.require_write(account_id, project_id)

    async def project_of_work(self, content_id: uuid.UUID) -> uuid.UUID | None:
        """Le projet d'où vient cette œuvre publiée, s'il y en a un."""
        return await self._projects.project_of_work(content_id)

    async def _collaborations(self, account_id: uuid.UUID) -> list[CollaborationOut]:
        """Ses œuvres à plusieurs : celles de ses projets d'abord (même sans crédit), puis ses crédits confirmés."""
        result = await self._project_works(account_id)
        absent = await self._identity.absent_ids()
        for content, role in await self._contents.collaborations(account_id):
            if content.creator_id in absent:
                continue  # l'œuvre d'un compte absent ne s'affiche plus (ni dans les vignettes d'un talent)
            # Les crédits d'un compte absent en sont déjà sortis (ContentService).
            partners = [
                PersonOut(handle=c.handle, display_name=c.display_name, avatar_url=c.avatar_url)
                for c in content.credits
            ]
            if content.creator_id != account_id:
                creator = await self._identity.visible(content.creator_id)
                partners.insert(
                    0,
                    PersonOut(handle=creator.handle, display_name=creator.display_name, avatar_url=creator.avatar_url),
                )
            if any(c.content_id == content.id for c in result):
                continue
            me = await self._identity.get_account(account_id)
            result.append(
                CollaborationOut(
                    content_id=content.id,
                    title=content.title.split("\n")[0][:80],
                    thumbnail_url=content.media.url,
                    role=role,
                    partners=[p for p in partners if p.handle != me.handle],
                )
            )
        return result

    async def _project_works(self, account_id: uuid.UUID) -> list[CollaborationOut]:
        """Les œuvres de ses projets : il y a sa place (porteur ou membre), l'équipe est sa partenaire."""
        found = []
        for project, content_id in await self._projects.works_with(account_id):
            try:
                content = await self._contents.get(content_id)
            except NotFoundError:
                continue
            roles = await self._projects.roles(project.id)
            me = await self._identity.get_account(account_id)
            # Son rôle : celui de son crédit s'il en a un (« au montage »), sinon sa place dans l'équipe.
            mine = next((c.role for c in content.credits if c.handle == me.handle), "") or next(
                (r.name.lower() for r in roles if r.member_id == account_id), "porteur du projet"
            )
            team = {project.owner_id, *(r.member_id for r in roles if r.member_id)} - {account_id}
            team -= await self._identity.absent_ids()  # un partenaire absent quitte la liste
            found.append(
                CollaborationOut(
                    content_id=content.id,
                    title=content.title.split("\n")[0][:80] or project.title,
                    thumbnail_url=content.media.url,
                    role=mine,
                    partners=[await self._person(person) for person in team],
                )
            )
        return found

    async def _image(self, me: AccountOut, media_id: str) -> uuid.UUID:
        try:
            media = await self._media.owned_by(uuid.UUID(media_id), me.id)
        except ValueError as error:
            raise NotFoundError("Cette image n'existe pas.") from error
        if media.kind is not MediaKind.IMAGE:
            raise RuleViolationError("La couverture et les références sont des images.")
        return media.id

    async def _media_url(self, media_id: uuid.UUID | None) -> str:
        return (await self._media.get(media_id)).url if media_id else ""

    async def _project(self, me: AccountOut, project_id: uuid.UUID) -> Project:
        project = await self._projects.get(project_id)
        if project is None or await self._follows.separated(me.id, project.owner_id):
            raise NotFoundError("Ce projet n'existe pas.")
        return project

    async def _team_project(self, me: AccountOut, project_id: uuid.UUID) -> Project:
        project = await self._project(me, project_id)
        if await self._place(project, me) is MyPlace.OUTSIDE:
            raise NotFoundError("La conversation est réservée à l'équipe du projet.")
        return project

    async def _free_role(self, project: Project, role_id: uuid.UUID) -> ProjectRole:
        role = await self._projects.role(role_id)
        if role is None or role.project_id != project.id:
            raise NotFoundError("Ce rôle n'existe pas.")
        if role.member_id is not None:
            raise ConflictError("Ce rôle est déjà pris.")
        if not project.is_open:
            raise ConflictError("Ce projet est fermé.")
        return role

    async def _place(self, project: Project, me: AccountOut) -> MyPlace:
        if project.owner_id == me.id:
            return MyPlace.OWNER
        if any(r.member_id == me.id for r in await self._projects.roles(project.id)):
            return MyPlace.MEMBER
        return MyPlace.OUTSIDE

    async def _person(self, account_id: uuid.UUID) -> PersonOut:
        """Porteur, membre, candidat, auteur d'un message : absent, « Compte supprimé », sans identifiant ni lien."""
        account = await self._identity.visible(account_id)
        return PersonOut(handle=account.handle, display_name=account.display_name, avatar_url=account.avatar_url)

    async def _me_as_pro(self, me: AccountOut) -> tuple[set[str], str]:
        """Mes rôles et ma ville (profil pro), pour « Ton rôle y manque » et « Près de chez toi »."""
        saved = await self._projects.profile(me.id)
        if saved is None:
            return set(), ""
        return {r.strip().lower() for r in saved.roles.split("|") if r.strip()}, _town(saved.city)

    async def _out(self, project: Project, me: AccountOut, pro: tuple[set[str], str] | None = None) -> ProjectOut:
        my_roles, my_town = pro if pro is not None else await self._me_as_pro(me)
        roles = await self._projects.roles(project.id)
        applied = await self._projects.my_role_ids_applied(me.id, [r.id for r in roles])
        role_outs = []
        for role in roles:
            member = await self._person(role.member_id) if role.member_id else None
            role_outs.append(
                RoleOut(
                    id=role.id,
                    name=role.name,
                    description=role.description,
                    compensation=Compensation(role.compensation),
                    amount=role.amount,
                    level=Level(role.level),
                    ask_sample=role.ask_sample,
                    ask_motivation=role.ask_motivation,
                    ask_availability=role.ask_availability,
                    member_handle=member.handle if member else "",
                    member_name=member.display_name if member else "",
                    member_avatar_url=member.avatar_url if member else "",
                    i_applied=role.id in applied,
                )
            )
        place = await self._place(project, me)
        return ProjectOut(
            where=Where(project.where),
            shoot_start=project.shoot_start,
            shoot_end=project.shoot_end,
            release=project.release,
            apply_until=project.apply_until,
            means=Means(project.means),
            cover_url=await self._media_url(project.cover_media_id),
            reference_urls=[await self._media_url(uuid.UUID(m)) for m in project.references.split(",") if m],
            id=project.id,
            title=project.title,
            pitch=project.pitch,
            kind=project.kind,
            city=project.city,
            owner=await self._person(project.owner_id),
            roles=role_outs,
            is_open=project.is_open,
            my_place=place,
            pending_applications=len(await self._projects.applications_for_project(project.id))
            if place is MyPlace.OWNER
            else 0,
            messages_count=await self._projects.messages_count(project.id) if place is not MyPlace.OUTSIDE else 0,
            created_at=project.created_at,
            missing_role=next(
                (
                    r.name
                    for r in roles
                    if r.member_id is None and place is MyPlace.OUTSIDE and _matches(r.name, my_roles)
                ),
                "",
            ),
            near=bool(my_town) and _town(project.city) == my_town,
            work_id=str(work) if (work := await self._projects.work_of(project.id)) else "",
            read_only=place is not MyPlace.OUTSIDE and not await self._collab.can_write(me.id, project.id),
        )

    async def _application_out(self, application: RoleApplication) -> ApplicationOut:
        role = await self._projects.role(application.role_id)
        project = await self._projects.get(role.project_id) if role else None
        return ApplicationOut(
            id=application.id,
            project_id=project.id if project else application.role_id,
            project_title=project.title if project else "",
            role_name=role.name if role else "",
            invited=application.invited,
            applicant=await self._person(application.applicant_id),
            message=application.message,
            sample_url=await self._media_url(application.sample_media_id),
            sample_kind=(
                (await self._media.get(application.sample_media_id)).kind.value if application.sample_media_id else ""
            ),
            available=application.available,
            status=ApplicationStatus(application.status),
            created_at=application.created_at,
        )

    async def _message_out(self, message: ProjectMessage, me: AccountOut) -> MessageOut:
        return MessageOut(
            id=message.id,
            author=await self._person(message.author_id),
            text=_system_text(message.text) if message.kind == "system" else message.text,
            media_url=await self._media_url(message.media_id),
            is_system=message.kind == "system",
            is_mine=message.author_id == me.id,
            created_at=message.created_at,
        )


def _check_text_and_dates(data: ProjectIn | ProjectEditIn, keep_until: str = "") -> None:
    """Un titre, des dates dans l'ordre, une date limite à venir (celle déjà enregistrée peut rester telle quelle)."""
    if not data.title.strip():
        raise RuleViolationError("Donne un titre à ton projet.")
    if data.shoot_start and data.shoot_end and data.shoot_end < data.shoot_start:
        raise RuleViolationError("La fin ne peut pas venir avant le début.")
    if data.apply_until and data.apply_until != keep_until and data.apply_until < _today():
        raise RuleViolationError("La date limite des candidatures est déjà passée.")


def verified_structure(profile: ProProfile | None) -> str:
    """Nom de la structure, seulement une fois vérifiée."""
    return profile.structure_name if profile and profile.structure_status == StructureStatus.VERIFIED.value else ""


def valid_siret(siret: str) -> bool:
    """14 chiffres et clé de Luhn ; les établissements de La Poste (SIREN 356000000) suivent leur propre règle."""
    if len(siret) != 14 or not siret.isdigit():
        return False
    if siret.startswith("356000000"):
        return sum(int(d) for d in siret) % 5 == 0
    total = 0
    for index, char in enumerate(reversed(siret)):
        digit = int(char) * (2 if index % 2 else 1)
        total += digit - 9 if digit > 9 else digit
    return total % 10 == 0


def _split(value: str) -> list[str]:
    return [v for v in value.split("|") if v]


def _availability(saved: ProProfile | None) -> str:
    """La disponibilité en une phrase, composée à partir des choix de la personne."""
    if saved is None:
        return ""
    return availability.phrase(saved.available, saved.available_from, _split(saved.rhythms), _split(saved.terms))


def _town(city: str) -> str:
    """« Lyon, France » et « lyon » désignent la même ville."""
    return city.split(",")[0].strip().lower()


def _matches(role_name: str, my_roles: set[str]) -> bool:
    """Un rôle du projet est l'un des miens : « Montage » pour qui fait du montage, « Montage son » aussi."""
    name = role_name.strip().lower()
    return any(mine == name or mine in name or name in mine for mine in my_roles)


_JOINED = re.compile(r"^@(?P<handle>\S+) a rejoint l'équipe · (?P<role>.+)$")


def _system_text(text: str) -> str:
    """Un message de l'équipe écrit par Diniz, gardé en français, dans la langue de qui le lit."""
    if joined := _JOINED.match(text):
        return tr("@{handle} a rejoint l'équipe · {role}", handle=joined["handle"], role=joined["role"])
    return tr(text)

import asyncio
import hashlib
import json
import uuid
from collections.abc import Sequence
from datetime import UTC, datetime
from pathlib import PurePath

from sqlalchemy.ext.asyncio import AsyncSession

from app.core.config import Settings
from app.core.errors import ConflictError, ForbiddenError, NotFoundError
from app.core.i18n import tr
from app.modules.atelier.models import AccordShare, AccordSignature, ProjectVersion, VersionDeposit, VersionNote
from app.modules.atelier.repository import AtelierRepository
from app.modules.atelier.rights import RightsClient
from app.modules.atelier.schemas import (
    AccordIn,
    AccordOut,
    AIPolicyValue,
    CompareHow,
    CompareIn,
    CompareOut,
    DepositOut,
    NoteIn,
    NoteOut,
    PolicyIn,
    ProjectProtectionOut,
    ReadyWorkOut,
    ReadyWorksOut,
    Rubric,
    RubricOut,
    ShareOut,
    SignerOut,
    SignIn,
    VerifyOut,
    VersionIn,
    VersionOut,
    VersionsOut,
)
from app.modules.atelier.sheet import Sheet, SheetShare, SheetSigner, render_sheet
from app.modules.fingerprints.service import FingerprintService
from app.modules.identity.schemas import AccountOut
from app.modules.identity.service import IdentityService
from app.modules.media.service import MediaService
from app.modules.notifications.schemas import NotificationKind
from app.modules.notifications.service import NotificationService
from app.modules.projects.schemas import MyPlace, PersonOut, ProjectScope, ProjectTeam
from app.modules.projects.service import ProjectService


class AtelierService:
    """L'atelier d'un projet, réservé à son équipe (le porteur et les membres) : le fil des versions déposées, les notes
    à un instant précis, et la version validée par le porteur.

    Pour quiconque hors de l'équipe, l'atelier n'existe pas (404), comme la discussion d'équipe.
    """

    def __init__(
        self,
        atelier: AtelierRepository,
        projects: ProjectService,
        media: MediaService,
        identity: IdentityService,
        rights: RightsClient,
        fingerprints: FingerprintService,
        notifications: NotificationService,
    ) -> None:
        self._notifications = notifications
        self._atelier = atelier
        self._projects = projects
        self._media = media
        self._identity = identity
        self._rights = rights
        self._fingerprints = fingerprints

    @classmethod
    def for_session(cls, session: AsyncSession, settings: Settings) -> "AtelierService":
        return cls(
            AtelierRepository(session),
            ProjectService.for_session(session, settings),
            MediaService.for_session(session, settings),
            IdentityService.for_session(session),
            rights_client(settings),
            FingerprintService.for_session(session, settings),
            NotificationService.for_session(session),
        )

    async def ready(self, me: AccountOut) -> ReadyWorksOut:
        """Mes projets (j'en suis le porteur) dont la version validée n'est pas encore publiée."""
        works = []
        for project in await self._projects.projects(me, ProjectScope.MINE):
            if project.my_place is not MyPlace.OWNER or project.work_id:
                continue
            validated = await self._atelier.validated(project.id)
            version = await self._atelier.version(validated.version_id) if validated is not None else None
            team = await self._projects.team(project.id)
            if version is None or team is None:
                continue
            [out] = await self._outs(team, [version], parents={})
            works.append(
                ReadyWorkOut(project_id=project.id, title=project.title, cover_url=project.cover_url, version=out)
            )
        return ReadyWorksOut(works=works)

    # Versions

    async def versions(self, me: AccountOut, project_id: uuid.UUID) -> VersionsOut:
        team = await self._team(me, project_id)
        return await self._versions_out(team, me)

    async def deposit(self, me: AccountOut, project_id: uuid.UUID, data: VersionIn) -> VersionOut:
        """Une nouvelle version : le fichier déjà arrivé en entier, son nom, et la version qu'elle complète."""
        team = await self._writable(me, project_id)
        media = await self._media.upload_media(me.id, data.upload_id)
        if media is None:
            raise ConflictError(tr("Le fichier n'est pas encore arrivé en entier."))
        parent = await self._version_in(team, _uuid(data.parent_id)) if data.parent_id.strip() else None
        version = await self._atelier.add_version(
            ProjectVersion(
                project_id=team.project_id,
                number=await self._atelier.next_number(team.project_id),
                label=data.label.strip() or tr("Version"),
                author_id=me.id,
                media_id=media.id,
                sha256=await self._media.upload_fingerprint(me.id, data.upload_id),
                filename=PurePath(data.filename.strip()).name[:120],
                parent_id=parent.id if parent is not None else None,
            )
        )
        # Son empreinte part au registre tout de suite ; s'il ne répond pas, on réessaiera.
        await self._protect(team, version)
        await self._fingerprints.prepare(version.media_id)
        await self._notifications.project_event(
            [m for m in team.member_ids if m != me.id],
            NotificationKind.ATELIER_VERSION,
            me.id,
            team.project_id,
            team.title,
        )
        outs = await self._outs(team, [version], parents={parent.id: parent.number} if parent else {}, me=me)
        return outs[0]

    async def validate(self, me: AccountOut, project_id: uuid.UUID, version_id: uuid.UUID) -> VersionsOut:
        """Le porteur choisit la version qui sortira ; une autre déjà validée cède sa place."""
        team = await self._writable(me, project_id)
        if team.member_ids[0] != me.id:
            raise ForbiddenError(tr("Seul le porteur du projet valide une version."))
        version = await self._version_in(team, version_id)
        await self._atelier.validate(team.project_id, version.id, me.id)
        return await self._versions_out(team, me)

    # Notes

    async def notes(self, me: AccountOut, project_id: uuid.UUID, version_id: uuid.UUID) -> list[NoteOut]:
        team = await self._team(me, project_id)
        version = await self._version_in(team, version_id)
        return [await self._note_out(note, me, team) for note in await self._atelier.notes(version.id)]

    async def add_note(self, me: AccountOut, project_id: uuid.UUID, version_id: uuid.UUID, data: NoteIn) -> NoteOut:
        team = await self._writable(me, project_id)
        version = await self._version_in(team, version_id)
        text = data.text.strip()
        if not text:
            raise ConflictError(tr("Écris quelque chose avant d'envoyer la note."))
        length = (await self._media.get(version.media_id)).duration
        if length > 0 and data.at_ms > int(length * 1000) + 1000:
            raise ConflictError(tr("Cet instant est après la fin de la version."))
        note = await self._atelier.add_note(
            VersionNote(version_id=version.id, author_id=me.id, at_ms=data.at_ms, text=text)
        )
        return await self._note_out(note, me, team)

    async def delete_note(
        self, me: AccountOut, project_id: uuid.UUID, version_id: uuid.UUID, note_id: uuid.UUID
    ) -> None:
        team = await self._writable(me, project_id)
        version = await self._version_in(team, version_id)
        note = await self._atelier.note(note_id)
        if note is None or note.version_id != version.id:
            raise NotFoundError(tr("Cette note n'existe plus."))
        # Chacun retire ses notes ; le porteur fait le ménage dans tout son atelier.
        if note.author_id != me.id and team.member_ids[0] != me.id:
            raise ForbiddenError(tr("Seul son auteur ou le porteur du projet peut retirer une note."))
        await self._atelier.delete_note(note.id)

    # Protection : dépôt au registre KHIS Rights, politique IA, vérification d'un fichier

    async def protection(self, me: AccountOut, project_id: uuid.UUID) -> ProjectProtectionOut:
        team = await self._team(me, project_id)
        versions = await self._atelier.versions(team.project_id)
        # Ce qui n'a pas encore pu partir au registre repart maintenant (quelques versions à la fois).
        deposits = await self._atelier.deposits([v.id for v in versions])
        policy = await self._atelier.policy(team.project_id)
        late = [
            v
            for v in versions
            if v.id not in deposits or deposits[v.id].state != "registered" or deposits[v.id].policy_sent != policy
        ]
        for version in late[:RETRY_BATCH]:
            await self._protect(team, version)
        return await self._protection_out(team, me)

    async def set_policy(self, me: AccountOut, project_id: uuid.UUID, data: PolicyIn) -> ProjectProtectionOut:
        """Le porteur fixe ce qui est permis aux IA ; c'est déclaré au registre pour chaque version déjà déposée."""
        team = await self._writable(me, project_id)
        if team.member_ids[0] != me.id:
            raise ForbiddenError(tr("Seul le porteur du projet fixe ce qui est permis aux IA."))
        await self._atelier.set_policy(team.project_id, data.policy.value)
        for version in await self._atelier.versions(team.project_id):
            await self._protect(team, version)
        return await self._protection_out(team, me)

    async def verify(self, me: AccountOut, project_id: uuid.UUID, sha256: str) -> VerifyOut:
        """Un fichier comparé au fil des versions et au registre, par son empreinte (calculée sur l'appareil)."""
        team = await self._team(me, project_id)
        digest = sha256.lower()
        here = await self._atelier.versions_with(team.project_id, digest)
        deposits = await self._atelier.deposits([v.id for v in here])
        found = await self._rights.find(digest) if self._rights.enabled else None
        # Inscrit, c'est-à-dire inscrit pour une version de ce projet : une même empreinte déposée par quelqu'un
        # d'autre au registre ne dit rien de celui-ci.
        ours = {f"diniz:version:{v.id}" for v in here}
        registered = any(d.state == "registered" for d in deposits.values()) or any(e in ours for e in found or [])
        first = here[0] if here else None
        deposit = deposits.get(first.id) if first is not None else None
        return VerifyOut(
            sha256=digest,
            version_number=first.number if first is not None else 0,
            label=first.label if first is not None else "",
            registered=registered,
            registered_at=_iso(deposit.registered_at) if deposit is not None else "",
        )

    async def compare(self, me: AccountOut, project_id: uuid.UUID, data: CompareIn) -> CompareOut:
        """Un fichier suspect comparé au fil des versions : d'abord à l'octet près (son empreinte), puis par ce qu'on
        entend et ce qu'on voit (un extrait, un sample, une photo recadrée ou en collage…). Le fichier, envoyé pour
        l'occasion, est effacé du serveur juste après ; seul le résultat reste."""
        team = await self._writable(me, project_id)
        media = await self._media.upload_media(me.id, data.upload_id)
        if media is None:
            raise ConflictError(tr("Le fichier n'est pas encore arrivé en entier."))
        try:
            digest = await self._media.upload_fingerprint(me.id, data.upload_id)
            exact = await self._atelier.versions_with(team.project_id, digest)
            if exact:
                return await self._compared(exact[0], CompareHow.EXACT, 0, 0, 0, 0, "none")
            versions = await self._atelier.versions(team.project_id)
            path = await self._media.stored_path(media.id)
            match = await self._fingerprints.compare([v.media_id for v in versions], path, media.kind) if path else None
            version = next((v for v in versions if v.media_id == match.media_id), None) if match else None
            if match is None or version is None:
                return CompareOut(
                    how=CompareHow.NONE,
                    version_number=0,
                    label="",
                    score=0,
                    suspect_from=0,
                    suspect_to=0,
                    version_at=0,
                    variant="none",
                    registered=False,
                    registered_at="",
                )
            how = CompareHow.SOUND if match.kind.value == "sound" else CompareHow.IMAGE
            return await self._compared(
                version, how, match.score, match.suspect_from, match.suspect_to, match.work_at, match.variant.value
            )
        finally:
            await self._media.discard(media.id)

    async def _compared(
        self, version: ProjectVersion, how: CompareHow, score: int, start: float, end: float, at: float, variant: str
    ) -> CompareOut:
        deposit = (await self._atelier.deposits([version.id])).get(version.id)
        return CompareOut(
            how=how,
            version_number=version.number,
            label=version.label,
            score=score,
            suspect_from=start,
            suspect_to=end,
            version_at=at,
            variant=variant,
            registered=deposit is not None and deposit.state == "registered",
            registered_at=_iso(deposit.registered_at) if deposit is not None else "",
        )

    async def _protect(self, team: ProjectTeam, version: ProjectVersion) -> None:
        """Inscrit l'empreinte de la version au registre, puis y déclare la politique IA de l'équipe. Sans réponse du
        registre, la version attend : on réessaiera ; le dépôt de la version, lui, n'échoue jamais pour autant."""
        if not self._rights.enabled:
            return
        deposit = (await self._atelier.deposits([version.id])).get(version.id) or VersionDeposit(
            version_id=version.id, state="pending", attempts=0, policy_sent=""
        )
        policy = await self._atelier.policy(team.project_id)
        changed = False
        if deposit.state != "registered":
            media = await self._media.get(version.media_id)
            registered = await self._rights.register(
                title=f"{team.title} · v{version.number} · {version.label}",
                work_type=media.kind.value,
                sha256=version.sha256,
                filename=version.filename,
                external_id=f"diniz:version:{version.id}",
            )
            deposit.attempts = (deposit.attempts or 0) + 1
            changed = True
            if registered is not None:
                deposit.state, deposit.rights_work_id = "registered", registered.work_id
                deposit.registered_at = registered.registered_at
                checkpoint = await self._rights.checkpoint()
                if checkpoint is not None:
                    deposit.tree_size, deposit.root_hash = checkpoint.tree_size, checkpoint.root_hash
        declare = deposit.state == "registered" and deposit.policy_sent != policy
        if declare and await self._rights.declare(deposit.rights_work_id, policy):
            deposit.policy_sent = policy
            changed = True
        if changed:
            await self._atelier.save_deposit(deposit)

    async def _protection_out(self, team: ProjectTeam, me: AccountOut) -> ProjectProtectionOut:
        versions = await self._atelier.versions(team.project_id)
        deposits = await self._atelier.deposits([v.id for v in versions])
        outs = []
        for version in versions:
            deposit = deposits.get(version.id)
            outs.append(
                DepositOut(
                    version_id=version.id,
                    number=version.number,
                    label=version.label,
                    sha256=version.sha256,
                    state=deposit.state if deposit is not None else "pending",
                    registered_at=_iso(deposit.registered_at) if deposit is not None else "",
                    tree_size=deposit.tree_size if deposit is not None else 0,
                    root_hash=deposit.root_hash if deposit is not None else "",
                    rights_work_id=deposit.rights_work_id if deposit is not None else "",
                )
            )
        return ProjectProtectionOut(
            available=self._rights.enabled,
            policy=AIPolicyValue(await self._atelier.policy(team.project_id)),
            can_edit=team.member_ids[0] == me.id,
            deposits=outs,
        )

    # Accord de répartition

    async def accord(self, me: AccountOut, project_id: uuid.UUID) -> AccordOut:
        team = await self._team(me, project_id)
        return await self._accord_out(team, me)

    async def set_accord(self, me: AccountOut, project_id: uuid.UUID, data: AccordIn) -> AccordOut:
        """Le porteur fixe les parts ; si elles changent, c'est une nouvelle révision que chacun signe à nouveau."""
        team = await self._writable(me, project_id)
        if team.member_ids[0] != me.id:
            raise ForbiddenError(tr("Seul le porteur du projet modifie l'accord."))
        members = {
            account.handle: account.id for account in [await self._identity.get_account(m) for m in team.member_ids]
        }
        totals: dict[Rubric, int] = {}
        seen: set[tuple[Rubric, uuid.UUID]] = set()
        shares: list[AccordShare] = []
        for position, share in enumerate(data.shares):
            account_id = members.get(share.handle.strip().lstrip("@").lower())
            if account_id is None:
                raise ConflictError(tr("@{handle} ne fait pas partie de l'équipe.", handle=share.handle.lstrip("@")))
            if (share.rubric, account_id) in seen:
                raise ConflictError(tr("Une personne n'a qu'une part par rubrique."))
            seen.add((share.rubric, account_id))
            totals[share.rubric] = totals.get(share.rubric, 0) + share.percent
            shares.append(
                AccordShare(
                    project_id=team.project_id,
                    rubric=share.rubric.value,
                    account_id=account_id,
                    percent=share.percent,
                    position=position,
                )
            )
        if any(total != 100 for total in totals.values()):
            raise ConflictError(tr("Les parts de chaque rubrique doivent faire 100 %."))
        current = await self._atelier.shares(team.project_id)
        if _same_shares(current, shares) and await self._atelier.accord(team.project_id) is not None:
            return await self._accord_out(team, me)
        await self._atelier.replace_shares(team.project_id, shares)
        # Une révision nouvelle : chacun de ceux qui y ont une part est invité à la signer.
        await self._notifications.project_event(
            [s.account_id for s in shares if s.account_id != me.id],
            NotificationKind.ACCORD_TO_SIGN,
            me.id,
            team.project_id,
            team.title,
        )
        return await self._accord_out(team, me)

    async def sign_accord(self, me: AccountOut, project_id: uuid.UUID, data: SignIn) -> AccordOut:
        """Signer la révision lue, telle quelle : si l'accord a changé entre-temps, la signature est refusée."""
        team = await self._writable(me, project_id)
        accord = await self._atelier.accord(team.project_id)
        shares = await self._atelier.shares(team.project_id)
        if accord is None or not shares:
            raise NotFoundError(tr("Il n'y a pas encore d'accord à signer."))
        if me.id not in {s.account_id for s in shares}:
            raise ForbiddenError(tr("Seuls ceux qui ont une part signent l'accord."))
        if not _balanced(shares):
            raise ConflictError(tr("Les parts ne font plus 100 % : le porteur doit d'abord les compléter."))
        digest = await self._digest(team.project_id, accord.revision, shares)
        if data.revision != accord.revision or data.digest != digest:
            raise ConflictError(tr("L'accord vient de changer : relis-le avant de signer."))
        await self._atelier.sign(team.project_id, me.id, accord.revision, digest)
        return await self._accord_out(team, me)

    async def accord_sheet(self, me: AccountOut, project_id: uuid.UUID) -> tuple[bytes, str]:
        """La feuille de répartition en PDF, et le nom du fichier."""
        team = await self._team(me, project_id)
        out = await self._accord_out(team, me)
        if out.revision == 0:
            raise NotFoundError(tr("Il n'y a pas encore d'accord à signer."))
        sheet = Sheet(
            project=team.title,
            revision=out.revision,
            digest=out.digest,
            rubrics=[
                (r.rubric.value, [SheetShare(s.person.display_name, s.person.handle, s.percent) for s in r.shares])
                for r in out.rubrics
            ],
            signers=[SheetSigner(s.person.display_name, s.person.handle, s.signed_at) for s in out.signers],
            made_at=datetime.now(UTC),
        )
        pdf = await asyncio.to_thread(render_sheet, sheet)
        slug = "".join(c if c.isalnum() else "-" for c in team.title.lower()).strip("-")[:40] or "projet"
        return pdf, f"repartition-{slug}-r{out.revision}.pdf"

    async def _accord_out(self, team: ProjectTeam, me: AccountOut) -> AccordOut:
        accord = await self._atelier.accord(team.project_id)
        shares = await self._atelier.shares(team.project_id)
        if accord is None or not shares:
            return AccordOut(
                revision=0,
                rubrics=[],
                signers=[],
                complete=False,
                digest="",
                can_edit=team.member_ids[0] == me.id,
                i_must_sign=False,
                updated_at="",
            )
        people = {s.account_id: await self._person(s.account_id) for s in shares}
        rubrics = [
            RubricOut(
                rubric=rubric,
                shares=[ShareOut(person=people[s.account_id], percent=s.percent) for s in shares if s.rubric == rubric],
            )
            for rubric in Rubric
            if any(s.rubric == rubric for s in shares)
        ]
        signed = {
            s.account_id: s.signed_at
            for s in await self._atelier.signatures(team.project_id)
            if s.revision == accord.revision
        }
        # Le porteur d'abord, puis l'ordre de l'équipe.
        order = {member: index for index, member in enumerate(team.member_ids)}
        signer_ids = sorted({s.account_id for s in shares}, key=lambda a: order.get(a, len(order)))
        balanced = _balanced(shares)
        return AccordOut(
            revision=accord.revision,
            rubrics=rubrics,
            signers=[SignerOut(person=people[a], signed_at=_iso(signed.get(a))) for a in signer_ids],
            complete=balanced and all(a in signed for a in signer_ids),
            digest=await self._digest(team.project_id, accord.revision, shares),
            can_edit=team.member_ids[0] == me.id,
            i_must_sign=balanced and me.id in signer_ids and me.id not in signed,
            updated_at=_iso(accord.updated_at),
            balanced=balanced,
        )

    async def _digest(self, project_id: uuid.UUID, revision: int, shares: Sequence[AccordShare]) -> str:
        """L'empreinte du texte de l'accord : le projet, la révision et chaque part (rubrique, identifiant, %)."""
        handles = {s.account_id: (await self._identity.get_account(s.account_id)).handle for s in shares}
        text = json.dumps(
            {
                "project": str(project_id),
                "revision": revision,
                "shares": [[s.rubric, handles[s.account_id], s.percent] for s in _ordered(shares)],
            },
            ensure_ascii=False,
            separators=(",", ":"),
        )
        return hashlib.sha256(text.encode()).hexdigest()

    async def accord_of_work(self, content_id: uuid.UUID) -> dict[str, dict[uuid.UUID, int]] | None:
        """L'accord complet du projet d'où vient cette œuvre (chaque rubrique à 100 %, signé de tous dans sa révision
        en cours) : les parts par rubrique. Aucun projet, ou un accord incomplet : None. Lu par les licences."""
        project_id = await self._projects.project_of_work(content_id)
        if project_id is None:
            return None
        accord = await self._atelier.accord(project_id)
        shares = await self._atelier.shares(project_id)
        if accord is None or not shares or not _balanced(shares):
            return None
        signed = {s.account_id for s in await self._atelier.signatures(project_id) if s.revision == accord.revision}
        if any(s.account_id not in signed for s in shares):
            return None
        rubrics: dict[str, dict[uuid.UUID, int]] = {}
        for share in shares:
            rubrics.setdefault(share.rubric, {})[share.account_id] = share.percent
        return rubrics

    async def hand_over(self, account_id: uuid.UUID, heir_id: uuid.UUID) -> None:
        """Fin d'un compte : ses signatures d'accord passent au compte technique « Compte supprimé » (ses parts y
        passent ensuite, avec les autres colonnes en KEEP, par app/core/references.py). Ne valide pas la session.

        Une signature est unique par projet et par compte : deux comptes effacés du même accord se rencontrent sur le
        compte technique. Toutes les signatures gardées sont celles de la révision en cours (une révision nouvelle
        les efface), donc la règle qui garde l'accord juste est un « et » : le compte technique a signé si chacun des
        comptes effacés qui y ont une part avait signé. Ainsi « complet » reste exactement ce qu'il était, et une part
        sans signature ne devient jamais signée. Une signature sans part (ce compte n'a plus de part) ne compte pas.
        """
        for project_id in await self._atelier.accord_projects_of(account_id):
            mine = await self._atelier.take_signature(project_id, account_id)
            heirs = await self._atelier.take_signature(project_id, heir_id)
            my_share = await self._atelier.has_share(project_id, account_id)
            heir_share = await self._atelier.has_share(project_id, heir_id)
            if my_share and heir_share:
                kept = [mine, heirs] if mine is not None and heirs is not None else []
            elif my_share:
                kept = [mine] if mine is not None else []
            elif heir_share:
                kept = [heirs] if heirs is not None else []
            else:
                kept = [s for s in (heirs, mine) if s is not None][:1]
            if kept:
                # La date de la dernière signature : celle où la part du compte technique est devenue signée.
                last = max(kept, key=lambda s: _iso(s.signed_at))
                await self._atelier.put_signature(
                    AccordSignature(
                        project_id=project_id,
                        account_id=heir_id,
                        revision=last.revision,
                        digest=last.digest,
                        signed_at=last.signed_at,
                    )
                )

    # Équipe et projet

    async def withdraw_version(self, me: AccountOut, project_id: uuid.UUID, version_id: uuid.UUID) -> VersionsOut:
        """Son auteur ou le porteur retire une version du fil (un mauvais fichier). Elle garde son numéro et reste
        inscrite au registre : la preuve de son dépôt ne s'efface pas."""
        team = await self._writable(me, project_id)
        version = await self._version_in(team, version_id)
        if me.id not in (version.author_id, team.member_ids[0]):
            raise ForbiddenError(tr("Seul son auteur ou le porteur du projet retire une version."))
        await self._atelier.withdraw(version)
        return await self._versions_out(team, me)

    async def leave(self, me: AccountOut, project_id: uuid.UUID) -> None:
        """Un membre quitte l'équipe. Le porteur, lui, ferme ou supprime son projet."""
        team = await self._team(me, project_id)
        if team.member_ids[0] == me.id:
            raise ForbiddenError(tr("Tu portes ce projet : ferme-le ou supprime-le plutôt."))
        await self._release(team, me.id)

    async def remove_member(self, me: AccountOut, project_id: uuid.UUID, handle: str) -> None:
        """Le porteur retire quelqu'un de son équipe (il ne répond plus, il a changé de projet…)."""
        team = await self._writable(me, project_id)
        if team.member_ids[0] != me.id:
            raise ForbiddenError(tr("Seul le porteur du projet retire quelqu'un de l'équipe."))
        wanted = handle.strip().lstrip("@").lower()
        members = [await self._identity.get_account(m) for m in team.member_ids[1:]]
        person = next((m for m in members if m.handle == wanted), None)
        if person is None:
            raise NotFoundError(tr("@{handle} ne fait pas partie de l'équipe.", handle=wanted))
        await self._release(team, person.id)

    async def _release(self, team: ProjectTeam, account_id: uuid.UUID) -> None:
        """Hors de l'équipe : ses rôles sont libres, et ses parts quittent l'accord. C'est une révision nouvelle, que
        le porteur complète (les rubriques ne font plus 100 %) avant que chacun signe à nouveau. Ses versions et ses
        notes restent au fil : c'est l'histoire du projet."""
        await self._projects.release_member(team.project_id, account_id)
        shares = await self._atelier.shares(team.project_id)
        if any(s.account_id == account_id for s in shares):
            kept = [
                AccordShare(
                    project_id=s.project_id, rubric=s.rubric, account_id=s.account_id, percent=s.percent, position=i
                )
                for i, s in enumerate(s for s in shares if s.account_id != account_id)
            ]
            await self._atelier.replace_shares(team.project_id, kept)

    async def delete_project(self, me: AccountOut, project_id: uuid.UUID) -> None:
        """Supprimer un projet : seulement sans version au fil ni signature d'accord, pour ne jamais effacer une
        preuve (sinon, on le ferme)."""
        team = await self._writable(me, project_id)
        if team.member_ids[0] != me.id:
            raise ForbiddenError(tr("Seul le porteur du projet le supprime."))
        if await self._atelier.versions(team.project_id) or await self._atelier.signed_anything(team.project_id):
            raise ConflictError(
                tr("Ce projet a des versions ou un accord signé : ferme-le plutôt, la preuve ne s'efface pas.")
            )
        await self._projects.delete(me, team.project_id)

    async def _team(self, me: AccountOut, project_id: uuid.UUID) -> ProjectTeam:
        """Le projet, si j'en fais partie ; sinon il n'existe pas pour moi."""
        team = await self._projects.team(project_id)
        if team is None or me.id not in team.member_ids:
            raise NotFoundError(tr("Ce projet n'existe pas."))
        return team

    async def _writable(self, me: AccountOut, project_id: uuid.UUID) -> ProjectTeam:
        """Le projet, pour y écrire (version, note, accord, signature…) : abonné à Collab, ou invité offert de ce
        projet. Après la fin de l'abonnement, l'atelier se lit (accords et preuves restent téléchargeables)."""
        team = await self._team(me, project_id)
        await self._projects.require_write(me.id, team.project_id)
        return team

    async def _version_in(self, team: ProjectTeam, version_id: uuid.UUID) -> ProjectVersion:
        version = await self._atelier.version(version_id)
        if version is None or version.project_id != team.project_id:
            raise NotFoundError(tr("Cette version n'existe pas."))
        return version

    # Réponses

    async def _versions_out(self, team: ProjectTeam, me: AccountOut) -> VersionsOut:
        versions = await self._atelier.versions(team.project_id)
        # Une version peut compléter une version retirée du fil : son numéro reste lisible.
        numbers = {v.id: v.number for v in await self._atelier.versions(team.project_id, withdrawn=True)}
        return VersionsOut(
            versions=await self._outs(team, versions, parents=numbers, me=me),
            can_validate=team.member_ids[0] == me.id,
        )

    async def _outs(
        self,
        team: ProjectTeam,
        versions: Sequence[ProjectVersion],
        parents: dict[uuid.UUID, int],
        me: AccountOut | None = None,
    ) -> list[VersionOut]:
        counts = await self._atelier.note_counts([v.id for v in versions])
        validated = await self._atelier.validated(team.project_id)
        people: dict[uuid.UUID, PersonOut] = {}
        outs = []
        for version in versions:
            if version.author_id not in people:
                people[version.author_id] = await self._person(version.author_id)
            outs.append(
                VersionOut(
                    id=version.id,
                    number=version.number,
                    label=version.label,
                    author=people[version.author_id],
                    media=await self._media.get(version.media_id),
                    sha256=version.sha256,
                    filename=version.filename,
                    parent_id=str(version.parent_id) if version.parent_id else "",
                    parent_number=parents.get(version.parent_id, 0) if version.parent_id else 0,
                    notes_count=counts.get(version.id, 0),
                    validated=validated is not None and validated.version_id == version.id,
                    can_withdraw=me is not None and me.id in (version.author_id, team.member_ids[0]),
                    created_at=version.created_at,
                )
            )
        return outs

    async def _note_out(self, note: VersionNote, me: AccountOut, team: ProjectTeam) -> NoteOut:
        return NoteOut(
            id=note.id,
            author=await self._person(note.author_id),
            at_ms=note.at_ms,
            text=note.text,
            mine=note.author_id == me.id,
            can_remove=note.author_id == me.id or team.member_ids[0] == me.id,
            created_at=note.created_at,
        )

    async def _person(self, account_id: uuid.UUID) -> PersonOut:
        """Auteur d'une version ou d'un retour, part de l'accord : absent, « Compte supprimé », sans identifiant."""
        account = await self._identity.visible(account_id)
        return PersonOut(handle=account.handle, display_name=account.display_name, avatar_url=account.avatar_url)


# Les versions qui n'ont pas encore pu partir au registre repartent par petits paquets, à chaque lecture.
RETRY_BATCH = 5


def rights_client(settings: Settings) -> RightsClient:
    """Le registre KHIS Rights réglé dans backend/.env (vide : rien n'est déposé)."""
    return RightsClient(
        settings.rights_url, settings.rights_organization_id, settings.rights_api_key.get_secret_value()
    )


def _ordered(shares: Sequence[AccordShare]) -> list[AccordShare]:
    """Les parts dans l'ordre des rubriques, puis dans l'ordre où le porteur les a posées."""
    rank = {rubric.value: index for index, rubric in enumerate(Rubric)}
    return sorted(shares, key=lambda s: (rank.get(s.rubric, len(rank)), s.position))


def _balanced(shares: Sequence[AccordShare]) -> bool:
    """Chaque rubrique de l'accord fait 100 %."""
    totals: dict[str, int] = {}
    for share in shares:
        totals[share.rubric] = totals.get(share.rubric, 0) + share.percent
    return all(total == 100 for total in totals.values())


def _same_shares(current: Sequence[AccordShare], proposed: Sequence[AccordShare]) -> bool:
    def key(s: AccordShare) -> tuple[str, uuid.UUID, int]:
        return (s.rubric, s.account_id, s.percent)

    return [key(s) for s in _ordered(current)] == [key(s) for s in _ordered(proposed)]


def _iso(moment: datetime | None) -> str:
    """Une date en ISO 8601 (UTC) ; vide si elle n'existe pas."""
    if moment is None:
        return ""
    return (moment if moment.tzinfo else moment.replace(tzinfo=UTC)).isoformat()


def _uuid(raw: str) -> uuid.UUID:
    try:
        return uuid.UUID(raw.strip())
    except ValueError:
        raise NotFoundError(tr("Cette version n'existe pas.")) from None

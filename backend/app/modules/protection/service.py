import asyncio
import hashlib
import uuid
from collections.abc import Sequence
from datetime import datetime
from pathlib import Path

from sqlalchemy.ext.asyncio import AsyncSession

from app.core.config import Settings
from app.core.errors import NotFoundError
from app.modules.atelier.rights import RightsClient
from app.modules.atelier.service import rights_client
from app.modules.content.schemas import ContentOut
from app.modules.content.service import ContentService
from app.modules.identity.schemas import AccountOut
from app.modules.identity.service import IdentityService
from app.modules.media.service import MediaService
from app.modules.protection.models import ProtectedMedia
from app.modules.protection.repository import ProtectionRepository
from app.modules.protection.schemas import (
    FileCheckOut,
    ProtectedFileOut,
    ProtectedWorkOut,
    ProtectedWorksOut,
    ProtectionOut,
    RegistryRecordOut,
)

ALL_WORKS = 100_000
# Inscriptions tentées tout de suite par « Protéger aussi mes œuvres déjà en ligne » ; le reste part au fil du
# travailleur de publication.
BACKFILL_NOW = 40


class ProtectionService:
    """Protection des œuvres : chaque publication est inscrite dans KHIS Rights dès qu'elle paraît (réglage du compte,
    activé par défaut). Seuls partent l'empreinte de chaque fichier publié, le titre et la date ; l'œuvre reste sur
    Diniz. Les œuvres d'un projet Collab sont toujours protégées, quel que soit le réglage.

    Le registre est un élément de preuve, pas un dépôt légal. Sans réponse de sa part, rien n'échoue : l'inscription
    attend et le travailleur réessaie.
    """

    def __init__(
        self,
        protection: ProtectionRepository,
        contents: ContentService,
        media: MediaService,
        identity: IdentityService,
        rights: RightsClient,
    ) -> None:
        self._protection = protection
        self._contents = contents
        self._media = media
        self._identity = identity
        self._rights = rights

    @classmethod
    def for_session(cls, session: AsyncSession, settings: Settings) -> "ProtectionService":
        return cls(
            ProtectionRepository(session),
            ContentService.for_session(session, settings),
            MediaService.for_session(session, settings),
            IdentityService.for_session(session),
            rights_client(settings),
        )

    # ─── Le réglage ───

    async def overview(self, me: AccountOut) -> ProtectionOut:
        counts = await self._protection.counts(me.id)
        recorded = await self._protection.recorded_contents(me.id)
        mine = await self._contents.briefs_by_creators([me.id], ALL_WORKS)
        return ProtectionOut(
            available=self._rights.enabled,
            enabled=await self._protection.enabled(me.id),
            registered=counts["registered"],
            pending=counts["pending"],
            unprotected=sum(1 for work in mine if work.id not in recorded),
        )

    async def set_enabled(self, me: AccountOut, enabled: bool) -> ProtectionOut:
        await self._protection.set_enabled(me.id, enabled)
        return await self.overview(me)

    # ─── Protéger ───

    async def published(self, author_id: uuid.UUID, content_id: uuid.UUID, *, always: bool = False) -> None:
        """Une œuvre vient de paraître : inscrite si le réglage de son auteur le veut (toujours pour un projet)."""
        if always or await self._protection.enabled(author_id):
            await self._record(author_id, content_id)

    async def backfill(self, me: AccountOut) -> ProtectionOut:
        """« Protéger aussi mes œuvres déjà en ligne » : chacune est inscrite, avec la date d'aujourd'hui."""
        recorded = await self._protection.recorded_contents(me.id)
        waiting = [work.id for work in await self._contents.briefs_by_creators([me.id], ALL_WORKS)]
        for index, content_id in enumerate(c for c in waiting if c not in recorded):
            await self._record(me.id, content_id, register=index < BACKFILL_NOW)
        return await self.overview(me)

    async def retry(self, limit: int = 20) -> int:
        """Le travailleur : les fichiers en attente partent au registre. Rend le nombre inscrit."""
        if not self._rights.enabled:
            return 0
        rows = await self._protection.pending(limit)
        done = 0
        for row in rows:
            done += await self._register(row)
        if rows:
            await self._protection.save()
        return done

    async def _record(self, author_id: uuid.UUID, content_id: uuid.UUID, *, register: bool = True) -> None:
        if await self._protection.of_content(content_id):
            return
        try:
            work = await self._contents.get(content_id)
        except NotFoundError:
            return  # masquée ou retirée entre-temps : rien à protéger
        rows = []
        for position, media in enumerate(work.gallery or [work.media]):
            digest = await self._fingerprint(media.id)
            if digest:
                rows.append(
                    ProtectedMedia(
                        content_id=content_id,
                        account_id=author_id,
                        media_id=media.id,
                        position=position,
                        sha256=digest,
                        title=_title(work, position),
                        kind=media.kind.value,
                    )
                )
        if not rows:
            return
        await self._protection.add(rows)
        if register and self._rights.enabled:
            for row in rows:
                await self._register(row)
            await self._protection.save()

    async def _register(self, row: ProtectedMedia) -> int:
        registered = await self._rights.register(
            title=row.title,
            work_type=row.kind,
            sha256=row.sha256,
            filename="",
            external_id=f"diniz:content:{row.content_id}:{row.position}",
        )
        row.attempts = (row.attempts or 0) + 1
        if registered is None:
            return 0
        row.state, row.rights_work_id, row.registered_at = "registered", registered.work_id, registered.registered_at
        checkpoint = await self._rights.checkpoint()
        if checkpoint is not None:
            row.tree_size, row.root_hash = checkpoint.tree_size, checkpoint.root_hash
        return 1

    async def _fingerprint(self, media_id: uuid.UUID) -> str:
        path = await self._media.stored_path(media_id)
        if path is None:
            return ""
        return await asyncio.to_thread(_sha256, path)

    # ─── Les licences vendues (module licences) ───

    @property
    def registry_available(self) -> bool:
        return self._rights.enabled

    async def register_licence(self, number: str, title: str, work_type: str, sha256: str) -> RegistryRecordOut | None:
        """Inscrit une licence vendue au registre : son numéro, l'œuvre et l'empreinte du fichier remis. Sans réponse
        du registre (ou sans registre réglé) : None, l'appelant réessaiera."""
        if not self._rights.enabled:
            return None
        registered = await self._rights.register(
            title=f"Licence {number} · {title}",
            work_type=work_type,
            sha256=sha256,
            filename="",
            external_id=f"diniz:licence:{number}",
        )
        if registered is None:
            return None
        checkpoint = await self._rights.checkpoint()
        return RegistryRecordOut(
            rights_work_id=registered.work_id,
            registered_at=registered.registered_at,
            tree_size=checkpoint.tree_size if checkpoint else 0,
            root_hash=checkpoint.root_hash if checkpoint else "",
        )

    # ─── Lire ───

    async def works(self, me: AccountOut) -> ProtectedWorksOut:
        """Mes œuvres protégées, la dernière d'abord."""
        grouped: dict[uuid.UUID, list[ProtectedMedia]] = {}
        for row in await self._protection.of_account(me.id):
            grouped.setdefault(row.content_id, []).append(row)
        return ProtectedWorksOut(works=[_work_out(content_id, rows) for content_id, rows in grouped.items()])

    async def work(self, me: AccountOut, content_id: uuid.UUID) -> ProtectedWorkOut:
        """La protection d'une de mes œuvres (la feuille « Ton œuvre est en ligne. »)."""
        rows = [r for r in await self._protection.of_content(content_id) if r.account_id == me.id]
        if rows:
            return _work_out(content_id, rows)
        try:
            work = await self._contents.get(content_id)
        except NotFoundError:
            raise NotFoundError("Cette œuvre n'existe pas.") from None
        if work.creator_id != me.id:
            raise NotFoundError("Cette œuvre n'existe pas.")
        return ProtectedWorkOut(
            content_id=content_id,
            title=_heading(work),
            state="off",
            registered_at="",
            tree_size=0,
            root_hash="",
            files=[],
        )

    async def check(self, me: AccountOut, sha256: str) -> FileCheckOut:
        """Vérifier un fichier : à qui il appartient, et depuis quand il est inscrit."""
        digest = sha256.lower()
        rows = await self._protection.with_digest(digest)
        registered = [r for r in rows if r.state == "registered"]
        first = (registered or rows or [None])[0]
        found = await self._rights.find(digest) if self._rights.enabled and not registered else None
        out = FileCheckOut(
            sha256=digest,
            registered=bool(registered) or bool(found),
            registered_at=_iso(registered[0].registered_at) if registered else "",
            mine=first is not None and first.account_id == me.id,
            content_id="",
            title="",
            creator_handle="",
            creator_name="",
        )
        if first is None:
            return out
        try:
            work = await self._contents.get(first.content_id)
        except NotFoundError:
            return out
        # Une participation à un duel reste anonyme : on ne dit pas de qui elle est (sauf à son auteur).
        if work.battle_id and work.creator_id != me.id:
            return out
        creator = await self._identity.present(work.creator_id)
        if creator is None:
            return out  # l'œuvre d'un compte absent : on dit qu'elle est inscrite, pas de qui elle est
        return out.model_copy(
            update={
                "content_id": str(work.id),
                "title": _heading(work),
                "creator_handle": creator.handle,
                "creator_name": creator.display_name,
            }
        )


def _sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as file:
        for block in iter(lambda: file.read(1 << 20), b""):
            digest.update(block)
    return digest.hexdigest()


def _heading(work: ContentOut) -> str:
    """La première ligne du texte de l'œuvre."""
    return (work.title.strip().splitlines() or [""])[0][:180] or "Sans titre"


def _title(work: ContentOut, position: int) -> str:
    """Le titre inscrit au registre : la première ligne, et « 2/3 » pour un fichier d'un carrousel."""
    count = len(work.gallery) or 1
    return f"{_heading(work)} · {position + 1}/{count}" if count > 1 else _heading(work)


def _work_out(content_id: uuid.UUID, rows: Sequence[ProtectedMedia]) -> ProtectedWorkOut:
    done = all(r.state == "registered" for r in rows)
    first = rows[0]
    return ProtectedWorkOut(
        content_id=content_id,
        title=first.title.rsplit(" · ", 1)[0] if len(rows) > 1 else first.title,
        state="registered" if done else "pending",
        registered_at=_iso(max((r.registered_at for r in rows if r.registered_at), default=None)) if done else "",
        tree_size=max(r.tree_size for r in rows) if done else 0,
        root_hash=max(rows, key=lambda r: r.tree_size).root_hash if done else "",
        files=[ProtectedFileOut(position=r.position, kind=r.kind, sha256=r.sha256, state=r.state) for r in rows],  # type: ignore[arg-type]
    )


def _iso(moment: datetime | None) -> str:
    return moment.isoformat() if moment is not None else ""

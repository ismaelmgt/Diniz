import csv
import io
import json
import tempfile
import uuid
import zipfile
from pathlib import Path

from sqlalchemy.ext.asyncio import AsyncSession

from app.core.config import Settings
from app.core.errors import ConflictError, NotFoundError
from app.core.references import HandOverConflictError, forget, hand_over, remove_account
from app.core.usage import usage_book
from app.modules.account.schemas import DeletionIn, DeletionOut
from app.modules.atelier.service import AtelierService
from app.modules.aura.schemas import GiftRecord
from app.modules.aura.service import AuraService
from app.modules.battles.service import BattleService
from app.modules.content.service import ContentService
from app.modules.feed.service import FeedService
from app.modules.follows.service import FollowService
from app.modules.genesis.service import GenesisService
from app.modules.identity.schemas import AccountOut
from app.modules.identity.service import IdentityService
from app.modules.media.service import MediaService
from app.modules.messages.service import MessageService
from app.modules.reports.service import ReportService
from app.modules.works.service import WorkService

# Le compteur des effacements du jour (fichier d'usage du serveur, à côté des médias).
ERASURES = "effacements"

ALL_WORKS = 100_000


class AccountService:
    """Le compte dans son ensemble : archive de ses données et suppression, au-dessus des autres modules."""

    def __init__(
        self,
        identity: IdentityService,
        contents: ContentService,
        media: MediaService,
        aura: AuraService,
        follows: FollowService,
        works: WorkService,
        feed: FeedService | None = None,
        messages: MessageService | None = None,
        session: AsyncSession | None = None,
        battles: BattleService | None = None,
        reports: ReportService | None = None,
        atelier: AtelierService | None = None,
        settings: Settings | None = None,
        geneses: GenesisService | None = None,
    ) -> None:
        self._settings = settings
        self._geneses = geneses
        self._battles = battles
        self._reports = reports
        self._atelier = atelier
        self._identity = identity
        self._contents = contents
        self._media = media
        self._aura = aura
        self._feed = feed
        self._follows = follows
        self._works = works
        self._messages = messages
        self._session = session

    @classmethod
    def for_session(cls, session: AsyncSession, settings: Settings) -> "AccountService":
        return cls(
            IdentityService.for_session(session),
            ContentService.for_session(session, settings),
            MediaService.for_session(session, settings),
            AuraService.for_session(session, settings),
            FollowService.for_session(session),
            WorkService.for_session(session, settings),
            FeedService.for_session(session, settings),
            MessageService.for_session(session, settings),
            session,
            BattleService.for_session(session, settings),
            ReportService.for_session(session, settings),
            AtelierService.for_session(session, settings),
            settings,
            GenesisService.for_session(session, settings),
        )

    async def archive(self, me: AccountOut) -> Path:
        """Un zip de tout ce que le compte a créé : œuvres d'origine, textes, crédits, auras reçues et données."""
        handle: dict[uuid.UUID, str] = {}
        works = await self._contents.by_creator(me.id, ALL_WORKS)
        auras = await self._aura.summaries([w.id for w in works])
        file = tempfile.NamedTemporaryFile(prefix="diniz-archive-", suffix=".zip", delete=False)  # noqa: SIM115
        with zipfile.ZipFile(file, "w", zipfile.ZIP_DEFLATED) as archive:
            profile = {
                "identifiant": me.handle,
                "nom": me.display_name,
                "prive": me.is_private,
                "cree_le": me.created_at.isoformat(),
                "oeuvres": len(works),
            }
            archive.writestr("profil.json", json.dumps(profile, ensure_ascii=False, indent=2))
            for work in works:
                day = work.original_date or work.created_at.date().isoformat()
                folder = f"oeuvres/{day}-{work.id.hex[:8]}"
                aura = auras.get(work.id)
                info = {
                    "salon": work.domain or "libre",
                    "publiee_le": work.created_at.isoformat(),
                    "date_d_origine": work.original_date,
                    "importee_de": work.imported_from,
                    "credits": [
                        {"identifiant": c.handle, "nom": c.display_name, "role": c.role}
                        for c in await self._contents.credits_for_export(work.id)
                    ],
                    "aura_plus": aura.plus if aura else 0,
                    "aura_moins": aura.minus if aura else 0,
                }
                archive.writestr(f"{folder}/texte.txt", work.title)
                archive.writestr(f"{folder}/infos.json", json.dumps(info, ensure_ascii=False, indent=2))
                for index, media in enumerate(work.gallery, start=1):
                    original = await self._media.original_file(media.id)
                    if original is not None:
                        archive.write(original[0], f"{folder}/{index:02d}{original[1]}")
            received = await self._aura.gifts_received(me.id)
            given = await self._aura.gifts_given(me.id)
            archive.writestr("auras_recues.csv", await self._gifts_csv(received, "giver", handle))
            archive.writestr("auras_donnees.csv", await self._gifts_csv(given, "creator", handle))
            if self._messages is not None:
                written = await self._messages.written(me)
                archive.writestr("messages.json", json.dumps(written, ensure_ascii=False, indent=2))
        file.close()
        return Path(file.name)

    async def request_deletion(self, me: AccountOut, data: DeletionIn) -> DeletionOut:
        await self.purge()
        erased_at = await self._identity.request_deletion(me.id, data.handle)
        return DeletionOut(erased_at=erased_at)

    async def purge(self) -> None:
        """Efface les comptes dont le délai de 30 jours est passé, puis fait quitter la base à leur ligne.

        Deux temps. L'effacement, d'abord, au bout des 30 jours : ses œuvres, ses liens, son nom et son identifiant
        partent (la ligne reste, anonyme). Puis la fin : ce qu'il laisse aux autres (colonnes KEEP de
        app/core/references.py) passe au compte technique « Compte supprimé », et sa ligne part.

        La fin attend que plus rien d'en cours ne le retienne : une œuvre qui concourt encore (battle ou appel en
        cours), un duel qu'il joue encore, un signalement encore dans la file de l'équipe. Sinon le compte technique
        prendrait sa place dans un calcul encore ouvert (un niveau, un podium, la file de modération) et y mêlerait
        plusieurs comptes. Le compte reste alors effacé, anonyme, et la purge suivante (au démarrage du serveur, à
        chaque suppression demandée) réessaie. Les anciens comptes effacés, d'avant cette règle, sont repris de même.
        """
        # Garde-fou : pas plus de `erasures_per_day` effacements par jour (UTC). Les suivants attendent le lendemain,
        # toujours cachés et déconnectés : une erreur de masse se voit et se rattrape avant que tout parte.
        book = usage_book(self._settings) if self._settings is not None else None
        allowed = self._settings.erasures_per_day if self._settings is not None else 0
        for account_id in await self._identity.due_for_erasure():
            if book is not None and book.today(ERASURES) >= allowed:
                break
            await self._erase(account_id)
            if book is not None:
                book.add(ERASURES, 1)
        for account_id in await self._identity.erased_ids():
            await self._remove(account_id)

    async def _erase(self, account_id: uuid.UUID) -> None:
        owner = await self._identity.get_account(account_id)
        for work in await self._contents.by_creator(account_id, ALL_WORKS):
            try:
                await self._works.delete(owner, work.id)
            except ConflictError:
                continue
        await self._follows.forget(account_id)
        if self._geneses is not None:
            # Ses stories qui ne racontent aucune œuvre publiée : leurs fichiers partent aussi (ils sont publics).
            await self._geneses.forget_owner(account_id)
        if self._messages is not None:
            await self._messages.forget(account_id)  # ses messages, ses réactions, sa place dans les conversations
        if self._feed is not None:
            await self._feed.forget(account_id)  # le journal des fils et les « pas pour moi »
        await self._identity.erase(account_id)
        if self._session is not None:
            # Tout ce qui le désignait encore suit la règle de app/core/references.py.
            await forget(self._session, "account", account_id)
            await self._session.commit()

    async def _remove(self, account_id: uuid.UUID) -> None:
        """Un compte effacé quitte la base, si plus rien d'en cours ne le retient."""
        if self._session is None:
            return
        owner = await self._identity.get_account(account_id)
        # Ses œuvres qui restaient (en battle ou en appel jusqu'ici, suites de l'infini) : elles partent maintenant
        # que l'événement est fini. Une œuvre retirée par la modération reste, trace d'une décision.
        held = False
        for work_id in await self._contents.ids_by_creator(account_id):
            try:
                await self._works.delete(owner, work_id)
            except ConflictError:
                held = True
            except NotFoundError:
                continue
        if held or (self._battles is not None and await self._battles.holds(account_id)):
            return
        if self._reports is not None and await self._reports.has_open(account_id):
            return
        heir = await self._identity.erased_account_id()
        if self._atelier is not None:
            await self._atelier.hand_over(account_id, heir)
        await forget(self._session, "account", account_id)
        try:
            await hand_over(self._session, account_id, heir)
        except HandOverConflictError:
            await self._session.rollback()  # rien n'a changé : le compte reste effacé, la purge suivante réessaie
            return
        await remove_account(self._session, account_id)
        await self._session.commit()

    async def _gifts_csv(self, gifts: list[GiftRecord], who: str, cache: dict[uuid.UUID, str]) -> str:
        out = io.StringIO()
        out.write("﻿")
        writer = csv.writer(out, delimiter=";")
        writer.writerow(["date", "donateur" if who == "giver" else "createur", "oeuvre", "points", "aura"])
        for gift in gifts:
            other = gift.giver_id if who == "giver" else gift.creator_id
            if other not in cache:
                cache[other] = "@" + (await self._identity.get_account(other)).handle
            row = [gift.given_at.isoformat(), cache[other], gift.content_id, gift.points, round(gift.aura, 2)]
            writer.writerow(row)
        return out.getvalue()

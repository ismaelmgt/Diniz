"""Les brouillons et leur publication : le serveur est seul juge des règles.

brouillon ──Publier──▶ en publication ──médias rendus──▶ publié
    │                        └──un rendu échoue──▶ échec ──Réessayer──▶ en publication
    └──Programmer──▶ programmé ──à l'heure dite──▶ en publication
                         └──Annuler──▶ brouillon
"""

import hashlib
import json
import tempfile
import uuid
from datetime import UTC, datetime, timedelta
from pathlib import Path

from sqlalchemy.ext.asyncio import AsyncSession

from app.core.config import Settings
from app.core.errors import ConflictError, DomainError, NotFoundError
from app.core.i18n import tr
from app.modules.battles.service import BattleService
from app.modules.content.schemas import ContentCreate, CreditIn, PageIn, ReplyCreate
from app.modules.content.service import ContentService
from app.modules.drafts.models import Draft, DraftMedia
from app.modules.drafts.repository import DraftRepository
from app.modules.drafts.schemas import DraftIn, DraftMediaOut, DraftOut, DraftSoundOut
from app.modules.echo.service import EchoService
from app.modules.identity.schemas import AccountOut
from app.modules.identity.service import IdentityService
from app.modules.media.schemas import MediaEdit, MediaKind, MediaOut, Montage
from app.modules.media.service import MediaService
from app.modules.music.schemas import PHOTO_PASSAGE_SECONDS, SOUND_MIX_MAX_SECONDS
from app.modules.music.service import MusicService
from app.modules.projects.service import ProjectService
from app.modules.protection.service import ProtectionService
from app.modules.screening.gate import Gate
from app.modules.screening.service import ScreeningService
from app.modules.sounds.service import SoundService

SCHEDULE_MIN = timedelta(minutes=5)
SCHEDULE_MAX = timedelta(days=30)
# Un brouillon sans modification depuis 30 jours est effacé, avec ses médias jamais publiés.
DRAFT_TTL = timedelta(days=30)
EDITABLE = ("brouillon", "programme", "echec")
LISTED = ("brouillon", "programme", "en_publication", "echec")

# Les publications en cours de fabrication dans ce processus : une seule fois chacune.
_IN_FLIGHT: set[uuid.UUID] = set()
# L'examen automatique ne répondait pas : la publication attend jusqu'à cette heure-là avant de réessayer.
_WAITING: dict[uuid.UUID, datetime] = {}
# Les textes d'une publication déjà passés à l'examen (leur empreinte) : on ne les renvoie pas avant la mise en ligne.
_TEXTS_PASSED: dict[uuid.UUID, str] = {}
SCREENING_RETRY = timedelta(minutes=1)


class DraftRuleError(DomainError):
    """Une règle de publication n'est pas respectée : le message dit laquelle."""

    status_code = 422
    code = "regle_publication"


class DraftService:
    def __init__(
        self,
        drafts: DraftRepository,
        media: MediaService,
        contents: ContentService,
        identity: IdentityService,
        echo: EchoService,
        projects: ProjectService,
        music: MusicService,
        sounds: SoundService,
        screening: ScreeningService | None = None,
        gate: Gate | None = None,
        battles: BattleService | None = None,
        protection: ProtectionService | None = None,
    ) -> None:
        self._protection = protection
        self._screening = screening
        self._gate = gate
        self._battles = battles
        self._music = music
        self._sounds = sounds
        self._projects = projects
        self._echo = echo
        self._drafts = drafts
        self._media = media
        self._contents = contents
        self._identity = identity

    @classmethod
    def for_session(cls, session: AsyncSession, settings: Settings) -> "DraftService":
        return cls(
            DraftRepository(session),
            MediaService.for_session(session, settings),
            ContentService.for_session(session, settings),
            IdentityService.for_session(session),
            EchoService.for_session(session, settings),
            ProjectService.for_session(session, settings),
            MusicService.for_session(session, settings),
            SoundService.for_session(session, settings),
            ScreeningService.for_session(session, settings),
            Gate(settings),
            BattleService.for_session(session, settings),
            ProtectionService.for_session(session, settings),
        )

    # ─── Lire et écrire ───

    async def mine(self, author_id: uuid.UUID) -> list[DraftOut]:
        return [await self._out(d) for d in await self._drafts.by_author(author_id, LISTED)]

    async def get(self, author_id: uuid.UUID, draft_id: uuid.UUID) -> DraftOut:
        return await self._out(await self._owned(author_id, draft_id))

    async def start_remix(self, author: AccountOut, content_id: uuid.UUID) -> DraftOut:
        """Remixer l'œuvre d'un autre : un brouillon à moi, déjà garni de ses médias (copiés chez moi sur le serveur),
        dans son salon. Je le monte comme je veux ; publié, il porte « Remix de @artiste » pour toujours."""
        original = await self._contents.remix_original(author, content_id)
        uploads = [
            await self._media.adopt_for_remix(author.id, m.id) for m in original.gallery if m.kind != MediaKind.AUDIO
        ]
        draft = await self._drafts.add(
            Draft(id=uuid.uuid4(), author_id=author.id, salon=original.domain, remix_of_id=original.id, remix_open=True)
        )
        await self._drafts.replace_media(draft.id, [(upload, MediaEdit().model_dump_json()) for upload in uploads])
        await self._drafts.save()
        return await self._out(draft)

    async def save(self, author_id: uuid.UUID, draft_id: uuid.UUID, data: DraftIn) -> DraftOut:
        """Crée le brouillon (version 0) ou l'enregistre, si personne ne l'a modifié depuis la version lue."""
        draft = await self._drafts.get(draft_id)
        if draft is None:
            if data.version != 0:
                raise NotFoundError("Ce brouillon n'existe plus.")
            draft = await self._drafts.add(Draft(id=draft_id, author_id=author_id))
        elif draft.author_id != author_id:
            raise NotFoundError("Ce brouillon n'existe pas.")
        else:
            if draft.state not in EDITABLE:
                raise ConflictError("Cette publication est déjà partie.")
            if data.version != draft.version:
                raise ConflictError("Ce brouillon a changé sur un autre appareil : recharge-le.")
            draft.version += 1
        draft.text = data.text
        draft.salon = data.salon
        draft.alt_text = data.alt_text.strip()
        draft.aspect = data.aspect
        draft.habillage = data.habillage
        draft.remix_open = data.remix_open
        draft.battle_open = data.battle_open
        draft.sound_upload_id = uuid.UUID(data.sound_upload_id) if data.sound_upload_id else None
        draft.credits_json = json.dumps([c.model_dump() for c in data.credits], ensure_ascii=False)
        if draft.state == "echec":
            draft.state, draft.failure = "brouillon", ""
        draft.updated_at = datetime.now(UTC)
        await self._drafts.replace_media(draft.id, [(m.upload_id, m.edit.model_dump_json()) for m in data.media])
        await self._drafts.set_continuation(draft.id, uuid.UUID(data.reply_to) if data.reply_to else None)
        await self._drafts.set_project(draft.id, uuid.UUID(data.project_id) if data.project_id else None)
        await self._drafts.set_battle(draft.id, uuid.UUID(data.battle_id) if data.battle_id else None)
        # Un montage vidéo (des prises), ou un montage sonore (des pistes Son seules, mêlées en un son).
        await self._drafts.set_montage(
            draft.id, data.montage.model_dump_json() if data.montage.clips or data.montage.sounds else None
        )
        await self._drafts.set_sound(
            draft.id, uuid.UUID(data.sound_track_id) if data.sound_track_id else None, data.sound_start
        )
        await self._drafts.set_sound_length(draft.id, data.sound_length)
        await self._drafts.set_sound_name(draft.id, data.sound_name, data.sound_open)
        # Les pages d'un texte (une ou plusieurs), gardées en une liste ; la seule `page` d'une app plus ancienne aussi.
        pages = list(data.pages) or ([data.page] if data.page is not None else [])
        await self._drafts.set_page(draft.id, json.dumps([p.model_dump() for p in pages]) if pages else None)
        await self._drafts.save()
        return await self._out(draft)

    async def delete(self, author_id: uuid.UUID, draft_id: uuid.UUID) -> None:
        draft = await self._owned(author_id, draft_id)
        if draft.state == "en_publication":
            raise ConflictError("Cette publication est en cours : attends qu'elle aboutisse.")
        await self._discard(draft)

    # ─── Publier, programmer ───

    async def publish(self, author_id: uuid.UUID, draft_id: uuid.UUID, key: str) -> DraftOut:
        """Lance la publication. La même demande répétée (double appui, réseau coupé) rend la même publication."""
        draft = await self._owned(author_id, draft_id)
        if draft.state in ("en_publication", "publie"):
            return await self._out(draft)
        await self._check(draft)
        draft.state, draft.publish_key, draft.failure = "en_publication", key, ""
        draft.scheduled_at = None
        draft.updated_at = datetime.now(UTC)
        await self._drafts.save()
        return await self._out(draft)

    async def schedule(self, author_id: uuid.UUID, draft_id: uuid.UUID, at: datetime, now: datetime) -> DraftOut:
        draft = await self._owned(author_id, draft_id)
        if draft.state not in EDITABLE:
            raise ConflictError("Cette publication est déjà partie.")
        if at.tzinfo is None:
            raise DraftRuleError("Donne la date avec son fuseau horaire.")
        if not now + SCHEDULE_MIN <= at <= now + SCHEDULE_MAX:
            raise DraftRuleError("On programme entre 5 minutes et 30 jours à l'avance.")
        await self._check(draft)
        draft.state, draft.scheduled_at, draft.failure = "programme", at.astimezone(UTC), ""
        draft.updated_at = now
        await self._drafts.save()
        return await self._out(draft)

    async def unschedule(self, author_id: uuid.UUID, draft_id: uuid.UUID) -> DraftOut:
        draft = await self._owned(author_id, draft_id)
        if draft.state == "programme":
            draft.state, draft.scheduled_at, draft.updated_at = "brouillon", None, datetime.now(UTC)
            await self._drafts.save()
        return await self._out(draft)

    async def retry(self, author_id: uuid.UUID, draft_id: uuid.UUID) -> DraftOut:
        """Relance une publication en échec. Refusée si l'un de ses envois a échoué pour de bon (ou a disparu) : elle
        échouerait de nouveau, l'auteur doit d'abord remplacer le média."""
        draft = await self._owned(author_id, draft_id)
        if draft.state == "echec":
            for upload_id in await self._uploads(draft):
                try:
                    await self._media.upload_media(author_id, upload_id)
                except DomainError:
                    raise DraftRuleError(
                        "Un média de cette publication n'a pas pu être envoyé : remplace-le, puis réessaie."
                    ) from None
            await self._check(draft)
            draft.state, draft.failure, draft.updated_at = "en_publication", "", datetime.now(UTC)
            await self._drafts.save()
        return await self._out(draft)

    async def _check(self, draft: Draft) -> None:
        """Les règles qu'on peut vérifier avant que les médias soient arrivés, puis l'examen des textes publics : un
        texte refusé l'est tout de suite, pour que l'auteur le corrige avant que rien ne parte."""
        await self._rules(draft)
        if self._gate is None:
            return
        texts = await self._texts(draft)
        verdict = await self._gate.text_verdict(*texts)
        if verdict:
            raise DraftRuleError(verdict)
        if verdict == "":
            _TEXTS_PASSED[draft.id] = _mark(texts)
        # `None` : l'examen ne répond pas ; la publication part quand même, ses textes seront examinés avant la mise
        # en ligne (rien ne paraît sans examen).

    async def _texts(self, draft: Draft) -> list[str]:
        """Ce qui sera lu de la publication : son texte, la description de son image, les textes posés sur ses photos et
        dans son montage, le nom de son son, sa page."""
        texts = [draft.text, draft.alt_text]
        for row in await self._drafts.media(draft.id):
            texts += [layer.text for layer in MediaEdit.model_validate_json(row.edit_json).texts]
        if (montage := await self._montage(draft)) is not None:
            texts += [t.text for t in montage.texts]
            texts += [layer.text for clip in montage.clips for layer in clip.edit.texts]
        if (named := await self._drafts.sound_name(draft.id)) is not None:
            texts.append(named.name)
        for page in await self._pages(draft):
            texts += [page.heading, page.body]
        return texts

    async def _rules(self, draft: Draft) -> None:
        """Les règles qu'on peut vérifier avant que les médias soient arrivés."""
        link = await self._drafts.project(draft.id)
        if link is not None:
            await self._projects.check_work(draft.author_id, link.project_id)
        duel = await self._drafts.battle(draft.id)
        if duel is not None and self._battles is not None:
            # Une participation à un duel : seulement pendant ses 24 h de création, une seule fois.
            await self._battles.entry_domain(draft.author_id, duel.battle_id)
        page = await self._page(draft)
        if page is not None:
            # Un texte : des pages seules, sans photo ni vidéo ; un son peut l'accompagner (envoyé, de la bibliothèque,
            # ou des pistes Son seules), joué pendant qu'on le lit.
            montage = await self._montage(draft)
            if await self._drafts.media(draft.id) or draft.habillage:
                raise DraftRuleError("Un texte est fait de pages seules, sans photo ni vidéo.")
            if montage is not None and (montage.clips or montage.layers or montage.texts):
                raise DraftRuleError("Un texte est fait de pages seules, sans photo ni vidéo.")
            await self._usable_sounds(draft, montage)
        continuation = await self._drafts.continuation(draft.id)
        if continuation is not None:
            # Une suite dans l'infini : seul l'auteur continue son œuvre ; texte facultatif, des médias ou une page.
            if draft.habillage:
                raise DraftRuleError("Une suite est une œuvre de 1 à 10 médias, pas un morceau habillé.")
            if (await self._contents.get(continuation.parent_id)).creator_id != draft.author_id:
                raise DraftRuleError("Seul l'auteur d'une œuvre peut la continuer.")
            if block := await self._contents.continuation_block(continuation.parent_id):
                raise DraftRuleError(block)
            if page is None and not 1 <= len(await self._drafts.media(draft.id)) <= 10:
                raise DraftRuleError("Une suite a de 1 à 10 médias.")
            return
        if page is not None:
            for credit in self._credits(draft):
                await self._identity.get_visible_by_handle(credit.handle.strip().lstrip("@").lower())
            return
        montage = await self._montage(draft)
        if montage is not None:
            if montage.clips:
                # Un montage : une seule vidéo, faite des médias du brouillon (chacun envoyé une fois, monté à volonté).
                if draft.habillage:
                    raise DraftRuleError("Un montage n'est pas un morceau habillé.")
                uploads = {m.upload_id for m in await self._drafts.media(draft.id)}
                if not montage.upload_ids() <= uploads:
                    raise DraftRuleError("Le montage utilise un média qui n'est pas dans le brouillon.")
            elif montage.layers or montage.texts:
                raise DraftRuleError("Des pistes Son seules ne portent ni élément posé ni texte.")
        await self._usable_sounds(draft, montage)
        # Le texte est facultatif : seul un morceau sans photo en a besoin, son titre devient l'étiquette du disque.
        count = len(await self._drafts.media(draft.id))
        if draft.habillage:
            if draft.sound_upload_id is None and (montage is None or not montage.sounds):
                raise DraftRuleError("Un morceau seul a besoin de son son.")
            if count > 1:
                raise DraftRuleError("Un morceau seul a une seule photo, ou aucune.")
            if count == 0 and not draft.text.strip():
                raise DraftRuleError("Sans photo, donne un titre au morceau : il devient l'étiquette du disque.")
        elif not 1 <= count <= 10:
            raise DraftRuleError("Une publication a de 1 à 10 médias.")
        for credit in self._credits(draft):
            await self._identity.get_visible_by_handle(credit.handle.strip().lstrip("@").lower())

    async def _usable_sounds(self, draft: Draft, montage: Montage | None) -> None:
        """Les sons du brouillon existent et sont permis : ceux des pistes Son envoyés par l'auteur (une erreur si
        l'envoi a échoué ou n'est pas à lui), pris dans la bibliothèque libre ou repris sur Diniz (ouverts, ou à moi,
        pas coupés par un examen) ; et le morceau de la bibliothèque posé sur la publication."""
        if montage is not None:
            for upload_id in montage.sound_upload_ids():
                await self._media.upload_media(draft.author_id, upload_id)
            await self._music.ensure(set(montage.sound_track_ids()))
            for sound_id in montage.sound_ids():
                await self._sounds.usable(draft.author_id, sound_id)
        if (chosen := await self._drafts.sound(draft.id)) is not None and chosen.track_id is not None:
            await self._music.ensure({chosen.track_id})

    # ─── Le travail de publication ───

    async def tick(self, now: datetime) -> None:
        """Ce que fait le travailleur à chaque tour : les programmées dues partent, les publications avancent."""
        for draft in await self._drafts.due(now):
            draft.state, draft.updated_at = "en_publication", now
        await self._drafts.save()
        for draft in await self._drafts.in_state("en_publication"):
            await self.process(draft.id)

    async def process(self, draft_id: uuid.UUID) -> bool:
        """Fabrique et publie l'œuvre si tous ses médias sont arrivés. Rend vrai si la publication a abouti."""
        if draft_id in _IN_FLIGHT:
            return False
        if draft_id in _WAITING:
            if datetime.now(UTC) < _WAITING[draft_id]:
                return False
            del _WAITING[draft_id]
        _IN_FLIGHT.add(draft_id)
        try:
            return await self._process(draft_id)
        finally:
            _IN_FLIGHT.discard(draft_id)

    async def _process(self, draft_id: uuid.UUID) -> bool:
        draft = await self._drafts.get(draft_id)
        if draft is None or draft.state != "en_publication":
            return False
        if not await self._texts_pass(draft):
            return False
        rendered: list[MediaOut] = []
        adopted: MediaOut | None = None
        replaced: MediaOut | None = None
        try:
            sources = [
                await self._media.upload_media(draft.author_id, m.upload_id) for m in await self._drafts.media(draft.id)
            ]
            sound = (
                await self._media.upload_media(draft.author_id, draft.sound_upload_id)
                if draft.sound_upload_id
                else None
            )
            if any(s is None for s in sources) or (draft.sound_upload_id and sound is None):
                return False  # un média arrive encore : la publication l'attend
            ready = [s for s in sources if s is not None]
            # Un morceau de la bibliothèque posé sur la publication : une copie à elle, comme un son envoyé.
            chosen = await self._drafts.sound(draft.id)
            start = chosen.start if chosen else 0.0
            length = await self._drafts.sound_length(draft.id) or PHOTO_PASSAGE_SECONDS
            whole = await self._montage(draft)
            # Les sons repris sur DINIZ : lus chez leur auteur le temps du rendu.
            reused = {s: await self._sounds.usable(draft.author_id, s) for s in whole.sound_ids()} if whole else {}
            # Des pistes Son seules : elles sont mêlées en un son, joué en boucle sur les photos ou publié seul.
            mix = whole if whole is not None and not whole.clips and whole.sounds else None
            if mix is not None:
                pieces: dict[uuid.UUID, MediaOut] = {}
                for upload_id in mix.sound_upload_ids():
                    piece = await self._media.upload_media(draft.author_id, upload_id)
                    if piece is None:
                        return False  # un son des pistes arrive encore
                    pieces[upload_id] = piece
                seconds = min(length, SOUND_MIX_MAX_SECONDS if draft.habillage else PHOTO_PASSAGE_SECONDS)
                with tempfile.TemporaryDirectory() as folder:
                    tracks = {
                        t: await self._music.fetch(t, Path(folder), draft.author_id) for t in mix.sound_track_ids()
                    }
                    adopted = sound = await self._media.render_sound_mix(
                        draft.author_id, mix, pieces, tracks, seconds, reused
                    )
            elif sound is None and chosen is not None and chosen.track_id is not None:
                # Un morceau de la bibliothèque posé sur la publication : son passage, gardé comme un son envoyé.
                with tempfile.TemporaryDirectory() as folder:
                    fetched = await self._music.fetch(chosen.track_id, Path(folder), draft.author_id)
                    adopted = sound = await self._media.adopt_audio(draft.author_id, fetched, start, length)
            elif sound is not None and not draft.habillage and whole is None:
                # Un son envoyé sur des photos : son passage (une minute à partir de `start`) ; un morceau seul, lui,
                # est publié entier.
                passage = await self._media.audio_passage(draft.author_id, sound, start, length)
                if passage is not None:
                    replaced, adopted, sound = sound, passage, passage
            self._check_kinds(draft, ready, sound)
            rows = await self._drafts.media(draft.id)
            montage = whole if mix is None else None
            if montage is not None:
                # Le montage devient une seule vidéo ; ses sons y sont mêlés, ils ne sont plus joués à part.
                by_upload = {row.upload_id: source for source, row in zip(ready, rows, strict=True)}
                sounds: dict[uuid.UUID, MediaOut] = {}
                for upload_id in montage.sound_upload_ids():
                    piece = await self._media.upload_media(draft.author_id, upload_id)
                    if piece is None:
                        if adopted is not None:
                            await self._media.discard(adopted.id)
                        return False  # un son des pistes arrive encore
                    sounds[upload_id] = piece
                # Les morceaux de la bibliothèque, téléchargés le temps du rendu seulement.
                with tempfile.TemporaryDirectory() as folder:
                    tracks = {
                        t: await self._music.fetch(t, Path(folder), draft.author_id) for t in montage.sound_track_ids()
                    }
                    video = await self._media.render_montage(
                        draft.author_id, montage, by_upload, sound, sounds, tracks, reused
                    )
                if adopted is not None:
                    # La copie du morceau n'a servi qu'au rendu : il est dans la vidéo.
                    await self._media.discard(adopted.id)
                    adopted = None
                rendered.append(video)
                sound = None
            else:
                for source, row in zip(ready, rows, strict=True):
                    edit = MediaEdit.model_validate_json(row.edit_json)
                    rendered.append(await self._media.render(source.id, draft.author_id, edit, draft.aspect))
            if draft.habillage and not rendered:
                rendered.append(await self._media.label(draft.author_id, draft.text))
            page = await self._page(draft)
            if page is not None and not rendered:
                # Un texte : sa couverture, signée ; l'app dessine la page elle-même, en vrai texte.
                author = await self._identity.get_account(draft.author_id)
                signature = f"@{author.handle} · {datetime.now(UTC).year}"
                rendered.append(
                    await self._media.page(draft.author_id, page.layout, page.paper, page.heading, page.body, signature)
                )
            # L'examen automatique, avant toute mise en ligne : sans lui, rien ne part.
            outcome = None
            if self._screening is not None and self._screening.enabled:
                outcome = await self._screening.screen(rendered)
                if outcome is None:
                    for media in [*rendered, *([adopted] if adopted else [])]:
                        await self._media.discard(media.id)
                    _WAITING[draft.id] = datetime.now(UTC) + SCREENING_RETRY
                    return False
            continuation = await self._drafts.continuation(draft.id)
            if continuation is not None:
                # Une suite dans l'infini, avec les règles de l'infini (seul l'auteur continue). Elle n'est pas relue
                # avant son verdict : en attente d'examen, elle n'existe encore pour personne.
                continued = await self._echo.continue_work(
                    await self._identity.get_account(draft.author_id),
                    continuation.parent_id,
                    ReplyCreate(
                        domain=draft.salon,
                        title=draft.text,
                        media_id=rendered[0].id,
                        extra_media_ids=[m.id for m in rendered[1:]],
                        credits=self._credits(draft),
                        sound_media_id=str(sound.id) if sound else "",
                        alt_text=draft.alt_text,
                        habillage=draft.habillage,
                        pages=await self._pages(draft),
                        remix_open=draft.remix_open,
                    ),
                )
                if outcome is not None and self._screening is not None:
                    await self._screening.settle(continued.id, outcome)
                return await self._published(draft, continued.id)
            created = ContentCreate(
                domain=draft.salon,
                title=draft.text,
                media_id=rendered[0].id,
                extra_media_ids=[m.id for m in rendered[1:]],
                credits=self._credits(draft),
                sound_media_id=str(sound.id) if sound else "",
                alt_text=draft.alt_text,
                habillage=draft.habillage,
                pages=await self._pages(draft),
                remix_open=draft.remix_open,
                battle_open=draft.battle_open,
                remix_of=draft.remix_of_id,
            )
            duel = await self._drafts.battle(draft.id)
            if duel is not None and self._battles is not None:
                # Une participation : dans le salon du duel, anonyme jusqu'à la fin du vote, sans prévenir personne.
                domain = await self._battles.entry_domain(draft.author_id, duel.battle_id)
                content = await self._contents.publish_entry(
                    draft.author_id, created.model_copy(update={"domain": domain}), duel.battle_id
                )
            else:
                content = await self._contents.publish(draft.author_id, created)
        except DomainError as error:
            for media in [*rendered, *([adopted] if adopted else [])]:
                await self._media.discard(media.id)
            draft.state, draft.failure, draft.updated_at = "echec", error.message[:200], datetime.now(UTC)
            await self._drafts.save()
            return False
        if outcome is not None and self._screening is not None:
            # Examinée avant de naître : elle sort tout de suite de l'attente, ou reçoit son verdict.
            await self._screening.settle(content.id, outcome)
        if replaced is not None:
            # L'envoi entier a laissé la place à son passage : il n'occupe plus de place.
            await self._media.discard(replaced.id)
        return await self._published(draft, content.id)

    async def _texts_pass(self, draft: Draft) -> bool:
        """Les textes d'une publication, examinés avant tout rendu s'ils ne l'ont pas été à l'appui sur « Publier »
        (l'examen ne répondait pas, ou ils ont changé depuis). Refusés : la publication échoue et dit pourquoi ; sans
        réponse, elle attend."""
        if self._gate is None:
            return True
        texts = await self._texts(draft)
        if _TEXTS_PASSED.get(draft.id) == _mark(texts):
            return True
        verdict = await self._gate.text_verdict(*texts)
        if verdict is None:
            _WAITING[draft.id] = datetime.now(UTC) + SCREENING_RETRY
            return False
        if verdict:
            draft.state, draft.failure, draft.updated_at = "echec", verdict[:200], datetime.now(UTC)
            await self._drafts.save()
            return False
        _TEXTS_PASSED[draft.id] = _mark(texts)
        return True

    async def _published(self, draft: Draft, content_id: uuid.UUID) -> bool:
        _TEXTS_PASSED.pop(draft.id, None)
        # Les morceaux de la bibliothèque utilisés : leur crédit s'affiche sur l'œuvre.
        montage = await self._montage(draft)
        tracks = montage.sound_track_ids() if montage is not None else []
        if (chosen := await self._drafts.sound(draft.id)) is not None and chosen.track_id is not None:
            tracks.append(chosen.track_id)
        await self._music.record_credits(content_id, tracks)
        # Le cachet du son : les sons repris gardent le nom de leur auteur ; sinon, un son à moi naît avec l'œuvre.
        reused = montage.sound_ids() if montage is not None else []
        own = draft.sound_upload_id is not None or (montage is not None and bool(montage.sound_upload_ids()))
        if reused:
            await self._sounds.reused(content_id, reused)
        elif own and (media_id := await self._contents.sound_media(content_id)) is not None:
            naming = await self._drafts.sound_name(draft.id)
            await self._sounds.born(
                draft.author_id, content_id, media_id, naming.name if naming else "", naming.is_open if naming else True
            )
        draft.state, draft.content_id, draft.failure = "publie", content_id, ""
        draft.updated_at = datetime.now(UTC)
        await self._drafts.save()
        link = await self._drafts.project(draft.id)
        if link is not None:
            # L'œuvre d'un projet : elle s'y rattache, et l'équipe créditée est confirmée.
            await self._projects.work_published(draft.author_id, link.project_id, content_id)
        if self._protection is not None:
            # Protégée dès qu'elle paraît, selon le réglage de son auteur ; toujours, pour l'œuvre d'un projet.
            await self._protection.published(draft.author_id, content_id, always=link is not None)
        duel = await self._drafts.battle(draft.id)
        if duel is not None and self._battles is not None:
            # Ma participation au duel : elle y est rattachée, sous scellé jusqu'au début du vote.
            await self._battles.attach_entry(draft.author_id, duel.battle_id, content_id)
        return True

    @staticmethod
    def _check_kinds(draft: Draft, sources: list[MediaOut], sound: MediaOut | None) -> None:
        if sound is not None and sound.kind is not MediaKind.AUDIO:
            raise DraftRuleError("Le son posé doit être un fichier audio.")
        if draft.habillage:
            if any(s.kind is not MediaKind.IMAGE for s in sources):
                raise DraftRuleError("La photo d'un morceau seul doit être une image.")
        elif any(s.kind is MediaKind.AUDIO for s in sources):
            raise DraftRuleError("Un son se pose sur la publication, pas dans le carrousel.")

    # ─── Le ménage ───

    async def cleanup(self, now: datetime) -> int:
        """Efface les brouillons oubliés depuis 30 jours et leurs médias jamais publiés, et les envois inachevés."""
        stale = await self._drafts.stale(now - DRAFT_TTL)
        for draft in stale:
            await self._discard(draft)
        await self._media.cleanup_uploads(now)
        return len(stale)

    async def _uploads(self, draft: Draft) -> list[uuid.UUID]:
        """Les envois d'un brouillon : ses médias, son son, les sons envoyés de ses pistes."""
        uploads = [m.upload_id for m in await self._drafts.media(draft.id)]
        if draft.sound_upload_id:
            uploads.append(draft.sound_upload_id)
        montage = await self._montage(draft)
        if montage is not None:
            uploads += sorted(montage.sound_upload_ids() - set(uploads))
        return uploads

    async def _discard(self, draft: Draft) -> None:
        uploads = await self._uploads(draft)
        await self._drafts.remove(draft)
        for upload_id in uploads:
            try:
                media = await self._media.upload_media(draft.author_id, upload_id)
            except DomainError:
                continue
            if media is not None and not await self._contents.media_in_use(media.id):
                await self._media.discard(media.id)

    # ─── Sortie ───

    async def _owned(self, author_id: uuid.UUID, draft_id: uuid.UUID) -> Draft:
        draft = await self._drafts.get(draft_id)
        if draft is None or draft.author_id != author_id:
            raise NotFoundError("Ce brouillon n'existe pas.")
        return draft

    async def _pages(self, draft: Draft) -> list[PageIn]:
        """Les pages d'un texte, dans l'ordre ; un brouillon plus ancien n'en gardait qu'une, seule."""
        row = await self._drafts.page(draft.id)
        if row is None:
            return []
        found = json.loads(row.page_json)
        return [PageIn.model_validate(p) for p in (found if isinstance(found, list) else [found])]

    async def _page(self, draft: Draft) -> PageIn | None:
        pages = await self._pages(draft)
        return pages[0] if pages else None

    async def _montage(self, draft: Draft) -> Montage | None:
        row = await self._drafts.montage(draft.id)
        return Montage.model_validate_json(row.montage_json) if row else None

    @staticmethod
    def _credits(draft: Draft) -> list[CreditIn]:
        return [CreditIn.model_validate(c) for c in json.loads(draft.credits_json or "[]")]

    async def _sound_files(self, draft: Draft) -> list[DraftSoundOut]:
        """Où écouter chaque son envoyé des pistes Son (le téléphone qui rouvre le brouillon ne les a plus)."""
        montage = await self._montage(draft)
        found: list[DraftSoundOut] = []
        for upload_id in dict.fromkeys(s.upload_id for s in (montage.sounds if montage else []) if s.upload_id):
            try:
                media = await self._media.upload_media(draft.author_id, uuid.UUID(upload_id))
            except (DomainError, ValueError):
                continue
            if media is not None:  # son envoi n'est pas fini : il reviendra à la prochaine ouverture
                found.append(DraftSoundOut(upload_id=upload_id, url=media.url))
        return found

    async def _out(self, draft: Draft) -> DraftOut:
        continuation = await self._drafts.continuation(draft.id)
        items = []
        for row in await self._drafts.media(draft.id):
            source = await self._source(draft.author_id, row)
            items.append(
                DraftMediaOut(
                    upload_id=row.upload_id,
                    edit=MediaEdit.model_validate_json(row.edit_json),
                    ready=source is not None,
                    url=source.url if source else "",
                    kind=source.kind.value if source else "",
                )
            )
        return DraftOut(
            id=draft.id,
            state=draft.state,
            version=draft.version,
            text=draft.text,
            salon=draft.salon,
            alt_text=draft.alt_text,
            aspect=draft.aspect,
            media=items,
            sound_upload_id=str(draft.sound_upload_id) if draft.sound_upload_id else "",
            sound_track_id=str(chosen.track_id)
            if (chosen := await self._drafts.sound(draft.id)) and chosen.track_id
            else "",
            sound_start=chosen.start if chosen else 0,
            sound_length=await self._drafts.sound_length(draft.id) or PHOTO_PASSAGE_SECONDS,
            sound_name=naming.name if (naming := await self._drafts.sound_name(draft.id)) else "",
            sound_open=naming.is_open if naming else True,
            habillage=draft.habillage,
            credits=self._credits(draft),
            scheduled_at=draft.scheduled_at.isoformat() if draft.scheduled_at else "",
            failure=tr(draft.failure) if draft.failure else "",
            content_id=str(draft.content_id) if draft.content_id else "",
            reply_to=str(continuation.parent_id) if continuation else "",
            montage=await self._montage(draft) or Montage(),
            project_id=str(link.project_id) if (link := await self._drafts.project(draft.id)) else "",
            battle_id=duel.battle_id.hex if (duel := await self._drafts.battle(draft.id)) else "",
            page=await self._page(draft),
            pages=await self._pages(draft),
            sound_files=await self._sound_files(draft),
            remix_open=draft.remix_open,
            battle_open=draft.battle_open,
            remix_of=await self._contents.remix_card(draft.remix_of_id),
            created_at=draft.created_at,
            updated_at=draft.updated_at,
        )

    async def _source(self, author_id: uuid.UUID, row: DraftMedia) -> MediaOut | None:
        try:
            return await self._media.upload_media(author_id, row.upload_id)
        except DomainError:
            return None


def _mark(texts: list[str]) -> str:
    return hashlib.sha256("\x00".join(texts).encode()).hexdigest()

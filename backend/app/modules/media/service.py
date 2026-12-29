import asyncio
import hashlib
import json
import logging
import shutil
import uuid
from datetime import UTC, datetime, timedelta
from pathlib import Path
from typing import BinaryIO

from sqlalchemy.ext.asyncio import AsyncSession

from app.core.config import Settings
from app.core.errors import ConflictError, DomainError, NotFoundError, RuleViolationError
from app.core.i18n import tr
from app.core.storage import LocalMediaStorage, MediaStorage, StorageFullError
from app.modules.media.color import image_facts
from app.modules.media.display import make_avatar_webp, make_display_webp
from app.modules.media.filters import FILTERS
from app.modules.media.models import MediaAsset, MediaExtra, MediaRendition, MediaTexts, UploadSession
from app.modules.media.montage import ClipSource, LayerSource, SoundSource, render_montage, render_sound_mix
from app.modules.media.render import (
    RenderError,
    probe_duration,
    probe_video,
    render_image,
    render_label,
    render_page,
    render_video,
    video_poster,
)
from app.modules.media.render import _run as run_ffmpeg
from app.modules.media.renditions import RenditionFailed, make_image_renditions, make_video_renditions
from app.modules.media.repository import MediaRepository
from app.modules.media.schemas import (
    FilterOut,
    MediaEdit,
    MediaKind,
    MediaOut,
    Montage,
    TextLayer,
    UploadIn,
    UploadOut,
)
from app.modules.screening.gate import Gate

ACCEPTED: dict[str, tuple[MediaKind, str]] = {
    "image/jpeg": (MediaKind.IMAGE, "jpg"),
    "image/png": (MediaKind.IMAGE, "png"),
    "image/webp": (MediaKind.IMAGE, "webp"),
    "video/mp4": (MediaKind.VIDEO, "mp4"),
    "video/quicktime": (MediaKind.VIDEO, "mov"),
    "audio/mp4": (MediaKind.AUDIO, "m4a"),
    "audio/x-m4a": (MediaKind.AUDIO, "m4a"),
    "audio/aac": (MediaKind.AUDIO, "aac"),
    "audio/mpeg": (MediaKind.AUDIO, "mp3"),
    # Les exports de studio, tels quels (versions de l'atelier d'un projet).
    "audio/wav": (MediaKind.AUDIO, "wav"),
    "audio/x-wav": (MediaKind.AUDIO, "wav"),
    "audio/wave": (MediaKind.AUDIO, "wav"),
    "audio/aiff": (MediaKind.AUDIO, "aiff"),
    "audio/x-aiff": (MediaKind.AUDIO, "aiff"),
    "audio/flac": (MediaKind.AUDIO, "flac"),
    "audio/x-flac": (MediaKind.AUDIO, "flac"),
}


def container_matches(head: bytes, extension: str) -> bool:
    """Le début du fichier est bien celui de son format. FFmpeg reconnaît un fichier par son contenu, pas par son nom :
    une liste de lecture (HLS, concat) envoyée comme « vidéo » lui ferait lire d'autres fichiers ou des adresses."""
    if extension in ("mp4", "mov", "m4a"):
        return head[4:8] in (b"ftyp", b"moov", b"mdat", b"wide", b"free", b"skip")
    if extension == "wav":
        return head[:4] == b"RIFF" and head[8:12] == b"WAVE"
    if extension == "aiff":
        return head[:4] == b"FORM" and head[8:12] in (b"AIFF", b"AIFC")
    if extension == "flac":
        return head[:4] == b"fLaC"
    if extension in ("mp3", "aac"):
        # Une étiquette ID3, ou directement une trame (synchronisation sur 11 ou 12 bits).
        return head[:3] == b"ID3" or (len(head) > 1 and head[0] == 0xFF and head[1] & 0xE0 == 0xE0)
    return True


# Morceaux de 4 Mo : assez gros pour aller vite, assez petits pour reprendre sans perdre grand-chose.
CHUNK_SIZE = 4 * 1024 * 1024
# Un envoi resté inachevé plus longtemps est effacé.
UPLOAD_TTL = timedelta(hours=24)
_log = logging.getLogger("diniz.media")


class UnsupportedMediaError(DomainError):
    status_code = 415
    code = "media_non_supporte"


class MediaTooLargeError(DomainError):
    status_code = 413
    code = "media_trop_lourd"


class QuotaExceededError(MediaTooLargeError):
    """L'espace du compte ou ce qu'il peut envoyer en 24 h : le fichier lui-même est accepté, ce sera plus tard."""


class MediaRuleError(DomainError):
    """Un envoi ou un rendu impossible : morceau mal placé, fichier abîmé, vidéo illisible…"""

    status_code = 422
    code = "regle_media"


class MediaService:
    def __init__(
        self, assets: MediaRepository, storage: MediaStorage, settings: Settings, gate: Gate | None = None
    ) -> None:
        self._assets = assets
        self._storage = storage
        self._settings = settings
        self._gate = gate

    @classmethod
    def for_session(cls, session: AsyncSession, settings: Settings) -> "MediaService":
        return cls(MediaRepository(session), LocalMediaStorage(settings.media_dir), settings, Gate(settings))

    # ─── Envoi d'un coup (petits fichiers, anciens clients) ───

    async def upload(self, owner_id: uuid.UUID, mime: str, source: BinaryIO) -> MediaOut:
        kind, extension = self._accepted(mime)
        media_id = uuid.uuid4()
        key = f"{media_id.hex}.{extension}"
        limit_mb = self._limit_mb(kind)
        await self._check_quota(owner_id, 0)
        try:
            size = self._storage.save(key, source, limit_mb * 1024 * 1024)
        except StorageFullError:
            raise MediaTooLargeError(tr("Fichier trop lourd : {n} Mo au maximum.", n=limit_mb)) from None
        try:
            await self._check_quota(owner_id, size)
        except MediaTooLargeError:
            self._storage.delete(key)
            raise
        return await self._register(owner_id, media_id, mime, kind, key, size)

    async def _check_quota(self, owner_id: uuid.UUID, size: int) -> None:
        """L'espace du compte (20 Go) et ce qu'il envoie par 24 h (2 Go), ce fichier compris."""
        gigabyte = 1024**3
        total = self._settings.quota_total_gb
        if await self._assets.stored_bytes(owner_id) + size > total * gigabyte:
            raise QuotaExceededError(
                tr(
                    "Ton espace est plein ({n} Go). Retire des brouillons ou des œuvres pour en libérer.",
                    n=f"{total:g}",
                )
            )
        daily = self._settings.quota_daily_gb
        if await self._assets.sent_since(owner_id, datetime.now(UTC) - timedelta(days=1)) + size > daily * gigabyte:
            raise QuotaExceededError(
                tr("Tu as déjà envoyé {n} Go en 24 heures : la suite un peu plus tard.", n=f"{daily:g}")
            )

    def _accepted(self, mime: str) -> tuple[MediaKind, str]:
        if mime not in ACCEPTED:
            raise UnsupportedMediaError(
                "Formats acceptés : JPEG, PNG, WebP, MP4, MOV, M4A, AAC, MP3, WAV, AIFF et FLAC."
            )
        return ACCEPTED[mime]

    def _limit_mb(self, kind: MediaKind) -> int:
        if kind is MediaKind.VIDEO:
            return self._settings.max_video_mb
        return self._settings.max_audio_mb if kind is MediaKind.AUDIO else self._settings.max_image_mb

    async def _register(
        self, owner_id: uuid.UUID, media_id: uuid.UUID, mime: str, kind: MediaKind, key: str, size: int
    ) -> MediaOut:
        """Un fichier déjà stocké devient un média : ce qu'on en lit, et sa version d'affichage pour une photo."""
        width = height = 0
        color = ""
        display_key = ""
        if kind is MediaKind.IMAGE:
            try:
                # Hors de la boucle du serveur : une grande photo ne fige pas les autres requêtes.
                width, height, color = await asyncio.to_thread(image_facts, self._storage.path(key))
            except Exception:
                self._storage.delete(key)
                raise UnsupportedMediaError("Cette image est illisible.") from None
            display = await asyncio.to_thread(self._make_display, key, media_id)
            if display:
                # Taille de l'image remise dans le bon sens (photo prise téléphone tourné).
                display_key, (width, height) = display
        seconds = 0.0
        if kind is not MediaKind.IMAGE:
            with self._storage.path(key).open("rb") as file:
                head = file.read(16)
            if not container_matches(head, ACCEPTED[mime][1]):
                self._storage.delete(key)
                raise UnsupportedMediaError("Ce fichier n'est pas dans le format annoncé.")
            # Sa durée, quand FFmpeg la lit (l'atelier d'un projet l'affiche avant même de jouer le fichier).
            try:
                seconds = await probe_duration(self._storage.path(key))
            except Exception:
                seconds = 0.0
        asset = await self._assets.add(
            MediaAsset(
                id=media_id,
                owner_id=owner_id,
                kind=kind.value,
                mime=mime,
                storage_key=key,
                size_bytes=size,
                width=width,
                height=height,
                dominant_color=color,
                display_key=display_key,
            )
        )
        poster_key = ""
        if kind is MediaKind.VIDEO:
            # Sa couverture (une image du début) : les vignettes des stories et des listes la montrent.
            poster_key = f"{media_id.hex}.poster.webp"
            try:
                await video_poster(self._storage.path(key), min(1.0, seconds / 2), self._storage.path(poster_key))
            except Exception:
                self._storage.delete(poster_key)
                poster_key = ""
        if seconds > 0 or poster_key:
            await self._assets.set_extra(
                MediaExtra(media_id=asset.id, duration_ms=round(seconds * 1000), poster_key=poster_key)
            )
            await self._assets.save()
        return await self._out(asset)

    def _make_display(self, key: str, media_id: uuid.UUID) -> tuple[str, tuple[int, int]] | None:
        """Version d'affichage WebP et sa taille ; `None` si elle échoue (l'original est alors servi)."""
        display_key = f"{media_id.hex}.display.webp"
        try:
            size = make_display_webp(self._storage.path(key), self._storage.path(display_key))
        except Exception:
            self._storage.delete(display_key)
            return None
        return display_key, size

    # ─── Envoi par morceaux ───

    async def start_upload(self, owner_id: uuid.UUID, data: UploadIn) -> UploadOut:
        """Déclare un fichier. S'il a déjà été reçu de la même personne, le média existant sert tel quel."""
        kind, _ = self._accepted(data.mime)
        limit_mb = self._limit_mb(kind)
        if data.size > limit_mb * 1024 * 1024:
            raise MediaTooLargeError(tr("Fichier trop lourd : {n} Mo au maximum.", n=limit_mb))
        done = await self._assets.finished_upload(owner_id, data.sha256, data.mime)
        if done is not None and done.media_id is not None and await self._assets.get(done.media_id) is not None:
            return await self._upload_out(done)
        await self._check_quota(owner_id, data.size)
        upload = await self._assets.add_upload(
            UploadSession(owner_id=owner_id, mime=data.mime, size=data.size, sha256=data.sha256)
        )
        self._storage.path(self._part_key(upload)).write_bytes(b"")
        return await self._upload_out(upload)

    async def write_chunk(self, owner_id: uuid.UUID, upload_id: uuid.UUID, offset: int, chunk: bytes) -> UploadOut:
        """Ajoute un morceau à sa place. Un morceau qui ne suit pas ce qui est reçu est refusé : on reprend."""
        upload = await self._owned_upload(owner_id, upload_id)
        if upload.state == "pret":
            return await self._upload_out(upload)
        if upload.state == "echec":
            raise MediaRuleError(upload.failure or "Cet envoi a échoué : recommence-le.")
        if offset != upload.received:
            raise ConflictError(tr("Reprends à l'octet {n}.", n=upload.received))
        if upload.received + len(chunk) > upload.size:
            raise MediaRuleError("Ce morceau dépasse la taille annoncée.")
        with self._storage.path(self._part_key(upload)).open("ab") as part:
            part.write(chunk)
        upload.received += len(chunk)
        upload.updated_at = datetime.now(UTC)
        await self._assets.save()
        return await self._upload_out(upload)

    async def upload_fingerprint(self, owner_id: uuid.UUID, upload_id: uuid.UUID) -> str:
        """L'empreinte SHA-256 d'un de mes envois (déclarée par l'appareil, vérifiée à l'arrivée du dernier morceau)."""
        return (await self._owned_upload(owner_id, upload_id)).sha256

    async def upload_status(self, owner_id: uuid.UUID, upload_id: uuid.UUID) -> UploadOut:
        return await self._upload_out(await self._owned_upload(owner_id, upload_id))

    async def finish_upload(self, owner_id: uuid.UUID, upload_id: uuid.UUID) -> UploadOut:
        """Tout est arrivé : on vérifie l'empreinte, puis le fichier devient un média."""
        upload = await self._owned_upload(owner_id, upload_id)
        if upload.state != "en_envoi":
            return await self._upload_out(upload)
        if upload.received != upload.size:
            raise MediaRuleError(
                tr("Il manque des morceaux : {received} octets sur {size}.", received=upload.received, size=upload.size)
            )
        part = self._storage.path(self._part_key(upload))
        digest = await asyncio.to_thread(_sha256, part)
        if digest != upload.sha256:
            return await self._fail(upload, "Le fichier est arrivé abîmé : recommence l'envoi.")
        kind, extension = self._accepted(upload.mime)
        media_id = uuid.uuid4()
        key = f"{media_id.hex}.{extension}"
        part.rename(self._storage.path(key))
        try:
            media = await self._register(owner_id, media_id, upload.mime, kind, key, upload.size)
        except UnsupportedMediaError as error:
            return await self._fail(upload, error.message)
        upload.state, upload.media_id, upload.updated_at = "pret", media.id, datetime.now(UTC)
        await self._assets.save()
        return await self._upload_out(upload)

    async def adopt_for_remix(self, owner_id: uuid.UUID, media_id: uuid.UUID) -> uuid.UUID:
        """Le média d'une œuvre d'un autre, copié chez moi pour la remixer : un envoi déjà prêt, que mon brouillon
        et mon montage utilisent comme une prise à moi. La copie se fait sur le serveur ; l'original reste intact."""
        asset = await self._assets.get(media_id)
        if asset is None:
            raise NotFoundError(tr("Ce média n'existe plus."))
        kind = MediaKind(asset.kind)
        if kind is MediaKind.AUDIO:
            raise MediaRuleError(tr("Un son se reprend depuis la page du son, pas en remix."))
        await self._check_quota(owner_id, asset.size_bytes)
        copy_id = uuid.uuid4()
        key = f"{copy_id.hex}{Path(asset.storage_key).suffix}"
        await asyncio.to_thread(shutil.copyfile, self._storage.path(asset.storage_key), self._storage.path(key))
        media = await self._register(owner_id, copy_id, asset.mime, kind, key, asset.size_bytes)
        upload = await self._assets.add_upload(
            UploadSession(
                owner_id=owner_id,
                mime=asset.mime,
                size=asset.size_bytes,
                sha256="",
                received=asset.size_bytes,
                state="pret",
                media_id=media.id,
            )
        )
        return upload.id

    async def upload_media(self, owner_id: uuid.UUID, upload_id: uuid.UUID) -> MediaOut | None:
        """Le média d'un envoi s'il est prêt ; `None` tant qu'il arrive ; une erreur s'il a échoué ou disparu."""
        upload = await self._assets.upload(upload_id)
        if upload is None or upload.owner_id != owner_id:
            raise NotFoundError("Un média de ce brouillon n'a jamais été envoyé.")
        if upload.state == "echec":
            raise MediaRuleError(upload.failure or "L'envoi d'un média a échoué.")
        if upload.state != "pret" or upload.media_id is None:
            return None
        return await self.get(upload.media_id)

    async def cleanup_uploads(self, now: datetime) -> int:
        """Efface les envois inachevés depuis 24 heures, et leurs morceaux."""
        stale = await self._assets.stale_uploads(now - UPLOAD_TTL)
        for upload in stale:
            self._storage.delete(self._part_key(upload))
            await self._assets.remove_upload(upload)
        return len(stale)

    async def _fail(self, upload: UploadSession, reason: str) -> UploadOut:
        self._storage.delete(self._part_key(upload))
        upload.state, upload.failure, upload.updated_at = "echec", reason, datetime.now(UTC)
        await self._assets.save()
        return await self._upload_out(upload)

    async def _owned_upload(self, owner_id: uuid.UUID, upload_id: uuid.UUID) -> UploadSession:
        upload = await self._assets.upload(upload_id)
        if upload is None or upload.owner_id != owner_id:
            raise NotFoundError("Cet envoi n'existe pas.")
        return upload

    @staticmethod
    def _part_key(upload: UploadSession) -> str:
        return f"{upload.id.hex}.part"

    async def _upload_out(self, upload: UploadSession) -> UploadOut:
        return UploadOut(
            id=upload.id,
            state=upload.state,
            received=upload.received,
            size=upload.size,
            chunk_size=CHUNK_SIZE,
            media_id=str(upload.media_id) if upload.state == "pret" and upload.media_id else "",
            failure=tr(upload.failure) if upload.failure else "",
        )

    # ─── Rendu final ───

    async def render(self, source_id: uuid.UUID, owner_id: uuid.UUID, edit: MediaEdit, aspect: str) -> MediaOut:
        """Fabrique la version publiée d'un média à partir de son original et de ses retouches.

        Un nouveau média : l'original reste intact (pour refaire un rendu, ou pour l'archive).
        """
        source = await self._assets.get(source_id)
        if source is None or source.owner_id != owner_id:
            raise NotFoundError("Ce média n'existe pas ou ne t'appartient pas.")
        kind = MediaKind(source.kind)
        if kind is MediaKind.AUDIO:
            return await self._out(source)
        media_id = uuid.uuid4()
        if kind is MediaKind.IMAGE:
            key = f"{media_id.hex}.webp"
            try:
                width, height = await asyncio.to_thread(
                    render_image, self._storage.path(source.storage_key), self._storage.path(key), edit, aspect
                )
            except RenderError as error:
                raise MediaRuleError(str(error)) from error
            asset = await self._assets.add(
                MediaAsset(
                    id=media_id,
                    owner_id=owner_id,
                    kind=kind.value,
                    mime="image/webp",
                    storage_key=key,
                    size_bytes=self._storage.path(key).stat().st_size,
                    width=width,
                    height=height,
                    dominant_color=source.dominant_color,
                )
            )
            timed = [t for t in edit.texts if t.start or t.end]
            if timed:
                payload = "[" + ",".join(t.model_dump_json() for t in timed) + "]"
                await self._assets.set_texts(MediaTexts(media_id=media_id, texts_json=payload))
            return await self._out(asset)
        key = f"{media_id.hex}.mp4"
        poster_key = f"{media_id.hex}.poster.webp"
        try:
            facts = await render_video(self._storage.path(source.storage_key), self._storage.path(key), edit, aspect)
            await video_poster(self._storage.path(key), edit.cover_time, self._storage.path(poster_key))
        except RenderError as error:
            self._storage.delete(key)
            raise MediaRuleError(str(error)) from error
        asset = await self._assets.add(
            MediaAsset(
                id=media_id,
                owner_id=owner_id,
                kind=kind.value,
                mime="video/mp4",
                storage_key=key,
                size_bytes=self._storage.path(key).stat().st_size,
                width=facts.width,
                height=facts.height,
            )
        )
        await self._assets.set_extra(
            MediaExtra(media_id=media_id, duration_ms=round(facts.duration * 1000), poster_key=poster_key)
        )
        return await self._out(asset)

    async def render_montage(
        self,
        owner_id: uuid.UUID,
        montage: Montage,
        sources: dict[uuid.UUID, MediaOut],
        sound: MediaOut | None,
        sounds: dict[uuid.UUID, MediaOut] | None = None,
        tracks: dict[uuid.UUID, Path] | None = None,
        reused: dict[uuid.UUID, Path] | None = None,
    ) -> MediaOut:
        """Fabrique la vidéo d'un montage à partir des originaux de ses prises (`sources` : par envoi).

        Ses pistes Son lisent les fichiers de `sounds` (par envoi) ; sans piste, le son du brouillon (`sound`) est posé
        avec les réglages `sound_*`.
        """

        async def original(upload_id: uuid.UUID) -> tuple[Path, MediaKind]:
            media = sources.get(upload_id)
            asset = await self._assets.get(media.id) if media else None
            if asset is None or asset.owner_id != owner_id:
                raise NotFoundError("Un média du montage n'existe pas ou ne t'appartient pas.")
            kind = MediaKind(asset.kind)
            if kind is MediaKind.AUDIO:
                raise MediaRuleError("Un son se pose sur le montage, pas sur la piste Vidéo.")
            return self._storage.path(asset.storage_key), kind

        # Le son des prises passe par le mixeur comme une piste : son volume s'ajoute à celui de chaque prise.
        video = montage.clip_lane
        clips = []
        for clip in montage.clips:
            path, kind = await original(clip.upload_id)
            level = 0 if video.muted else round(clip.edit.volume * video.volume / 100)
            clips.append(ClipSource(path, kind, clip.edit.model_copy(update={"volume": level}), clip.photo_duration))
        layers = []
        for layer in montage.layers:
            path, kind = await original(layer.upload_id)
            layers.append(LayerSource(path, kind, layer))

        async def audio(media: MediaOut | None) -> Path:
            asset = await self._assets.get(media.id) if media else None
            if asset is None or asset.owner_id != owner_id or MediaKind(asset.kind) is not MediaKind.AUDIO:
                raise MediaRuleError("Un son du montage n'existe pas, ne t'appartient pas ou n'est pas un son.")
            return self._storage.path(asset.storage_key)

        placed: list[SoundSource] = []
        if montage.sounds:
            placed = await self._placed_sounds(owner_id, montage, sounds or {}, tracks or {}, reused or {})
        elif sound is not None:
            placed.append(
                SoundSource(
                    await audio(sound),
                    montage.sound_start,
                    volume=montage.sound_volume,
                    fade_in=montage.sound_fade_in,
                    fade_out=montage.sound_fade_out,
                )
            )
        media_id = uuid.uuid4()
        key = f"{media_id.hex}.mp4"
        poster_key = f"{media_id.hex}.poster.webp"
        try:
            facts = await render_montage(
                clips, layers, montage.texts, placed, self._storage.path(key), clips_ducked=video.ducked
            )
            await video_poster(self._storage.path(key), 0, self._storage.path(poster_key))
        except RenderError as error:
            self._storage.delete(key)
            raise MediaRuleError(str(error)) from error
        asset = await self._assets.add(
            MediaAsset(
                id=media_id,
                owner_id=owner_id,
                kind=MediaKind.VIDEO.value,
                mime="video/mp4",
                storage_key=key,
                size_bytes=self._storage.path(key).stat().st_size,
                width=facts.width,
                height=facts.height,
            )
        )
        await self._assets.set_extra(
            MediaExtra(media_id=media_id, duration_ms=round(facts.duration * 1000), poster_key=poster_key)
        )
        return await self._out(asset)

    async def _placed_sounds(
        self,
        owner_id: uuid.UUID,
        montage: Montage,
        sounds: dict[uuid.UUID, MediaOut],
        tracks: dict[uuid.UUID, Path],
        reused: dict[uuid.UUID, Path],
    ) -> list[SoundSource]:
        """Les morceaux des pistes Son : un son envoyé par l'auteur (`sounds`, par envoi), un morceau de la
        bibliothèque libre, téléchargé le temps du rendu (`tracks`), ou un son repris sur Diniz (`reused`)."""
        placed = []
        for piece in montage.sounds:
            if piece.sound_id:
                found = reused.get(uuid.UUID(piece.sound_id))
                if found is None:
                    raise MediaRuleError("Un son repris n'est plus disponible.")
                path = found
            elif piece.track_id:
                library = tracks.get(uuid.UUID(piece.track_id))
                if library is None:
                    raise MediaRuleError("Un morceau des pistes Son n'est plus dans la bibliothèque.")
                path = library
            else:
                media = sounds.get(uuid.UUID(piece.upload_id))
                asset = await self._assets.get(media.id) if media else None
                if asset is None or asset.owner_id != owner_id or MediaKind(asset.kind) is not MediaKind.AUDIO:
                    raise MediaRuleError("Un son des pistes n'existe pas, ne t'appartient pas ou n'est pas un son.")
                path = self._storage.path(asset.storage_key)
            lane = montage.lane(piece.lane)
            # Le volume du morceau et celui de sa piste ; une piste muette ne s'entend pas à la sortie.
            volume = 0 if lane.muted else round(piece.volume * lane.volume / 100)
            placed.append(
                SoundSource(
                    path, piece.start, piece.offset, piece.length, volume, piece.fade_in, piece.fade_out, lane.ducked
                )
            )
        return placed

    async def render_sound_mix(
        self,
        owner_id: uuid.UUID,
        montage: Montage,
        sounds: dict[uuid.UUID, MediaOut],
        tracks: dict[uuid.UUID, Path],
        length: float,
        reused: dict[uuid.UUID, Path] | None = None,
    ) -> MediaOut:
        """Un montage sonore (des pistes Son, sans prise) mêlé en un seul son de `length` secondes, à l'auteur."""
        placed = await self._placed_sounds(owner_id, montage, sounds, tracks, reused or {})
        media_id = uuid.uuid4()
        key = f"{media_id.hex}.m4a"
        try:
            await render_sound_mix(placed, length, self._storage.path(key))
        except RenderError as error:
            self._storage.delete(key)
            raise MediaRuleError(str(error)) from error
        asset = await self._assets.add(
            MediaAsset(
                id=media_id,
                owner_id=owner_id,
                kind=MediaKind.AUDIO.value,
                mime="audio/mp4",
                storage_key=key,
                size_bytes=self._storage.path(key).stat().st_size,
            )
        )
        return await self._out(asset)

    async def label(self, owner_id: uuid.UUID, title: str) -> MediaOut:
        """L'étiquette d'un morceau publié sans photo : son titre, sur un fond sombre."""
        media_id = uuid.uuid4()
        key = f"{media_id.hex}.label.webp"
        width, height = await asyncio.to_thread(render_label, self._storage.path(key), title)
        asset = await self._assets.add(
            MediaAsset(
                id=media_id,
                owner_id=owner_id,
                kind=MediaKind.IMAGE.value,
                mime="image/webp",
                storage_key=key,
                size_bytes=self._storage.path(key).stat().st_size,
                width=width,
                height=height,
                dominant_color="#15110E",
            )
        )
        return await self._out(asset)

    async def page(
        self, owner_id: uuid.UUID, layout: str, paper: str, heading: str, body: str, signature: str
    ) -> MediaOut:
        """La couverture d'une page (forme « Un texte ») : l'app dessine la page elle-même, en vrai texte."""
        media_id = uuid.uuid4()
        key = f"{media_id.hex}.page.webp"
        width, height = await asyncio.to_thread(
            render_page, self._storage.path(key), layout, paper, heading, body, signature
        )
        asset = await self._assets.add(
            MediaAsset(
                id=media_id,
                owner_id=owner_id,
                kind=MediaKind.IMAGE.value,
                mime="image/webp",
                storage_key=key,
                size_bytes=self._storage.path(key).stat().st_size,
                width=width,
                height=height,
                dominant_color=paper.upper(),
            )
        )
        return await self._out(asset)

    async def adopt_audio(self, owner_id: uuid.UUID, source: Path, start: float = 0, seconds: float = 60) -> MediaOut:
        """Un morceau de la bibliothèque libre posé sur une publication : le passage joué (de `start`, `seconds` au
        plus), gardé à elle comme un son envoyé, en AAC."""
        media_id = uuid.uuid4()
        key = f"{media_id.hex}.m4a"
        target = self._storage.path(key)
        code, report = await run_ffmpeg(
            "-y",
            "-ss",
            f"{start:.3f}",
            "-t",
            f"{seconds:.3f}",
            "-i",
            str(source),
            "-vn",
            "-c:a",
            "aac",
            "-b:a",
            "160k",
            str(target),
        )
        if code != 0 or not target.exists():
            self._storage.delete(key)
            raise MediaRuleError("Ce morceau est illisible.") from RuntimeError(report[-300:])
        asset = await self._assets.add(
            MediaAsset(
                id=media_id,
                owner_id=owner_id,
                kind=MediaKind.AUDIO.value,
                mime="audio/mp4",
                storage_key=key,
                size_bytes=target.stat().st_size,
            )
        )
        return await self._out(asset)

    async def audio_passage(
        self, owner_id: uuid.UUID, sound: MediaOut, start: float, seconds: float
    ) -> MediaOut | None:
        """Le passage d'un son envoyé (de `start`, `seconds` au plus) ; `None` s'il est déjà ce passage."""
        asset = await self._assets.get(sound.id)
        if asset is None:
            return None
        path = self._storage.path(asset.storage_key)
        if start <= 0 and 0 < await probe_duration(path) <= seconds + 1:
            return None
        return await self.adopt_audio(owner_id, path, start, seconds)

    async def discard(self, media_id: uuid.UUID) -> None:
        """Efface un média jamais publié et ses fichiers (le module qui l'utilisait s'en est assuré)."""
        asset = await self._assets.get(media_id)
        if asset is None:
            return
        extra = await self._assets.extra(media_id)
        rendition = await self._assets.rendition(media_id)
        lighter = rendition.files.split() if rendition else []
        for key in (asset.storage_key, asset.display_key, extra.poster_key if extra else "", *lighter):
            if key:
                self._storage.delete(key)
        await self._assets.remove(asset)

    # ─── Versions légères (Paramètres, Lecture et données, Qualité des médias) ───

    async def request_renditions(self, media_id: uuid.UUID) -> None:
        """Un fichier envoyé montré tel quel (une story) : ses versions légères sont faites comme pour une œuvre."""
        if await self._assets.rendition(media_id) is None:
            await self._assets.set_rendition(MediaRendition(media_id=media_id, state="attente"))

    async def make_renditions(self, limit: int = 1) -> int:
        """Fabrique les versions légères des médias qui n'en ont pas encore (les nouveaux d'abord, puis le
        rattrapage des anciens) ; rend combien ont été traités. Un échec est noté : l'original reste servi."""
        done = 0
        for asset in await self._assets.awaiting_renditions(limit):
            stem = f"{asset.id.hex}"
            source = self._storage.path(asset.display_key or asset.storage_key)
            rendition = MediaRendition(media_id=asset.id, state="pret")
            try:
                if not source.exists():
                    raise RenditionFailed("fichier absent")
                if asset.kind == MediaKind.IMAGE.value:
                    keys = await asyncio.to_thread(make_image_renditions, source, self._storage.path, stem)
                    keys["files"] = " ".join(keys.values())
                else:
                    facts = await probe_video(source)
                    keys = await make_video_renditions(source, facts, self._storage.path, stem)
                rendition.eco_key = keys.get("eco", "")
                rendition.standard_key = keys.get("standard", "")
                rendition.stream_key = keys.get("stream", "")
                rendition.files = keys["files"]
            except Exception:
                _log.warning("Versions légères impossibles pour le média %s", asset.id, exc_info=True)
                rendition.state = "echec"
            await self._assets.set_rendition(rendition)
            done += 1
        return done

    @staticmethod
    def filters() -> list[FilterOut]:
        return [
            FilterOut(name=p.name, version=p.version, adjust=p.adjust, mono=p.mono, family=p.family)
            for p in FILTERS.values()
        ]

    # ─── Lecture ───

    async def looks(self, media_id: uuid.UUID, folder: Path, every_s: float = 2.0, limit: int = 30) -> list[Path]:
        """Ce qu'on regarde d'un média pour l'examiner : l'image elle-même, ou des images tirées d'une vidéo (une toutes
        les `every_s` secondes au moins, `limit` au plus, réparties sur toute sa durée, réduites à 512 px), écrites dans
        `folder`. Un son : rien à regarder."""
        asset = await self._assets.get(media_id)
        if asset is None:
            return []
        source = self._storage.path(asset.storage_key)
        if asset.kind == MediaKind.IMAGE.value:
            return [source]
        if asset.kind != MediaKind.VIDEO.value:
            return []
        # Espacées assez pour couvrir toute la vidéo : une longue vidéo n'est pas examinée sur son début seulement.
        seconds = await probe_duration(source)
        every = max(every_s, seconds / limit) if seconds > 0 else every_s
        pattern = folder / f"{media_id.hex}-%03d.jpg"
        code, _ = await run_ffmpeg(
            "-y", "-i", str(source), "-vf", f"fps=1/{every:g},scale=512:-2", "-frames:v", str(limit), str(pattern)
        )
        return sorted(folder.glob(f"{media_id.hex}-*.jpg")) if code == 0 else []

    async def stored_path(self, media_id: uuid.UUID) -> Path | None:
        """Le fichier d'un média sur le disque du serveur (un son repris, lu le temps d'un rendu)."""
        asset = await self._assets.get(media_id)
        return self._storage.path(asset.storage_key) if asset else None

    async def get(self, media_id: uuid.UUID) -> MediaOut:
        asset = await self._assets.get(media_id)
        if asset is None:
            raise NotFoundError("Ce média n'existe pas.")
        return await self._out(asset)

    async def thumbnails(self, media_ids: list[uuid.UUID]) -> dict[uuid.UUID, tuple[str, MediaKind]]:
        """L'adresse et la sorte de plusieurs médias en une requête (la même adresse que `get`) : les vignettes."""
        base = self._settings.media_url_path
        return {
            asset.id: (f"{base}/{asset.display_key or asset.storage_key}", MediaKind(asset.kind))
            for asset in await self._assets.many(list(dict.fromkeys(media_ids)))
        }

    async def owned_by(self, media_id: uuid.UUID, owner_id: uuid.UUID) -> MediaOut:
        asset = await self._assets.get(media_id)
        if asset is None or asset.owner_id != owner_id:
            raise NotFoundError("Ce média n'existe pas ou ne t'appartient pas.")
        return await self._out(asset)

    async def avatar(self, media_id: uuid.UUID, owner_id: uuid.UUID) -> str:
        """Photo de profil tirée d'une image envoyée par son propriétaire ; rend son adresse."""
        asset = await self._assets.get(media_id)
        if asset is None or asset.owner_id != owner_id or asset.kind != MediaKind.IMAGE.value:
            raise NotFoundError("Cette photo n'existe pas ou ne t'appartient pas.")
        # Une photo de profil se voit partout : examinée avant d'être acceptée (voir screening/gate.py).
        source = str(self._storage.path(asset.storage_key))
        if self._gate is not None and (refusal := await self._gate.avatar_refusal(source)):
            raise RuleViolationError(refusal)
        key = f"{media_id.hex}.avatar.webp"
        try:
            await asyncio.to_thread(make_avatar_webp, self._storage.path(asset.storage_key), self._storage.path(key))
        except Exception:
            self._storage.delete(key)
            raise UnsupportedMediaError("Cette photo est illisible.") from None
        return f"{self._settings.media_url_path}/{key}"

    async def original_file(self, media_id: uuid.UUID) -> tuple[Path, str] | None:
        """Fichier d'origine d'un média et son extension, pour l'archive de son propriétaire."""
        asset = await self._assets.get(media_id)
        if asset is None:
            return None
        path = self._storage.path(asset.storage_key)
        return (path, Path(asset.storage_key).suffix) if path.exists() else None

    async def _out(self, asset: MediaAsset) -> MediaOut:
        extra = await self._assets.extra(asset.id) if asset.kind != MediaKind.IMAGE.value else None
        timed = await self._assets.texts(asset.id) if asset.kind == MediaKind.IMAGE.value else None
        lighter = await self._assets.rendition(asset.id) if asset.kind != MediaKind.AUDIO.value else None
        base = self._settings.media_url_path

        def lighter_url(key: str) -> str:
            return f"{base}/{key}" if lighter is not None and key else ""

        return MediaOut(
            id=asset.id,
            kind=MediaKind(asset.kind),
            # Les photos sont servies dans leur version d'affichage ; l'original reste pour l'archive.
            url=f"{base}/{asset.display_key or asset.storage_key}",
            width=asset.width,
            height=asset.height,
            dominant_color=asset.dominant_color,
            duration=extra.duration_ms / 1000 if extra else 0,
            poster_url=f"{base}/{extra.poster_key}" if extra and extra.poster_key else "",
            texts=[TextLayer.model_validate(t) for t in json.loads(timed.texts_json)] if timed else [],
            eco_url=lighter_url(lighter.eco_key) if lighter else "",
            standard_url=lighter_url(lighter.standard_key) if lighter else "",
            stream_url=lighter_url(lighter.stream_key) if lighter else "",
        )


def _sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as source:
        while chunk := source.read(1024 * 1024):
            digest.update(chunk)
    return digest.hexdigest()

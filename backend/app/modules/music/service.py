import time
import uuid
from pathlib import Path

from sqlalchemy.ext.asyncio import AsyncSession

from app.core.config import Settings
from app.core.errors import DomainError, NotFoundError
from app.core.i18n import tr
from app.modules.music import epidemic
from app.modules.music.epidemic import EpidemicCatalogue
from app.modules.music.models import MusicTrack
from app.modules.music.providers import FoundTrack, MusicProviders
from app.modules.music.repository import MusicRepository
from app.modules.music.schemas import (
    LICENSE_LABELS,
    LICENSE_URLS,
    MOODS,
    MusicCreditOut,
    MusicSourceOut,
    TrackOut,
    credit_line,
)

# Les recherches récentes, gardées un quart d'heure : les sources ne sont pas interrogées à chaque lettre.
_CACHE: dict[str, tuple[float, list[FoundTrack]]] = {}
_CACHE_SECONDS = 15 * 60
_DEFAULT_QUERY = "instrumental"
_SOURCES = {"openverse": "Openverse", "archive": "Internet Archive", epidemic.SOURCE: epidemic.NAME}


class MusicUnavailableError(DomainError):
    """Le morceau n'a pas pu être récupéré chez sa source."""

    status_code = 503
    code = "musique_indisponible"


def track_key(provider: str, provider_id: str) -> uuid.UUID:
    """L'identifiant d'un morceau chez nous : toujours le même pour le même morceau d'une source."""
    return uuid.uuid5(uuid.NAMESPACE_URL, f"diniz-music:{provider}:{provider_id}")


class MusicService:
    def __init__(
        self,
        tracks: MusicRepository,
        providers: MusicProviders,
        settings: Settings,
        catalogue: EpidemicCatalogue | None = None,
    ) -> None:
        self._tracks = tracks
        self._providers = providers
        self._settings = settings
        # Le catalogue sous licence, seulement s'il est ouvert (voir Settings.epidemic_enabled).
        self._catalogue = catalogue if settings.epidemic_enabled else None

    @classmethod
    def for_session(cls, session: AsyncSession, settings: Settings) -> "MusicService":
        providers = MusicProviders(
            settings.openverse_url,
            settings.archive_url,
            settings.music_timeout_s,
            settings.openverse_client_id,
            settings.openverse_client_secret,
        )
        catalogue = EpidemicCatalogue(
            settings.epidemic_url, settings.epidemic_api_key.get_secret_value(), settings.music_timeout_s
        )
        return cls(MusicRepository(session), providers, settings, catalogue)

    @staticmethod
    def moods() -> list[str]:
        return list(MOODS)

    def sources(self) -> list[MusicSourceOut]:
        """Les catalogues sous licence proposés en plus de la bibliothèque libre (aucun s'ils sont fermés)."""
        return [MusicSourceOut(id=epidemic.SOURCE, name=epidemic.NAME)] if self._catalogue else []

    async def tracks(
        self, query: str = "", mood: str = "", limit: int = 30, source: str = "", account_id: uuid.UUID | None = None
    ) -> list[TrackOut]:
        """Cherche chez les sources (titre, artiste, ambiance) ; les morceaux trouvés sont retenus pour publier.
        `source` vide : la bibliothèque libre ; sinon un catalogue de `sources()`."""
        if source and source != epidemic.SOURCE:
            raise NotFoundError("Ce catalogue n'existe pas.")
        if source and self._catalogue is None:
            return []
        words = " ".join(w for w in (query.strip(), MOODS.get(mood.strip(), "")) if w)
        key = f"{source}|{words}" if source else (words or _DEFAULT_QUERY)
        cached = _CACHE.get(key)
        if cached and time.monotonic() - cached[0] < _CACHE_SECONDS:
            found = cached[1]
        else:
            if source and self._catalogue is not None:
                found = await self._catalogue.search(words, limit, epidemic.listener_id(account_id or ""))
            else:
                found = await self._providers.search(words or _DEFAULT_QUERY, limit)
            if found:
                _CACHE[key] = (time.monotonic(), found)
                if len(_CACHE) > 300:
                    _CACHE.pop(next(iter(_CACHE)))
        rows = [self._row(f) for f in found[:limit]]
        await self._tracks.remember(rows)
        return [self._out(r) for r in rows]

    async def track(self, track_id: uuid.UUID) -> TrackOut | None:
        """Un morceau déjà trouvé dans la bibliothèque ; `None` s'il n'y est pas."""
        row = await self._tracks.get(track_id)
        return self._out(row) if row is not None else None

    async def ensure(self, track_ids: set[uuid.UUID]) -> None:
        """Vérifie que ces morceaux ont bien été trouvés dans la bibliothèque (avant de publier)."""
        for track_id in track_ids:
            track = await self._tracks.get(track_id)
            if track is None:
                raise NotFoundError("Ce morceau n'est pas dans la bibliothèque libre.")
            if track.provider == epidemic.SOURCE and self._catalogue is None:
                raise NotFoundError("Ce morceau n'est plus disponible.")

    async def listen(self, track_id: uuid.UUID, account_id: uuid.UUID) -> str:
        """Le lien pour écouter un morceau trouvé : le sien, ou, pour un catalogue, un lien demandé à l'instant."""
        track = await self._tracks.get(track_id)
        if track is None:
            raise NotFoundError("Ce morceau n'est pas dans la bibliothèque libre.")
        if track.provider != epidemic.SOURCE:
            return track.audio_url
        url = (
            await self._catalogue.stream_url(track.provider_id, epidemic.listener_id(account_id))
            if self._catalogue
            else None
        )
        if not url:
            raise MusicUnavailableError(tr("« {title} » n'a pas pu être récupéré chez sa source.", title=track.title))
        return url

    async def fetch(self, track_id: uuid.UUID, directory: Path, account_id: uuid.UUID | None = None) -> Path:
        """Télécharge un morceau dans un dossier de travail, le temps de fabriquer une publication. Un morceau d'un
        catalogue compte alors un téléchargement chez lui (son lien est demandé à ce moment-là)."""
        track = await self._tracks.get(track_id)
        if track is None:
            raise NotFoundError("Ce morceau n'est pas dans la bibliothèque libre.")
        url: str | None = track.audio_url
        if track.provider == epidemic.SOURCE:
            listener = epidemic.listener_id(account_id or "")
            url = await self._catalogue.download_url(track.provider_id, listener) if self._catalogue else None
        if not url:
            raise MusicUnavailableError(tr("« {title} » n'a pas pu être récupéré chez sa source.", title=track.title))
        destination = directory / f"{track_id.hex}{Path(url.split('?')[0]).suffix[:6] or '.mp3'}"
        try:
            return await self._providers.download(url, destination)
        except (TimeoutError, OSError, ValueError) as error:
            destination.unlink(missing_ok=True)
            raise MusicUnavailableError(
                tr("« {title} » n'a pas pu être récupéré chez sa source.", title=track.title)
            ) from error

    async def credits(self, content_id: uuid.UUID) -> list[MusicCreditOut]:
        return [
            MusicCreditOut(
                title=t.title,
                artist=t.artist,
                license_label=LICENSE_LABELS.get(t.license, t.license),
                license_url=LICENSE_URLS.get(t.license, ""),
                source_url=t.source_url,
                credit=credit_line(t.title, t.artist, t.license),
            )
            for t in await self._tracks.credits(content_id)
        ]

    async def record_credits(self, content_id: uuid.UUID, track_ids: list[uuid.UUID]) -> None:
        """Les morceaux qu'une œuvre publiée utilise : leur crédit s'affichera sur elle."""
        if track_ids:
            await self._tracks.set_credits(content_id, track_ids)

    @staticmethod
    def _row(found: FoundTrack) -> MusicTrack:
        return MusicTrack(
            id=track_key(found.provider, found.provider_id),
            provider=found.provider,
            provider_id=found.provider_id,
            title=found.title,
            artist=found.artist,
            license=found.license,
            source_url=found.source_url,
            audio_url=found.audio_url,
            duration=found.duration,
            genre=found.genre,
        )

    @staticmethod
    def _out(track: MusicTrack) -> TrackOut:
        return TrackOut(
            id=track.id,
            title=track.title,
            artist=track.artist,
            license=track.license,
            license_label=LICENSE_LABELS.get(track.license, track.license),
            license_url=LICENSE_URLS.get(track.license, ""),
            source_url=track.source_url,
            source=_SOURCES.get(track.provider, track.provider),
            credit=credit_line(track.title, track.artist, track.license),
            duration=track.duration,
            genre=track.genre,
            url=track.audio_url,
        )

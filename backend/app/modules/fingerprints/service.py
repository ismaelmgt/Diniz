import logging
import time
import uuid
from collections.abc import Sequence
from pathlib import Path

import anyio
from sqlalchemy.ext.asyncio import AsyncSession

from app.core.config import Settings
from app.modules.fingerprints import engine
from app.modules.fingerprints.models import Fingerprint
from app.modules.fingerprints.repository import FingerprintRepository
from app.modules.fingerprints.schemas import MatchKind, MatchOut, MatchVariant
from app.modules.media.schemas import MediaKind
from app.modules.media.service import MediaService

VARIANTS = {"tempo": MatchVariant.TEMPO, "pitch": MatchVariant.PITCH, "speed": MatchVariant.SPEED}
# Deux calculs à la fois au plus sur tout le serveur : les autres attendent leur tour, la machine reste disponible.
LIMITER = anyio.CapacityLimiter(2)
# Une vidéo suspecte : 30 images au plus, réparties sur toute sa durée ; et la recherche d'images s'arrête au bout de
# 35 s (le téléphone attend 60 s) avec ce qu'elle a trouvé.
SUSPECT_FRAMES = 30
BUDGET_S = 35.0

logger = logging.getLogger(__name__)


class FingerprintService:
    """Reconnaître une œuvre transformée : un fichier suspect comparé à des médias de référence (les versions d'un
    projet, les œuvres protégées d'un compte…), par son son et par son image. Tout se calcule sur le serveur ; aucun
    fichier ne part ailleurs. Les empreintes des références sont calculées à la première comparaison, puis gardées."""

    def __init__(self, fingerprints: FingerprintRepository, media: MediaService) -> None:
        self._fingerprints = fingerprints
        self._media = media

    @classmethod
    def for_session(cls, session: AsyncSession, settings: Settings) -> "FingerprintService":
        return cls(FingerprintRepository(session), MediaService.for_session(session, settings))

    async def compare(self, references: Sequence[uuid.UUID], suspect: Path, suspect_kind: MediaKind) -> MatchOut | None:
        """La référence reconnue dans le fichier suspect, et où ; `None` si rien de sûr."""
        prints = await self._ensure(references)
        if not prints:
            return None
        return await anyio.to_thread.run_sync(_compare, prints, suspect, suspect_kind, limiter=LIMITER)

    async def prepare(self, media_id: uuid.UUID) -> None:
        """L'empreinte d'une référence, calculée dès son arrivée (une version déposée) plutôt qu'à la première
        comparaison. Un échec n'empêche rien : elle sera calculée à la comparaison."""
        try:
            await self._ensure([media_id])
        except Exception:  # un fichier illisible pour ffmpeg ou OpenCV ne fait pas échouer le dépôt
            logger.exception("Empreinte de %s non calculée au dépôt", media_id)

    async def _ensure(self, references: Sequence[uuid.UUID]) -> list[Fingerprint]:
        known = await self._fingerprints.many(references)
        out: list[Fingerprint] = []
        for media_id in dict.fromkeys(references):
            found = known.get(media_id)
            if found is None or found.engine != engine.ENGINE_VERSION:
                path = await self._media.stored_path(media_id)
                if path is None or not path.exists():
                    continue
                kind = (await self._media.get(media_id)).kind
                found = await anyio.to_thread.run_sync(_fingerprint, media_id, path, kind, limiter=LIMITER)
                await self._fingerprints.save(found)
            out.append(found)
        return out


def _fingerprint(media_id: uuid.UUID, path: Path, kind: MediaKind) -> Fingerprint:
    """L'empreinte d'un média de référence : le son d'un son ou d'une vidéo, l'image d'une photo ou d'une vidéo."""
    sound = b""
    if kind in (MediaKind.AUDIO, MediaKind.VIDEO):
        codes, times = engine.landmarks(engine.decode(path))
        if len(codes):
            sound = engine.pack({"codes": codes, "times": times})
    images: list[engine.ImageRef] = []
    ref = str(media_id)
    if kind is MediaKind.IMAGE:
        image = engine.read_image(path)
        described = engine.describe(ref, image) if image is not None else None
        images = [described] if described is not None else []
    elif kind is MediaKind.VIDEO:
        images = [d for at, frame in engine.video_frames(path) if (d := engine.describe(ref, frame, at)) is not None]
    return Fingerprint(media_id=media_id, engine=engine.ENGINE_VERSION, sound=sound, images=engine.pack_images(images))


def _compare(prints: list[Fingerprint], suspect: Path, kind: MediaKind) -> MatchOut | None:
    sounds = engine.SoundTable()
    pictures = engine.ImageTable()
    for fp in prints:
        if fp.sound:
            data = engine.unpack(fp.sound)
            sounds.add(str(fp.media_id), data["codes"], data["times"])
        pictures.refs.extend(engine.unpack_images(str(fp.media_id), fp.images))

    # Le son d'abord : il situe le passage repris à la seconde près.
    if kind in (MediaKind.AUDIO, MediaKind.VIDEO) and sounds.table:
        hit = engine.search_sound(sounds, suspect)
        if hit is not None and hit.found:
            return MatchOut(
                media_id=uuid.UUID(hit.ref),
                kind=MatchKind.SOUND,
                score=hit.votes,
                suspect_from=round(hit.suspect_from, 1),
                suspect_to=round(hit.suspect_to, 1),
                work_at=round(hit.work_at, 1),
                variant=VARIANTS.get(hit.variant, MatchVariant.NONE),
            )
    if not pictures.refs or kind is MediaKind.AUDIO:
        return None
    if kind is MediaKind.IMAGE:
        image = engine.read_image(suspect)
        frames = [(0.0, image)] if image is not None else []
    else:
        frames = engine.video_frames(suspect, limit=SUSPECT_FRAMES)
    deadline = time.monotonic() + BUDGET_S
    best: engine.ImageHit | None = None
    for at, frame in frames:
        if time.monotonic() > deadline:
            break
        found = pictures.search(frame)
        if found is not None and found.found and (best is None or found.inliers > best.inliers):
            found.suspect_at = at
            best = found
    if best is None:
        return None
    return MatchOut(
        media_id=uuid.UUID(best.ref),
        kind=MatchKind.IMAGE,
        score=best.inliers,
        suspect_from=best.suspect_at,
        suspect_to=best.suspect_at,
        work_at=best.ref_at,
        variant=MatchVariant.MIRROR if best.mirrored else MatchVariant.NONE,
    )

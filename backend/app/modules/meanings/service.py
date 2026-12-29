"""Le sens des œuvres : de quoi n'opposer dans l'arène que deux œuvres de même thème, et, dans « Pour toi », rapprocher
une œuvre de celles auxquelles le lecteur a donné de l'aura (ou de ses « pas pour moi »).

Le service de sens (`sens/`, SigLIP 2, sur la même machine) lit quelques images de l'œuvre (la photo,
les photos d'un carrousel, des images tirées d'une vidéo) et son texte (titre, description de l'image) ; il rend un
vecteur normé. Deux œuvres proches par le sens ont des vecteurs proches (cosinus). Rien ne quitte le serveur.
"""

import asyncio
import io
import tempfile
import uuid
from array import array
from pathlib import Path

import numpy as np
from PIL import Image, ImageOps
from sqlalchemy.ext.asyncio import AsyncSession

from app.core.config import Settings
from app.core.errors import NotFoundError
from app.modules.content.service import ContentService
from app.modules.meanings.client import SensClient
from app.modules.meanings.models import ContentMeaning
from app.modules.meanings.repository import MeaningRepository
from app.modules.media.service import MediaService
from app.shared.domains import ArtDomain

MOST_IMAGES = 4  # images lues par œuvre au plus (carrousel ou vidéo)
VIDEO_EVERY_S = 3.0
VIDEO_FRAMES = 3
SIDE = 384  # le service réduit à 224 px : inutile d'envoyer plus
TEXT_MAX = 300
RECENT_READ = 600  # les œuvres récentes dont le sens est lu (les candidats des fils en font partie)


def _jpeg(path: Path) -> bytes:
    with Image.open(path) as source:
        image = ImageOps.exif_transpose(source).convert("RGB")
    image.thumbnail((SIDE, SIDE))
    out = io.BytesIO()
    image.save(out, "JPEG", quality=88)
    return out.getvalue()


def pack(vector: list[float]) -> bytes:
    return array("f", vector).tobytes()


def unpack(data: bytes) -> tuple[float, ...]:
    values = array("f")
    values.frombytes(data)
    return tuple(values)


class MeaningService:
    def __init__(
        self,
        meanings: MeaningRepository,
        contents: ContentService,
        media: MediaService,
        client: SensClient,
    ) -> None:
        self._meanings = meanings
        self._contents = contents
        self._media = media
        self._client = client

    @classmethod
    def for_session(cls, session: AsyncSession, settings: Settings) -> "MeaningService":
        return cls(
            MeaningRepository(session),
            ContentService.for_session(session, settings),
            MediaService.for_session(session, settings),
            SensClient(settings.sens_url, settings.sens_timeout_s),
        )

    @property
    def enabled(self) -> bool:
        return self._client.enabled

    async def vectors(self, content_ids: list[uuid.UUID]) -> dict[uuid.UUID, tuple[float, ...]]:
        """Le sens de ces œuvres, pour celles qui en ont un."""
        rows = await self._meanings.many(content_ids)
        return {i: unpack(r.vector) for i, r in rows.items() if r.state == "pret" and r.vector}

    async def nearest(self, candidates: list[uuid.UUID], references: list[uuid.UUID]) -> dict[uuid.UUID, float]:
        """Pour chaque œuvre candidate qui a un sens, sa plus grande proximité (cosinus) avec l'une des œuvres de
        référence ; rien si aucune référence n'a de sens."""
        found = await self.vectors(list({*candidates, *references}))
        refs = [found[r] for r in references if r in found]
        cands = [c for c in candidates if c in found]
        if not refs or not cands:
            return {}
        best = (np.asarray([found[c] for c in cands], dtype=np.float32) @ np.asarray(refs, dtype=np.float32).T).max(1)
        return {c: float(v) for c, v in zip(cands, best, strict=True)}

    async def make(self, limit: int = 1) -> int:
        """Lit le sens des œuvres qui n'en ont pas encore : les récentes (celles des fils), puis les œuvres plus
        anciennes ouvertes aux battles, salon par salon ; rend combien ont été lues. Sans service : rien."""
        if not self.enabled:
            return 0
        lists = [[b for b in await self._contents.recent_briefs(RECENT_READ) if not b.battle_id]]
        lists += [await self._contents.battle_candidates(domain.value) for domain in ArtDomain]
        done = 0
        for briefs in lists:
            known = await self._meanings.many([b.id for b in briefs])
            for brief in briefs:
                if done >= limit:
                    return done
                if brief.id in known:
                    continue
                if await self._read(brief.id):
                    done += 1
                    known[brief.id] = ContentMeaning(content_id=brief.id)
                else:
                    return done  # le service ne répond pas : on réessaiera au prochain tour
        return done

    async def _read(self, content_id: uuid.UUID) -> bool:
        """Lit et garde le sens d'une œuvre ; faux si le service n'a pas répondu (rien n'est noté)."""
        try:
            work = await self._contents.get(content_id)
        except NotFoundError:
            return True
        text = " ".join(part for part in (work.title.strip(), work.alt_text.strip()) if part)[:TEXT_MAX]
        images: list[bytes] = []
        with tempfile.TemporaryDirectory() as folder:
            for media in work.gallery or [work.media]:
                if len(images) >= MOST_IMAGES:
                    break
                for path in await self._media.looks(media.id, Path(folder), VIDEO_EVERY_S, VIDEO_FRAMES):
                    if len(images) >= MOST_IMAGES:
                        break
                    try:
                        images.append(await asyncio.to_thread(_jpeg, path))
                    except OSError:
                        continue
        if not images and not text:
            await self._meanings.put(ContentMeaning(content_id=content_id, model="", state="echec"))
            return True
        read = await self._client.read(images, text)
        if read is None:
            return False
        await self._meanings.put(
            ContentMeaning(content_id=content_id, model=read.model[:60], state="pret", vector=pack(read.vector))
        )
        return True

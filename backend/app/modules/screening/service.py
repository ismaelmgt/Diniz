import asyncio
import tempfile
import uuid
from dataclasses import dataclass
from pathlib import Path

from sqlalchemy.ext.asyncio import AsyncSession

from app.core.config import Settings
from app.core.errors import NotFoundError
from app.core.usage import usage_book
from app.modules.content.schemas import ContentOut, ModerationState
from app.modules.content.service import ContentService
from app.modules.media.schemas import MediaOut
from app.modules.media.service import MediaService
from app.modules.moderation.schemas import ModerationAction
from app.modules.moderation.service import ModerationService
from app.modules.reports.schemas import ReportReason
from app.modules.screening import frames
from app.modules.screening.client import ScreeningClient
from app.modules.screening.gate import thresholds
from app.modules.screening.models import MediaScan
from app.modules.screening.repository import MediaScanRepository, ScreenedImageRepository
from app.modules.screening.rules import (
    LABELS,
    ORDER,
    Outcome,
    Thresholds,
    Verdict,
    judge,
    measures,
    rule,
    statement,
    worst,
)


@dataclass(frozen=True)
class Examined:
    """Ce que l'examen a vu d'une œuvre : son verdict, l'examen de chaque média à noter, et les images envoyées pour la
    première fois (par empreinte), à retenir pour ne jamais les renvoyer."""

    outcome: Outcome
    rows: list[MediaScan]
    fresh: dict[str, dict[str, float]]
    version: str


@dataclass(frozen=True)
class Trial:
    """Ce que l'examen à blanc a vu d'une œuvre : son verdict (`None` : l'examen n'a pas répondu) et ses plus hauts
    scores, de quoi voir celles qui passent de justesse sous un seuil."""

    work_id: uuid.UUID
    verdict: Verdict | None
    scores: dict[str, float]


class ScreeningService:
    """L'examen automatique. Avant qu'une œuvre paraisse, ses images (et des images tirées de ses vidéos) passent par
    les détecteurs ; le verdict s'applique sans personne : publiée, floutée derrière un avertissement, ou pas mise en
    ligne, par une décision motivée que l'auteur peut contester (une personne examine alors). Le même examen repasse
    sur les œuvres déjà publiées quand les détecteurs changent (audit de la base)."""

    def __init__(
        self,
        media: MediaService,
        contents: ContentService,
        moderation: ModerationService,
        scans: MediaScanRepository,
        seen: ScreenedImageRepository,
        settings: Settings,
    ) -> None:
        self._media = media
        self._contents = contents
        self._moderation = moderation
        self._scans = scans
        self._seen = seen
        self._settings = settings
        self._client = ScreeningClient(
            settings.sightengine_user,
            settings.sightengine_secret.get_secret_value(),
            settings.screening_timeout_s,
            settings.screening_rate,
            on_spend=lambda n: usage_book(settings).add("sightengine", n),
        )

    @classmethod
    def for_session(cls, session: AsyncSession, settings: Settings) -> "ScreeningService":
        return cls(
            MediaService.for_session(session, settings),
            ContentService.for_session(session, settings),
            ModerationService.for_session(session, settings),
            MediaScanRepository(session),
            ScreenedImageRepository(session),
            settings,
        )

    @property
    def enabled(self) -> bool:
        return self._client.enabled

    @property
    def _thresholds(self) -> Thresholds:
        return thresholds(self._settings)

    async def screen(self, media: list[MediaOut]) -> Outcome | None:
        """Le verdict d'une œuvre (sa pire image) ; chaque média examiné est noté, et chaque image envoyée retenue (elle
        ne repartira pas). `None` : l'examen ne répond pas."""
        examined = await self._examine(media)
        if examined is None:
            return None
        await self._scans.add_all(examined.rows)
        await self._seen.remember(examined.fresh, examined.version)
        return examined.outcome

    async def _examine(self, media: list[MediaOut]) -> Examined | None:
        """Passe les images d'une œuvre (et des images tirées de ses vidéos) par les détecteurs : son verdict (sa pire
        image) et, par média, l'examen à noter (verdict, plus hauts scores, classes). Une image déjà vue ne repart pas
        (voir frames.py). `None` : l'examen ne répond pas."""
        st = self._settings
        current = await self._client.version()
        if current is None:
            return None
        version = current[1]
        with tempfile.TemporaryDirectory() as folder:
            looks: dict[uuid.UUID, list[str]] = {}
            every, most = st.screening_video_every_s, st.screening_video_frames
            for m in media:
                looks[m.id] = [str(p) for p in await self._media.looks(m.id, Path(folder), every, most)]
            seen = await asyncio.to_thread(frames.plan, list(looks.values()))
            known = await self._seen.known(set(seen.fingerprints.values()), version)
            sent: dict[str, str] = {}  # empreinte → le fichier qui part
            for path, mark in seen.fingerprints.items():
                if path not in seen.same_as and mark not in known:
                    sent.setdefault(mark, path)
            scan = await self._client.scan(list(sent.values()))
        if scan is None:
            return None
        fresh = {mark: scan.scores.get(path, {}) for mark, path in sent.items()}
        by_mark = {**known, **fresh}

        def classes_of(path: str) -> dict[str, float]:
            return by_mark.get(seen.fingerprints[seen.same_as.get(path, path)], {})

        t = self._thresholds
        outcomes, rows = [], []
        for m in media:
            classes = [classes_of(p) for p in looks[m.id]]
            measured = [measures(c, t.art) for c in classes]
            outcome = worst([judge(s, t) for s in measured])
            top = {label: max((s[label] for s in measured), default=0.0) for label in LABELS}
            # Les classes brutes, gardées aussi : de quoi revoir les règles sans renvoyer les images.
            raw = {name: max(c.get(name, 0.0) for c in classes) for name in {n for c in classes for n in c}}
            rows.append(
                MediaScan(
                    media_id=m.id,
                    tool=scan.tool,
                    version=version,
                    verdict=outcome.verdict.value,
                    scores={**raw, **top},
                )
            )
            outcomes.append(outcome)
        return Examined(worst(outcomes), rows, fresh, version)

    async def scores_of(self, media_ids: list[uuid.UUID]) -> dict[str, float]:
        """Nos quatre mesures (sexuel, nudité, sang, image choquante) pour ces médias, au plus haut : ce que l'examen
        a vu, pour qu'une personne revoie sa décision."""
        top: dict[str, float] = {}
        for media_id in media_ids:
            scans = await self._scans.of_media(media_id)
            if not scans:
                continue
            for label in LABELS:
                value = float(scans[-1].scores.get(label, 0.0))
                top[label] = max(top.get(label, 0.0), value)
        return top

    async def dry_run(self) -> list[Trial]:
        """L'examen à blanc des œuvres déjà publiées : ce qu'il déciderait, sans rien décider ni noter (l'audit
        repassera). Pour régler les seuils sur de vraies œuvres avant d'allumer l'examen."""
        trials = []
        for brief in await self._contents.recent_briefs(100_000, with_replies=True):
            try:
                work = await self._contents.get(brief.id)
            except NotFoundError:
                continue
            examined = await self._examine(work.gallery)
            if examined is None:
                trials.append(Trial(work.id, None, {}))
                continue
            top = {label: max((r.scores.get(label, 0.0) for r in examined.rows), default=0.0) for label in LABELS}
            trials.append(Trial(work.id, examined.outcome.verdict, top))
        return trials

    async def settle(self, content_id: uuid.UUID, outcome: Outcome) -> None:
        """Le verdict d'une œuvre examinée, appliqué sans personne : elle sort de l'attente, publiée, floutée derrière
        un avertissement, ou retirée ; l'auteur est prévenu de toute décision et peut la contester."""
        _, state = await self._contents.for_moderation(content_id)
        if state is ModerationState.PENDING:
            await self._contents.set_moderation(content_id, None)
        if outcome.verdict is Verdict.CLEAR:
            return
        await self._moderation.automatic(
            content_id=content_id,
            action=ModerationAction.REMOVE if outcome.verdict is Verdict.REFUSED else ModerationAction.BLUR,
            reason=ReportReason.INAPPROPRIATE,
            rule=rule(outcome),
            statement=statement(outcome),
            warning=outcome.warning,
        )

    async def settle_pending(self, limit: int) -> int:
        """Examine les œuvres qui attendent (publiées sans passer par le studio : battles, appels, suites). Rend le
        nombre d'œuvres réglées ; s'arrête dès que l'examen ne répond plus (elles attendent alors le tour suivant)."""
        if not self.enabled:
            return 0
        done = 0
        for content_id in await self._contents.pending_ids():
            if done >= limit:
                break
            try:
                work, _ = await self._contents.for_moderation(content_id)
            except NotFoundError:
                # Illisible (son média a disparu : une suite ratée avant le 23 nov.) : rien à examiner, et elle ne
                # retient pas les autres. Elle reste en attente, donc invisible.
                continue
            outcome = await self.screen(work.gallery)
            if outcome is None:
                break
            await self.settle(content_id, outcome)
            done += 1
        return done

    async def audit(self, limit: int) -> int:
        """Réexamine des œuvres déjà publiées que la version actuelle des détecteurs n'a pas vues. Le verdict ne fait
        que durcir (flou, retrait), jamais lever ce qui est déjà décidé. Rend le nombre d'œuvres réexaminées."""
        if not self.enabled:
            return 0
        current = await self._client.version()
        if current is None:
            return 0
        version = current[1]
        done = 0
        for brief in await self._contents.recent_briefs(self._settings.feed_candidates, with_replies=True):
            if done >= limit:
                break
            try:
                work = await self._contents.get(brief.id)
            except NotFoundError:  # masquée, retirée ou en attente : pas un audit
                continue
            ids = {m.id for m in work.gallery}
            if await self._scans.scanned_with(list(ids), version) >= ids:
                continue
            outcome = await self.screen(work.gallery)
            if outcome is None:
                break
            done += 1
            if ORDER[outcome.verdict] > ORDER[self._level(work)]:
                await self.settle(work.id, outcome)
        return done

    @staticmethod
    def _level(work: ContentOut) -> Verdict:
        return Verdict.SENSITIVE if work.warning else Verdict.CLEAR

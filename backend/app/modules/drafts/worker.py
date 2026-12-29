"""Le travailleur de publication : il fait partir les programmées à l'heure dite, fabrique les publications dont les
médias sont arrivés, et fait le ménage. Une boucle dans le processus du serveur (asyncio), sans dépendance de plus."""

import asyncio
import contextlib
import logging
import uuid
from datetime import UTC, datetime, timedelta
from typing import Any

from app.core.config import Settings
from app.modules.drafts.service import DraftService
from app.modules.genesis.service import GenesisService
from app.modules.identity.service import IdentityService
from app.modules.notifications.service import NotificationService
from app.modules.protection.service import ProtectionService
from app.modules.screening.service import ScreeningService
from app.modules.streams.service import StreamService
from app.modules.voice.service import VoiceService

TICK = 3.0
CLEANUP_EVERY = timedelta(hours=1)
# Audit de la base par l'examen automatique : quelques œuvres déjà publiées, réexaminées à intervalles réguliers.
AUDIT_EVERY = timedelta(minutes=5)
# Les œuvres à protéger que le registre KHIS Rights n'a pas encore reçues.
PROTECTION_EVERY = timedelta(minutes=1)
# Les résumés du téléphone (aura reçue, œuvres des comptes suivis) dont c'est l'heure.
DIGEST_EVERY = timedelta(minutes=1)
# Les directs : qui n'a plus le droit de regarder sort de la salle ; le direct d'un compte suspendu se ferme.
STREAMS_EVERY = timedelta(minutes=1)
_log = logging.getLogger("diniz.publication")


async def process_soon(app: Any, draft_id: uuid.UUID) -> None:
    """Juste après « Publier » (ou un envoi fini) : sans attendre le prochain tour du travailleur."""
    settings: Settings = app.state.settings
    async for session in app.state.database.session():
        await DraftService.for_session(session, settings).process(draft_id)


async def run(app: Any) -> None:
    settings: Settings = app.state.settings
    last_cleanup = datetime.min.replace(tzinfo=UTC)
    last_audit = datetime.min.replace(tzinfo=UTC)
    last_protection = datetime.min.replace(tzinfo=UTC)
    last_digest = datetime.min.replace(tzinfo=UTC)
    last_streams = datetime.min.replace(tzinfo=UTC)
    while True:
        now = datetime.now(UTC)
        try:
            async for session in app.state.database.session():
                service = DraftService.for_session(session, settings)
                await service.tick(now)
                # Les appels qui sonnent depuis 45 s sont manqués.
                voice = VoiceService.for_session(session, settings, app.state.live, app.state.push)
                await voice.expire()
                if now - last_cleanup >= CLEANUP_EVERY:
                    await service.cleanup(now)
                    await voice.forget_closed_sessions()
                    # Les stories simples de plus de 24 h, les vignettes des directs finis, les codes mail expirés.
                    await GenesisService.for_session(session, settings).expire_simple(now)
                    await StreamService.for_session(session, settings).forget_snapshots()
                    await IdentityService.for_session(session).forget_email_codes(now)
                    last_cleanup = now
                # Les œuvres en attente d'examen (publiées hors du studio), puis l'audit de la base.
                screening = ScreeningService.for_session(session, settings)
                if screening.enabled:
                    await screening.settle_pending(20)
                    if now - last_audit >= AUDIT_EVERY:
                        await screening.audit(settings.screening_audit_batch)
                        last_audit = now
                if now - last_streams >= STREAMS_EVERY:
                    await StreamService.for_session(session, settings).sweep()
                    last_streams = now
                if now - last_protection >= PROTECTION_EVERY:
                    await ProtectionService.for_session(session, settings).retry()
                    last_protection = now
            if now - last_digest >= DIGEST_EVERY:
                await app.state.push.digests(now)
                last_digest = now
            # Le dimanche à 17 h UTC (18 h à Paris l'hiver) : le résumé de la semaine par mail, une fois par semaine.
            # La semaine envoyée est notée en base : un redémarrage dans l'heure ne le renvoie pas.
            week = now.isocalendar()[:2]
            if now.weekday() == 6 and now.hour == 17 and getattr(app.state, "weekly_mail_week", None) != week:
                app.state.weekly_mail_week = week
                async for session in app.state.database.session():
                    await NotificationService.for_session(session).weekly_mails(now)
        except Exception:
            _log.exception("Tour du travailleur de publication interrompu")
        await asyncio.sleep(TICK)


@contextlib.asynccontextmanager
async def running(app: Any) -> Any:
    task = asyncio.create_task(run(app))
    try:
        yield
    finally:
        task.cancel()
        with contextlib.suppress(asyncio.CancelledError):
            await task

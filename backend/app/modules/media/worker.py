"""Le fabricant des versions légères : une boucle à part du travailleur de publication, pour qu'un long encodage
vidéo ne retarde ni les publications programmées ni les appels. Un média à la fois ; au repos, un coup d'œil toutes
les quelques secondes. Les nouveaux médias passent d'abord, puis le rattrapage des anciens, sans rien à lancer."""

import asyncio
import contextlib
import logging
from typing import Any

from app.core.config import Settings
from app.modules.media.service import MediaService

IDLE = 5.0
_log = logging.getLogger("diniz.media")


async def run(app: Any) -> None:
    settings: Settings = app.state.settings
    while True:
        done = 0
        try:
            async for session in app.state.database.session():
                done = await MediaService.for_session(session, settings).make_renditions(1)
        except Exception:
            _log.exception("Tour du fabricant de versions légères interrompu")
        await asyncio.sleep(0.2 if done else IDLE)


@contextlib.asynccontextmanager
async def running(app: Any) -> Any:
    task = asyncio.create_task(run(app))
    try:
        yield
    finally:
        task.cancel()
        with contextlib.suppress(asyncio.CancelledError):
            await task

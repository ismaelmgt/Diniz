"""Le lecteur de sens : une boucle à part, comme les versions légères. Une œuvre à la fois ; au repos, un coup d'œil
toutes les quelques dizaines de secondes. Sans service de sens (`DINIZ_SENS_URL` vide), il ne fait rien."""

import asyncio
import contextlib
import logging
from typing import Any

from app.core.config import Settings
from app.modules.meanings.service import MeaningService

IDLE = 30.0
_log = logging.getLogger("diniz.meanings")


async def run(app: Any) -> None:
    settings: Settings = app.state.settings
    while True:
        done = 0
        try:
            async for session in app.state.database.session():
                done = await MeaningService.for_session(session, settings).make(1)
        except Exception:
            _log.exception("Tour du lecteur de sens interrompu")
        await asyncio.sleep(0.1 if done else IDLE)


@contextlib.asynccontextmanager
async def running(app: Any) -> Any:
    if not app.state.settings.sens_url:
        yield
        return
    task = asyncio.create_task(run(app))
    try:
        yield
    finally:
        task.cancel()
        with contextlib.suppress(asyncio.CancelledError):
            await task

"""Le stock de l'arène : une boucle à part, comme le lecteur de sens. Chaque minute, pour chaque salon ouvert, Diniz
revoit les duels en préparation au rythme de ceux qui jugent (voir `rules.arena_want`) : lire l'arène ne fait plus
que lire."""

import asyncio
import contextlib
import logging
from typing import Any

from app.core.config import Settings
from app.modules.battles import rules as duel_rules
from app.modules.battles.service import BattleService
from app.shared.domains import ArtDomain

_log = logging.getLogger("diniz.arena")


async def run(app: Any) -> None:
    settings: Settings = app.state.settings
    while True:
        domains = settings.open_domains or [d.value for d in ArtDomain]
        for domain in domains:
            try:
                async for session in app.state.database.session():
                    await BattleService.for_session(session, settings).arena_tick(domain)
            except Exception:
                _log.exception("Stock de l'arène interrompu (%s)", domain)
        await asyncio.sleep(duel_rules.ARENA_TICK_EVERY.total_seconds())


@contextlib.asynccontextmanager
async def running(app: Any) -> Any:
    task = asyncio.create_task(run(app))
    try:
        yield
    finally:
        task.cancel()
        with contextlib.suppress(asyncio.CancelledError):
            await task

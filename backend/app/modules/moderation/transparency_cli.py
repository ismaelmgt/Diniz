"""Exporter le rapport de transparence d'une période (DSA, art. 15 et 24), depuis le serveur.

    python -m app.modules.moderation.transparency_cli 2026-01-01 2027-01-01 > rapport-2026.json

La période est [début, fin[, en UTC. Le fichier ne contient que des comptes : aucun nom, aucun identifiant,
aucun contenu. La liste `to_complete` dit ce qu'il faut ajouter à la main avant de le publier.
La base est celle de `DINIZ_DATABASE_URL` (voir app/core/config.py).
"""

import argparse
import asyncio
from collections.abc import Sequence
from datetime import UTC, datetime

from app.core.config import get_settings
from app.core.db import Database
from app.core.errors import DomainError
from app.modules.moderation.service import ModerationService


def _day(value: str) -> datetime:
    return datetime.fromisoformat(value).replace(tzinfo=UTC)


async def run(since: datetime, until: datetime, database: Database) -> str:
    try:
        async for session in database.session():
            report = await ModerationService.for_session(session, get_settings()).transparency(since, until)
            return report.model_dump_json(indent=2)
        return ""
    finally:
        await database.dispose()


def main(argv: Sequence[str] | None = None) -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("since", type=_day, help="Début, inclus (AAAA-MM-JJ)")
    parser.add_argument("until", type=_day, help="Fin, exclue (AAAA-MM-JJ)")
    args = parser.parse_args(argv)
    try:
        print(asyncio.run(run(args.since, args.until, Database(get_settings().database_url))))
    except DomainError as error:
        raise SystemExit(error.message) from error


if __name__ == "__main__":
    main()

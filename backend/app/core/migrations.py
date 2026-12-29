"""Mettre la base à la version du code (migrations Alembic, dans migrations/versions/).

    python -m app.core.migrations           met à jour la base de DINIZ_DATABASE_URL
    python -m app.core.migrations --check   dit seulement si elle est à jour (code 1 sinon)

Une base créée avant les migrations (tables faites par create_all, sans table alembic_version) est d'abord marquée
à la version de départ, BASELINE, dont la structure est la sienne.
"""

import argparse
import asyncio
from collections.abc import Sequence
from pathlib import Path

from alembic import command
from alembic.config import Config
from alembic.runtime.migration import MigrationContext
from alembic.script import ScriptDirectory
from sqlalchemy import inspect
from sqlalchemy.engine import Connection
from sqlalchemy.ext.asyncio import create_async_engine

from app.core.config import get_settings

BASELINE = "0001"
MIGRATIONS = Path(__file__).resolve().parents[2] / "migrations"


def _config(connection: Connection) -> Config:
    config = Config()
    config.set_main_option("script_location", str(MIGRATIONS))
    config.attributes["connection"] = connection
    return config


def head() -> str:
    """La dernière version écrite."""
    config = Config()
    config.set_main_option("script_location", str(MIGRATIONS))
    revision = ScriptDirectory.from_config(config).get_current_head()
    assert revision is not None
    return revision


def current(connection: Connection) -> str | None:
    """La version de la base (None : jamais migrée)."""
    return MigrationContext.configure(connection).get_current_revision()


def upgrade_to_head(connection: Connection) -> None:
    """Applique les migrations qui manquent ; marque d'abord une base d'avant les migrations."""
    tables = set(inspect(connection).get_table_names())
    config = _config(connection)
    if tables and "alembic_version" not in tables:
        command.stamp(config, BASELINE)
    command.upgrade(config, "head")


async def _run(url: str, check: bool) -> int:
    engine = create_async_engine(url)
    try:
        async with engine.begin() as connection:
            before = await connection.run_sync(current)
            if check:
                print(f"base : {before or 'jamais migrée'} · code : {head()}")
                return 0 if before == head() else 1
            await connection.run_sync(upgrade_to_head)
            after = await connection.run_sync(current)
        print(f"base : {before or 'jamais migrée'} → {after}")
        return 0
    finally:
        await engine.dispose()


def main(argv: Sequence[str] | None = None) -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--check", action="store_true", help="dire seulement si la base est à jour")
    args = parser.parse_args(argv)
    raise SystemExit(asyncio.run(_run(get_settings().database_url, args.check)))


if __name__ == "__main__":
    main()

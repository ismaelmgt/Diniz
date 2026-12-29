"""Les migrations suivent le code : une base migrée a exactement la structure des models.py.

Si ce test échoue après un changement dans un models.py, il manque une migration :
    uv run alembic revision --autogenerate -m "ce qui change"
puis relire le fichier créé dans migrations/versions/.
"""

from pathlib import Path

from alembic import command
from alembic.autogenerate import compare_metadata
from alembic.runtime.migration import MigrationContext
from sqlalchemy import Connection, inspect, text

import app.main  # noqa: F401  (charge toutes les tables)
from app.core.db import Base, Database
from app.core.migrations import BASELINE, _config, current, head


def _differences(connection: Connection) -> list[object]:
    context = MigrationContext.configure(connection, opts={"compare_type": False})
    return list(compare_metadata(context, Base.metadata))


async def test_a_new_database_migrated_matches_the_code(tmp_path: Path) -> None:
    database = Database(f"sqlite+aiosqlite:///{tmp_path / 'neuve.db'}")
    await database.upgrade()
    async with database.engine.connect() as connection:
        assert await connection.run_sync(current) == head()
        assert await connection.run_sync(_differences) == []
    await database.dispose()


async def test_a_database_from_before_migrations_is_taken_over_without_loss(tmp_path: Path) -> None:
    """Une base faite par create_all (les serveurs d'avant) est marquée à la version de départ ; rien n'est perdu."""
    database = Database(f"sqlite+aiosqlite:///{tmp_path / 'ancienne.db'}")
    # La structure des serveurs d'avant : celle de la version de départ, sans la table des versions.
    async with database.engine.begin() as connection:
        await connection.run_sync(lambda c: command.upgrade(_config(c), BASELINE))
        await connection.execute(text("DROP TABLE alembic_version"))
    async with database.engine.begin() as connection:
        await connection.execute(
            text(
                "INSERT INTO identity_accounts (id, handle, display_name, verified, failed_logins, is_private, "
                "challenge_policy, created_at, avatar_url, bio, pronouns, links, pinned) VALUES "
                "('00000000000000000000000000000001', 'avant', 'Avant', 0, 0, 0, 'everyone', "
                "'2026-11-23 10:00:00', '', '', '', '[]', '[]')"
            )
        )
    await database.upgrade()
    async with database.engine.connect() as connection:
        assert await connection.run_sync(current) == head()
        assert "alembic_version" in await connection.run_sync(lambda c: inspect(c).get_table_names())
        handles = (await connection.execute(text("SELECT handle FROM identity_accounts"))).scalars().all()
        assert handles == ["avant"]
    await database.dispose()


async def test_upgrading_twice_changes_nothing(tmp_path: Path) -> None:
    database = Database(f"sqlite+aiosqlite:///{tmp_path / 'deux-fois.db'}")
    await database.upgrade()
    await database.upgrade()
    async with database.engine.connect() as connection:
        assert await connection.run_sync(current) == head()
    await database.dispose()
    assert BASELINE == "0001"

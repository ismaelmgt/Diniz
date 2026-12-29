"""Environnement des migrations Alembic : toutes les tables de DINIZ, sur la base de DINIZ_DATABASE_URL.

Lancé par `alembic …` (ligne de commande) ou par app.core.migrations, qui lui passe sa connexion.
"""

import asyncio
import importlib
import pkgutil
from logging.config import fileConfig
from typing import Any

from alembic import context
from alembic.autogenerate.api import AutogenContext
from sqlalchemy import pool
from sqlalchemy.engine import Connection
from sqlalchemy.ext.asyncio import create_async_engine

import app.modules
from app.core.config import get_settings
from app.core.db import Base, UTCDateTime

# Toutes les tables : chaque module déclare les siennes dans son models.py (certains modules n'en ont pas).
for found in pkgutil.iter_modules(app.modules.__path__):
    name = f"app.modules.{found.name}.models"
    try:
        importlib.import_module(name)
    except ModuleNotFoundError as missing:
        if missing.name != name:
            raise

config = context.config
if config.config_file_name and not config.attributes.get("connection"):
    fileConfig(config.config_file_name, disable_existing_loggers=False)


def render_item(type_: str, obj: Any, autogen_context: AutogenContext) -> str | bool:
    """Les dates en UTC s'écrivent comme une date avec fuseau : une migration ne dépend pas du code de l'app."""
    if type_ == "type" and isinstance(obj, UTCDateTime):
        return "sa.DateTime(timezone=True)"
    return False


def configure(**options: Any) -> None:
    context.configure(
        target_metadata=Base.metadata,
        # SQLite modifie mal une table existante : Alembic la recopie (« batch »).
        render_as_batch=True,
        # SQLite ne garde pas les types exacts (Uuid → CHAR…) : on compare tables, colonnes et index, pas les types.
        compare_type=False,
        render_item=render_item,
        **options,
    )


def run_on(connection: Connection) -> None:
    configure(connection=connection)
    with context.begin_transaction():
        context.run_migrations()


async def run_on_url(url: str) -> None:
    engine = create_async_engine(url, poolclass=pool.NullPool)
    async with engine.connect() as connection:
        await connection.run_sync(run_on)
        await connection.commit()
    await engine.dispose()


url = config.get_main_option("sqlalchemy.url") or get_settings().database_url
if context.is_offline_mode():
    configure(url=url, literal_binds=True)
    with context.begin_transaction():
        context.run_migrations()
elif (shared := config.attributes.get("connection")) is not None:
    run_on(shared)
else:
    asyncio.run(run_on_url(url))

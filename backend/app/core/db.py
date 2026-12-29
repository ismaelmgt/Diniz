from collections.abc import AsyncIterator
from datetime import UTC, datetime
from typing import Any

from sqlalchemy import DateTime, Dialect, event
from sqlalchemy.ext.asyncio import AsyncEngine, AsyncSession, async_sessionmaker, create_async_engine
from sqlalchemy.orm import DeclarativeBase
from sqlalchemy.types import TypeDecorator

from app.core.migrations import upgrade_to_head


class UTCDateTime(TypeDecorator[datetime]):
    """Date toujours renvoyée en UTC avec fuseau (SQLite le perd, les clients générés l'exigent)."""

    impl = DateTime(timezone=True)
    cache_ok = True

    def process_bind_param(self, value: datetime | None, dialect: Dialect) -> datetime | None:
        if value is not None and value.tzinfo is None:
            raise ValueError("Date sans fuseau horaire refusée.")
        return value

    def process_result_value(self, value: datetime | None, dialect: Dialect) -> datetime | None:
        if value is not None and value.tzinfo is None:
            return value.replace(tzinfo=UTC)
        return value


class Base(DeclarativeBase):
    """Base des tables : chaque module déclare les siennes dans son models.py."""


class Database:
    def __init__(self, url: str, **engine_options: Any) -> None:
        self.engine: AsyncEngine = create_async_engine(url, **engine_options)
        self.sessions = async_sessionmaker(self.engine, expire_on_commit=False)
        # Les notifications poussées vers les téléphones (le Pusher du module voice), posées par `create_app` : chaque
        # session les porte (`session.info["push"]`), pour que l'activité les fasse partir d'où qu'elle soit écrite.
        self.push: Any = None
        # L'envoi des mails (`app.core.mail`), posé de même : `session.info["mail"]`.
        self.mail: Any = None
        if url.startswith("sqlite") and ":memory:" not in url:
            # Journal WAL : on lit pendant qu'on écrit (le fil reste servi pendant une publication). Réglage gardé
            # par le fichier de la base ; une sauvegarde par l'API de SQLite reste cohérente.
            @event.listens_for(self.engine.sync_engine, "connect")
            def _wal(connection: Any, _record: Any) -> None:
                cursor = connection.cursor()
                cursor.execute("PRAGMA journal_mode=WAL")
                cursor.execute("PRAGMA synchronous=NORMAL")
                cursor.close()

    async def session(self) -> AsyncIterator[AsyncSession]:
        async with self.sessions() as session:
            session.info["push"] = self.push
            session.info["mail"] = self.mail
            yield session

    async def create_all(self) -> None:
        """Création directe des tables, pour les tests seulement (les vraies bases passent par les migrations)."""
        async with self.engine.begin() as conn:
            await conn.run_sync(Base.metadata.create_all)

    async def upgrade(self) -> None:
        """Met la base à la version du code : applique les migrations Alembic qui manquent."""
        async with self.engine.begin() as conn:
            await conn.run_sync(upgrade_to_head)

    async def dispose(self) -> None:
        await self.engine.dispose()

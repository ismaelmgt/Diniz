from collections.abc import AsyncIterator
from contextlib import asynccontextmanager
from pathlib import Path
from typing import Any

from fastapi import FastAPI
from fastapi.staticfiles import StaticFiles
from pydantic import BaseModel

from app.core.attempts import Attempts
from app.core.config import Settings, get_settings
from app.core.db import Database
from app.core.errors import install_error_handlers
from app.core.i18n import LanguageMiddleware
from app.core.live import LiveHub
from app.core.mail import mailer_of
from app.modules.account.api import router as account_router
from app.modules.account.service import AccountService
from app.modules.atelier.api import ready_router as atelier_ready_router
from app.modules.atelier.api import router as atelier_router
from app.modules.aura.api import router as aura_router
from app.modules.battles import worker as arena_worker
from app.modules.battles.api import router as battles_router
from app.modules.calls.api import router as calls_router
from app.modules.catalog.api import router as catalog_router
from app.modules.collab_access.api import router as collab_router
from app.modules.content.api import credits_router
from app.modules.content.api import router as content_router
from app.modules.content.service import ContentService
from app.modules.drafts import worker as publication_worker
from app.modules.drafts.api import me_router as my_drafts_router
from app.modules.drafts.api import router as drafts_router
from app.modules.echo.api import creators_router as echo_creators_router
from app.modules.echo.api import me_router as echo_me_router
from app.modules.echo.api import router as echo_router
from app.modules.echo.service import EchoService
from app.modules.feed.api import router as feed_router
from app.modules.follows.api import me_router as follow_requests_router
from app.modules.follows.api import router as follows_router
from app.modules.genesis.api import router as genesis_router
from app.modules.identity.api import router as identity_router
from app.modules.identity.api import sessions_router
from app.modules.imports.api import router as imports_router
from app.modules.legal.api import router as legal_router
from app.modules.licences.api import contents_router as licence_contents_router
from app.modules.licences.api import me_router as my_licences_router
from app.modules.licences.api import router as licences_router
from app.modules.meanings import worker as meanings_worker
from app.modules.media import worker as renditions_worker
from app.modules.media.api import router as media_router
from app.modules.media.api import uploads_router
from app.modules.mentions.api import router as mentions_router
from app.modules.messages.api import live_router
from app.modules.messages.api import me_router as my_messages_router
from app.modules.messages.api import router as messages_router
from app.modules.moderation.api import router as moderation_router
from app.modules.monitoring.api import router as monitoring_router
from app.modules.music.api import router as music_router
from app.modules.notifications.api import router as notifications_router
from app.modules.places.api import router as places_router
from app.modules.profiles.api import me_router as my_profile_router
from app.modules.profiles.api import router as profiles_router
from app.modules.projects.api import pro_router
from app.modules.projects.api import router as projects_router
from app.modules.protection.api import router as protection_router
from app.modules.reports.api import router as reports_router
from app.modules.salons.api import router as salons_router
from app.modules.saves.api import router as saves_router
from app.modules.saves.service import SaveService
from app.modules.signals.api import router as signals_router
from app.modules.sounds.api import router as sounds_router
from app.modules.stats.api import router as stats_router
from app.modules.store.api import router as store_router
from app.modules.store.google import GooglePlay
from app.modules.streams.api import router as streams_router
from app.modules.voice.api import badge_router, devices_router
from app.modules.voice.api import router as voice_router
from app.modules.voice.push import Pusher
from app.modules.works.api import router as works_router


class HealthOut(BaseModel):
    status: str
    version: str


def _mark_binary_uploads(node: Any) -> None:
    """OpenAPI 3.1 décrit un fichier par `contentMediaType`.

    On ajoute `format: binary`, que comprennent tous les générateurs de clients.
    """
    if isinstance(node, dict):
        if node.get("type") == "string" and "contentMediaType" in node and "format" not in node:
            node["format"] = "binary"
        for value in node.values():
            _mark_binary_uploads(value)
    elif isinstance(node, list):
        for value in node:
            _mark_binary_uploads(value)


def _drop_number_defaults(node: Any) -> None:
    """Un nombre décimal facultatif garde sa valeur par défaut côté serveur, mais pas dans le contrat.

    Le générateur Kotlin écrit `kotlin.Double("0")`, qui ne compile pas ; facultatif suffit aux clients.
    """
    if isinstance(node, dict):
        if node.get("type") == "number" and "default" in node:
            del node["default"]
        for value in node.values():
            _drop_number_defaults(value)
    elif isinstance(node, list):
        for value in node:
            _drop_number_defaults(value)


def _simplify_optional_parameters(schema: dict[str, Any]) -> None:
    """Un paramètre facultatif `X | None` sort en `anyOf: [X, null]`, que swift-openapi-generator ignore.

    Comme il est déjà facultatif (`required: false`), on le décrit simplement par `X`.
    """
    for path in schema.get("paths", {}).values():
        for operation in path.values():
            for parameter in operation.get("parameters", []):
                variants = parameter.get("schema", {}).get("anyOf")
                if parameter.get("required") or not variants:
                    continue
                kept = [v for v in variants if v.get("type") != "null"]
                if len(kept) == 1:
                    extra = {k: v for k, v in parameter["schema"].items() if k != "anyOf"}
                    parameter["schema"] = {**kept[0], **extra}


def create_app(settings: Settings | None = None, database: Database | None = None) -> FastAPI:
    settings = settings or get_settings()
    db = database or Database(settings.database_url, pool_pre_ping=True)

    @asynccontextmanager
    async def lifespan(_: FastAPI) -> AsyncIterator[None]:
        if settings.environment == "development":
            # En développement, la base suit le code au démarrage. En production, c'est la mise à jour du serveur
            # qui applique les migrations, après une sauvegarde.
            await db.upgrade()
        elif settings.environment == "test":
            await db.create_all()
        async for session in db.session():
            await AccountService.for_session(session, settings).purge()
            # L'infini est devenu le fil d'un seul artiste : les anciennes réponses d'autres comptes en sortent.
            await ContentService.for_session(session, settings).detach_foreign_replies()
            # Une œuvre de l'infini s'enregistre comme les autres : les anciens échos enregistrés y sont versés.
            await EchoService.for_session(session, settings).hand_over_saves(SaveService.for_session(session, settings))
        if settings.environment == "test":
            yield
        else:
            # Programmées, publications en attente de leurs médias, ménage : le travailleur tourne avec le serveur.
            # À côté, dans leurs propres boucles : les versions légères des médias (qualité selon le réseau) et la
            # lecture du sens des œuvres ouvertes aux battles (si le service de sens est là), le stock de l'arène.
            async with (
                publication_worker.running(app),
                renditions_worker.running(app),
                meanings_worker.running(app),
                arena_worker.running(app),
            ):
                yield
        await app.state.push.close()
        await db.dispose()

    app = FastAPI(title="DINIZ API", version=settings.api_version, lifespan=lifespan)
    app.state.database = db
    app.state.settings = settings
    # Les connexions temps réel de l'app (messagerie) : une seule instance du serveur pour l'instant.
    app.state.live = LiveHub()
    # Les notifications poussées vers les iPhone (APNs) : éteintes sans leurs réglages.
    app.state.push = Pusher(db, settings)
    db.push = app.state.push
    # Les mails (codes, sécurité, modération…) : Brevo ou le serveur d'envoi réglé ; le journal en développement.
    db.mail = mailer_of(settings)
    # Le frein des essais de connexion, de code de secours et d'inscription (en mémoire).
    app.state.attempts = Attempts()
    # Google Play (achats sur Android) : éteint sans le compte de service (DINIZ_GOOGLE_PLAY_KEY_PATH).
    app.state.google_play = GooglePlay(settings)
    app.dependency_overrides[get_settings] = lambda: settings
    install_error_handlers(app)
    app.add_middleware(LanguageMiddleware)

    @app.get("/v1/health", operation_id="health", tags=["systeme"], summary="État du service")
    async def health() -> HealthOut:
        return HealthOut(status="ok", version=settings.api_version)

    app.include_router(catalog_router)
    app.include_router(identity_router)
    app.include_router(sessions_router)
    app.include_router(media_router)
    app.include_router(uploads_router)
    app.include_router(drafts_router)
    app.include_router(my_drafts_router)
    app.include_router(content_router)
    app.include_router(credits_router)
    app.include_router(aura_router)
    app.include_router(feed_router)
    app.include_router(battles_router)
    app.include_router(salons_router)
    app.include_router(calls_router)
    app.include_router(signals_router)
    app.include_router(profiles_router)
    app.include_router(my_profile_router)
    app.include_router(follows_router)
    app.include_router(follow_requests_router)
    app.include_router(stats_router)
    app.include_router(imports_router)
    app.include_router(notifications_router)
    app.include_router(works_router)
    app.include_router(account_router)
    app.include_router(reports_router)
    app.include_router(moderation_router)
    app.include_router(projects_router)
    app.include_router(atelier_router)
    app.include_router(atelier_ready_router)
    app.include_router(protection_router)
    app.include_router(legal_router)
    app.include_router(monitoring_router)
    app.include_router(pro_router)
    app.include_router(places_router)
    app.include_router(saves_router)
    app.include_router(genesis_router)
    app.include_router(music_router)
    app.include_router(sounds_router)
    app.include_router(mentions_router)
    app.include_router(echo_router)
    app.include_router(echo_me_router)
    app.include_router(echo_creators_router)
    app.include_router(messages_router)
    app.include_router(my_messages_router)
    app.include_router(live_router)
    app.include_router(streams_router)
    app.include_router(voice_router)
    app.include_router(devices_router)
    app.include_router(badge_router)
    app.include_router(collab_router)
    app.include_router(store_router)
    app.include_router(licence_contents_router)
    app.include_router(licences_router)
    app.include_router(my_licences_router)
    default_openapi = app.openapi

    def openapi() -> dict[str, Any]:
        if app.openapi_schema is None:
            schema = default_openapi()
            _mark_binary_uploads(schema)
            _simplify_optional_parameters(schema)
            _drop_number_defaults(schema)
            app.openapi_schema = schema
        return app.openapi_schema

    app.openapi = openapi  # type: ignore[method-assign]

    # Fichiers des médias, avec prise en charge des requêtes Range (avance rapide dans les vidéos).
    Path(settings.media_dir).mkdir(parents=True, exist_ok=True)
    app.mount(settings.media_url_path, StaticFiles(directory=settings.media_dir), name="media")
    return app

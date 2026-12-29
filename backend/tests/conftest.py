import io
from collections.abc import AsyncIterator, Awaitable, Callable
from pathlib import Path

import pytest
from httpx import ASGITransport, AsyncClient
from PIL import Image
from sqlalchemy.pool import StaticPool

from app.core.config import Settings
from app.core.db import Database
from app.main import create_app


def pixel(image: Image.Image, at: tuple[int, int]) -> tuple[int, ...]:
    """Les composantes (rouge, vert, bleu…) d'un point d'une image en couleurs."""
    value = image.getpixel(at)
    assert isinstance(value, tuple)
    return value


def _memory_db() -> Database:
    return Database("sqlite+aiosqlite:///:memory:", connect_args={"check_same_thread": False}, poolclass=StaticPool)


@pytest.fixture
def database() -> Database:
    return _memory_db()


@pytest.fixture
def settings(tmp_path: Path) -> Settings:
    # Jamais le backend/.env du développeur : ses clés (Sightengine, Openverse) allumeraient de vrais services.
    # Collab ouvert à tous : les essais des projets et de l'atelier ne passent pas par l'abonnement. Ceux du verrou de
    # Collab (test_collab_access.py) le ferment.
    return Settings(
        _env_file=None,
        environment="test",
        accounts_verified_by_default=True,
        media_dir=str(tmp_path / "media"),
        collab_free_for_all=True,
        licences_open=True,
        # Les comptes de test se créent sans e-mail ; l'inscription avec e-mail a ses essais (test_email.py).
        signup_requires_email=False,
    )


@pytest.fixture
async def client(database: Database, settings: Settings) -> AsyncIterator[AsyncClient]:
    app = create_app(settings, database)
    await database.create_all()
    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as http:
        yield http
    await database.dispose()


SignUp = Callable[[str], Awaitable[dict[str, str]]]
# Mot de passe des comptes de test (valeur de test, jamais un vrai mot de passe).
TEST_PASSWORD = "phrase de test assez longue"


@pytest.fixture
def sign_up(client: AsyncClient) -> SignUp:
    """Crée un compte et renvoie l'en-tête d'autorisation correspondant."""

    async def _sign_up(handle: str) -> dict[str, str]:
        response = await client.post(
            "/v1/accounts", json={"handle": handle, "display_name": handle.title(), "password": TEST_PASSWORD}
        )
        assert response.status_code == 201
        return {"Authorization": f"Bearer {response.json()['access_token']}"}

    return _sign_up


def png_bytes(color: tuple[int, int, int] = (18, 50, 47), size: tuple[int, int] = (120, 80)) -> bytes:
    buffer = io.BytesIO()
    Image.new("RGB", size, color).save(buffer, format="PNG")
    return buffer.getvalue()


async def upload_image(client: AsyncClient, headers: dict[str, str], color: tuple[int, int, int] = (18, 50, 47)) -> str:
    response = await client.post(
        "/v1/media", files={"file": ("oeuvre.png", png_bytes(color), "image/png")}, headers=headers
    )
    assert response.status_code == 201, response.text
    return str(response.json()["id"])

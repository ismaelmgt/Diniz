from httpx import ASGITransport, AsyncClient

from app.core.config import Settings
from app.core.db import Database
from app.main import create_app
from tests.conftest import TEST_PASSWORD, SignUp


async def test_health(client: AsyncClient) -> None:
    response = await client.get("/v1/health")
    assert response.status_code == 200
    assert response.json()["status"] == "ok"


async def test_domains_listed_in_display_order(client: AsyncClient) -> None:
    response = await client.get("/v1/domains")
    assert [d["label"] for d in response.json()] == [
        "Cinéma",
        "Musique",
        "Photo",
        "Danse",
        "Théâtre",
        "Écriture",
        "Peinture",
        "Illustration",
        "Street art",
        "Art numérique",
        "Mode",
        "Artisanat",
        "Architecture",
        "Société",
    ]


async def test_only_open_domains_are_listed() -> None:
    app = create_app(
        Settings(environment="test", open_domains=["musique", "cinema"], signup_requires_email=False),
        Database("sqlite+aiosqlite:///:memory:"),
    )
    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as http:
        response = await http.get("/v1/domains")
    assert [d["id"] for d in response.json()] == ["musique", "cinema"]


def test_unknown_open_domain_is_rejected() -> None:
    import pytest
    from pydantic import ValidationError

    with pytest.raises(ValidationError):
        Settings(open_domains=["sculpture"], signup_requires_email=False)


async def test_account_creation_returns_a_token_shown_once(client: AsyncClient) -> None:
    created = await client.post(
        "/v1/accounts", json={"handle": "nadia.films", "display_name": "Nadia", "password": TEST_PASSWORD}
    )
    assert created.status_code == 201
    body = created.json()
    assert len(body["access_token"]) >= 40
    me = await client.get("/v1/accounts/me", headers={"Authorization": f"Bearer {body['access_token']}"})
    assert me.json()["handle"] == "nadia.films"
    public = await client.get(f"/v1/accounts/{body['account']['id']}")
    assert "access_token" not in public.json()


async def test_me_requires_a_valid_token(client: AsyncClient) -> None:
    assert (await client.get("/v1/accounts/me")).status_code == 401
    assert (await client.get("/v1/accounts/me", headers={"Authorization": "Bearer faux"})).status_code == 401


async def test_handle_must_be_unique(client: AsyncClient, sign_up: SignUp) -> None:
    await sign_up("studio_k")
    again = await client.post(
        "/v1/accounts", json={"handle": "studio_k", "display_name": "Autre", "password": TEST_PASSWORD}
    )
    assert again.status_code == 409


async def test_invalid_handle_rejected(client: AsyncClient) -> None:
    response = await client.post(
        "/v1/accounts", json={"handle": "Nom Avec Espaces", "display_name": "X", "password": TEST_PASSWORD}
    )
    assert response.status_code == 422


async def test_unknown_account_returns_404(client: AsyncClient) -> None:
    response = await client.get("/v1/accounts/00000000-0000-0000-0000-000000000000")
    assert response.status_code == 404


async def test_dates_are_returned_with_a_timezone(client: AsyncClient) -> None:
    created = await client.post(
        "/v1/accounts", json={"handle": "horloge", "display_name": "Horloge", "password": TEST_PASSWORD}
    )
    public = await client.get(f"/v1/accounts/{created.json()['account']['id']}")
    assert public.json()["created_at"].endswith(("+00:00", "Z"))

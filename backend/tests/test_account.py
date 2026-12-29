"""Compte : signalements, archive de ses données, suppression avec 30 jours pour changer d'avis."""

import io
import zipfile
from datetime import UTC, datetime, timedelta

import pytest
from httpx import AsyncClient

from app.core.config import Settings
from app.core.usage import usage_book
from app.modules.identity import service as identity_service
from tests.conftest import TEST_PASSWORD, SignUp, upload_image


async def _publish(client: AsyncClient, who: dict[str, str], text: str) -> str:
    response = await client.post(
        "/v1/contents",
        json={"domain": "cinema", "title": text, "media_id": await upload_image(client, who)},
        headers=who,
    )
    assert response.status_code == 201, response.text
    return str(response.json()["id"])


async def test_reports(client: AsyncClient, sign_up: SignUp) -> None:
    lina, sami = await sign_up("lina"), await sign_up("sami")
    work = await _publish(client, lina, "Rivage\nsuite du texte")
    on_work = await client.post("/v1/reports", json={"kind": "work", "target": work, "reason": "rights"}, headers=sami)
    assert on_work.status_code == 201 and on_work.json()["target_label"] == "Rivage"
    placement = await client.post(
        "/v1/reports", json={"kind": "work", "target": work, "reason": "product_placement"}, headers=sami
    )
    assert placement.status_code == 201 and placement.json()["reason"] == "product_placement"
    on_account = await client.post(
        "/v1/reports", json={"kind": "account", "target": "@lina", "reason": "impersonation"}, headers=sami
    )
    assert on_account.json()["target_label"] == "@lina"
    myself = await client.post(
        "/v1/reports", json={"kind": "account", "target": "sami", "reason": "spam"}, headers=sami
    )
    assert myself.status_code == 403
    empty = await client.post("/v1/reports", json={"kind": "problem", "reason": "bug"}, headers=sami)
    assert empty.status_code == 403
    mine = await client.get("/v1/reports/mine", headers=sami)
    assert [r["status"] for r in mine.json()] == ["received", "received", "received"]
    assert (await client.get("/v1/reports/mine", headers=lina)).json() == []


async def test_archive(client: AsyncClient, sign_up: SignUp) -> None:
    lina = await sign_up("lina")
    await _publish(client, lina, "Rivage")
    response = await client.get("/v1/me/archive.zip", headers=lina)
    assert response.status_code == 200
    names = zipfile.ZipFile(io.BytesIO(response.content)).namelist()
    assert "profil.json" in names and "auras_recues.csv" in names and "messages.json" in names
    assert any(n.endswith("/texte.txt") for n in names) and any(n.endswith("/01.png") for n in names)


async def test_deletion_grace_and_erasure(
    client: AsyncClient, sign_up: SignUp, monkeypatch: pytest.MonkeyPatch
) -> None:
    lina, sami = await sign_up("lina"), await sign_up("sami")
    await _publish(client, lina, "Rivage")
    wrong = await client.post("/v1/me/deletion", json={"handle": "sami"}, headers=lina)
    assert wrong.status_code == 403
    asked = await client.post("/v1/me/deletion", json={"handle": "@lina"}, headers=lina)
    assert asked.status_code == 200
    assert (await client.get("/v1/accounts/me", headers=lina)).status_code == 401
    assert (await client.get("/v1/creators/lina")).status_code == 404
    assert (await client.get("/v1/feed/recent")).json() == []

    # Se reconnecter annule la suppression.
    back = await client.post("/v1/sessions", json={"handle": "lina", "password": TEST_PASSWORD})
    assert back.status_code == 201
    lina = {"Authorization": f"Bearer {back.json()['access_token']}"}
    assert len((await client.get("/v1/feed/recent")).json()) == 1

    # Sans reconnexion pendant 30 jours : effacée, l'identifiant redevient libre.
    await client.post("/v1/me/deletion", json={"handle": "lina"}, headers=lina)
    later = datetime.now(UTC) + timedelta(days=31)
    monkeypatch.setattr(identity_service, "now", lambda: later)
    await client.post("/v1/me/deletion", json={"handle": "nope"}, headers=sami)
    gone = await client.post("/v1/sessions", json={"handle": "lina", "password": TEST_PASSWORD})
    assert gone.status_code == 401
    assert (await client.get("/v1/accounts/handles/lina")).json()["available"] is True


async def test_no_more_than_the_daily_erasures(
    client: AsyncClient, sign_up: SignUp, settings: Settings, monkeypatch: pytest.MonkeyPatch
) -> None:
    """Garde-fou : au plus `erasures_per_day` comptes effacés par jour ; les suivants attendent, toujours cachés."""
    settings.erasures_per_day = 2
    names = ["ana", "ben", "cyd", "dan"]
    for name in names:
        who = await sign_up(name)
        assert (await client.post("/v1/me/deletion", json={"handle": name}, headers=who)).status_code == 200
    later = datetime.now(UTC) + timedelta(days=31)
    monkeypatch.setattr(identity_service, "now", lambda: later)
    trigger = await sign_up("zoe")
    await client.post("/v1/me/deletion", json={"handle": "nope"}, headers=trigger)  # déclenche la purge
    freed = [(await client.get(f"/v1/accounts/handles/{n}")).json()["available"] for n in names]
    assert freed.count(True) == 2  # deux effacés aujourd'hui, deux attendent demain
    assert usage_book(settings).today("effacements") == 2

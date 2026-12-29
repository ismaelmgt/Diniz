"""Appels audio (module voice) : le protocole commun serveur, iPhone et Android (appels-protocole.md).

La mise en relation, les refus, `busy`, l'appel manqué après 45 s, la signalisation relayée entre les deux seules
parties, les serveurs ICE (identifiants coturn), et ce qui part d'un compte effacé.
"""

import base64
import hashlib
import hmac
import uuid
from collections.abc import AsyncIterator
from datetime import UTC, datetime, timedelta
from pathlib import Path
from typing import Any

import pytest
from fastapi import FastAPI
from httpx import ASGITransport, AsyncClient
from pydantic import SecretStr
from sqlalchemy import func, select
from starlette.testclient import TestClient

from app.core.config import Settings
from app.core.db import Database
from app.main import create_app
from app.modules.identity import service as identity_service
from app.modules.voice import service as voice_service
from app.modules.voice.models import Call, Device
from app.modules.voice.service import VoiceService
from tests.conftest import TEST_PASSWORD, SignUp

# Des clés de la bonne taille (le serveur ne les lit pas : il les relaie).
X25519 = base64.b64encode(bytes(range(32))).decode()
MLKEM = base64.b64encode(bytes(1184)).decode()
KEM_CT = base64.b64encode(bytes(1088)).decode()


class Socket:
    """Une connexion temps réel d'essai : elle garde ce que le serveur lui envoie."""

    def __init__(self) -> None:
        self.events: list[dict[str, Any]] = []

    async def send_json(self, event: dict[str, Any]) -> None:
        self.events.append(event)

    def of(self, kind: str) -> list[dict[str, Any]]:
        return [e for e in self.events if e["type"] == kind]


@pytest.fixture
def app(database: Database, settings: Settings) -> FastAPI:
    return create_app(settings, database)


@pytest.fixture
async def client(app: FastAPI, database: Database) -> AsyncIterator[AsyncClient]:
    await database.create_all()
    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as http:
        yield http
    await database.dispose()


async def _connect(client: AsyncClient, app: FastAPI, who: dict[str, str]) -> Socket:
    account_id = uuid.UUID((await client.get("/v1/accounts/me", headers=who)).json()["id"])
    socket = Socket()
    app.state.live.add(account_id, socket)
    return socket


async def _call(client: AsyncClient, who: dict[str, str], callee: str) -> Any:
    return await client.post("/v1/voice/calls", json={"callee": callee, "x25519": X25519, "mlkem": MLKEM}, headers=who)


async def _ring(client: AsyncClient, who: dict[str, str], callee: str) -> dict[str, Any]:
    response = await _call(client, who, callee)
    assert response.status_code == 200, response.text
    return dict(response.json())


def _later(monkeypatch: pytest.MonkeyPatch, seconds: float) -> None:
    monkeypatch.setattr(voice_service, "now", lambda: datetime.now(UTC) + timedelta(seconds=seconds))


async def test_a_call_rings_is_answered_and_ends(client: AsyncClient, app: FastAPI, sign_up: SignUp) -> None:
    lina, nora, sami = await sign_up("lina"), await sign_up("nora"), await sign_up("sami")
    at_lina, at_nora, at_sami = [await _connect(client, app, w) for w in (lina, nora, sami)]

    call = await _ring(client, lina, "nora")
    assert call["state"] == "ringing"
    assert call["caller"] == {"handle": "lina", "display_name": "Lina", "avatar_url": ""}
    assert call["callee"]["handle"] == "nora"
    assert at_nora.of("call_incoming") == [
        {"type": "call_incoming", "call_id": call["id"], "caller": call["caller"], "x25519": X25519, "mlkem": MLKEM}
    ]
    assert uuid.UUID(call["id"]).hex  # un UUID, comme le veut le sel de la clé

    # Seule l'appelée répond ; les autres ne voient pas l'appel.
    base = f"/v1/voice/calls/{call['id']}"
    accept = {"x25519": X25519, "kem_ct": KEM_CT}
    assert (await client.post(f"{base}/accept", json=accept, headers=lina)).status_code == 403
    assert (await client.get(base, headers=sami)).status_code == 404
    answered = await client.post(f"{base}/accept", json=accept, headers=nora)
    assert answered.status_code == 200 and answered.json()["state"] == "active"
    assert at_lina.of("call_accepted") == [
        {"type": "call_accepted", "call_id": call["id"], "x25519": X25519, "kem_ct": KEM_CT}
    ]
    assert (await client.post(f"{base}/accept", json=accept, headers=nora)).status_code == 409

    # La signalisation va à l'autre partie, et à elle seule.
    payload = base64.b64encode(b"\x01" * 300).decode()
    assert (await client.post(f"{base}/signal", json={"payload": payload}, headers=lina)).status_code == 204
    assert at_nora.of("call_signal") == [{"type": "call_signal", "call_id": call["id"], "payload": payload}]
    assert at_lina.of("call_signal") == []
    assert (await client.post(f"{base}/signal", json={"payload": payload}, headers=nora)).status_code == 204
    assert len(at_lina.of("call_signal")) == 1
    assert (await client.post(f"{base}/signal", json={"payload": payload}, headers=sami)).status_code == 404
    assert at_sami.events == []
    too_big = base64.b64encode(bytes(16 * 1024 + 1)).decode()
    assert (await client.post(f"{base}/signal", json={"payload": too_big}, headers=lina)).status_code == 422

    assert (await client.get(base, headers=lina)).json()["state"] == "active"
    ended = await client.post(f"{base}/end", json={}, headers=nora)
    assert ended.status_code == 200 and ended.json()["state"] == "ended"
    assert (
        at_lina.of("call_ended")
        == at_nora.of("call_ended")
        == [{"type": "call_ended", "call_id": call["id"], "reason": "ended"}]
    )
    # Raccrocher deux fois ne change rien ; plus de signalisation.
    assert (await client.post(f"{base}/end", headers=lina)).json()["state"] == "ended"
    assert len(at_lina.of("call_ended")) == 1
    assert (await client.post(f"{base}/signal", json={"payload": payload}, headers=lina)).status_code == 409


async def test_cancel_and_decline(client: AsyncClient, app: FastAPI, sign_up: SignUp) -> None:
    lina, nora = await sign_up("lina"), await sign_up("nora")
    at_nora = await _connect(client, app, nora)

    call = await _ring(client, lina, "nora")
    canceled = await client.post(f"/v1/voice/calls/{call['id']}/end", headers=lina)
    assert canceled.json()["state"] == "canceled"
    assert at_nora.of("call_ended")[-1] == {"type": "call_ended", "call_id": call["id"], "reason": "canceled"}

    call = await _ring(client, lina, "nora")
    assert (await client.post(f"/v1/voice/calls/{call['id']}/decline", headers=lina)).status_code == 403
    declined = await client.post(f"/v1/voice/calls/{call['id']}/decline", headers=nora)
    assert declined.json()["state"] == "declined"
    assert at_nora.of("call_ended")[-1]["reason"] == "declined"
    accept = {"x25519": X25519, "kem_ct": KEM_CT}
    assert (await client.post(f"/v1/voice/calls/{call['id']}/accept", json=accept, headers=nora)).status_code == 409


async def test_who_cannot_be_called(client: AsyncClient, sign_up: SignUp) -> None:
    lina, nora, sami, yara = await sign_up("lina"), await sign_up("nora"), await sign_up("sami"), await sign_up("yara")
    assert (await _call(client, lina, "lina")).status_code == 403
    assert (await _call(client, lina, "personne")).status_code == 404
    # Bloqué, dans un sens comme dans l'autre : introuvable.
    assert (await client.put("/v1/creators/lina/block", headers=nora)).status_code == 204
    assert (await _call(client, lina, "nora")).status_code == 404
    assert (await _call(client, nora, "lina")).status_code == 404
    # Ceux qui ne peuvent pas lui écrire ne peuvent pas l'appeler.
    prefs = {"who_can_write": "nobody", "read_receipts": True, "blur_unknown": True}
    assert (await client.put("/v1/me/messages/settings", json=prefs, headers=sami)).status_code == 200
    refused = await _call(client, lina, "sami")
    assert refused.status_code == 403 and refused.json()["message"] == "Sami ne peut pas recevoir ton appel."
    prefs["who_can_write"] = "following"
    assert (await client.put("/v1/me/messages/settings", json=prefs, headers=sami)).status_code == 200
    assert (await _call(client, lina, "sami")).status_code == 403
    assert (await client.put("/v1/creators/lina/following", headers=sami)).status_code == 200
    assert (await _call(client, lina, "sami")).status_code == 200
    # Un compte en cours de suppression est absent.
    assert (await client.post("/v1/me/deletion", json={"handle": "yara"}, headers=yara)).status_code == 200
    assert (await _call(client, lina, "yara")).status_code == 404
    # Des clés qui n'ont pas la forme du protocole.
    short = {"callee": "sami", "x25519": base64.b64encode(bytes(31)).decode(), "mlkem": MLKEM}
    assert (await client.post("/v1/voice/calls", json=short, headers=lina)).status_code == 422
    assert (
        await client.post("/v1/voice/calls", json={**short, "x25519": "pas du base64"}, headers=lina)
    ).status_code == 422
    # Le message d'erreur suit la langue de l'app.
    english = await client.post(f"/v1/voice/calls/{uuid.uuid4()}/end", headers={**lina, "Accept-Language": "en"})
    assert english.status_code == 404 and english.json()["message"] == "This call doesn't exist."


async def test_busy(client: AsyncClient, app: FastAPI, sign_up: SignUp) -> None:
    lina, nora, sami = await sign_up("lina"), await sign_up("nora"), await sign_up("sami")
    at_lina, at_nora = await _connect(client, app, lina), await _connect(client, app, nora)

    # Nora sonne déjà : Lina tombe sur « occupé », Nora n'est pas dérangée.
    first = await _ring(client, sami, "nora")
    busy = await _ring(client, lina, "nora")
    assert busy["state"] == "busy"
    assert at_lina.of("call_ended") == [{"type": "call_ended", "call_id": busy["id"], "reason": "busy"}]
    assert [e["call_id"] for e in at_nora.of("call_incoming")] == [first["id"]]

    # En ligne avec Sami, l'app connectée : toujours occupée.
    accept = {"x25519": X25519, "kem_ct": KEM_CT}
    assert (await client.post(f"/v1/voice/calls/{first['id']}/accept", json=accept, headers=nora)).status_code == 200
    assert (await _ring(client, lina, "nora"))["state"] == "busy"

    # L'app de Nora n'est plus là (coupée en plein appel) : l'appel resté ouvert se ferme, celui de Lina sonne.
    nora_id = uuid.UUID((await client.get("/v1/accounts/me", headers=nora)).json()["id"])
    app.state.live.remove(nora_id, at_nora)
    assert (await _ring(client, lina, "nora"))["state"] == "ringing"
    assert (await client.get(f"/v1/voice/calls/{first['id']}", headers=sami)).json()["state"] == "ended"


async def test_an_unanswered_call_is_missed_after_45_seconds(
    client: AsyncClient,
    app: FastAPI,
    database: Database,
    settings: Settings,
    sign_up: SignUp,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    lina, nora = await sign_up("lina"), await sign_up("nora")
    at_lina, at_nora = await _connect(client, app, lina), await _connect(client, app, nora)

    # À la lecture.
    call = await _ring(client, lina, "nora")
    _later(monkeypatch, 44)
    assert (await client.get(f"/v1/voice/calls/{call['id']}", headers=lina)).json()["state"] == "ringing"
    _later(monkeypatch, 46)
    assert (await client.get(f"/v1/voice/calls/{call['id']}", headers=lina)).json()["state"] == "missed"
    assert (
        at_lina.of("call_ended")
        == at_nora.of("call_ended")
        == [{"type": "call_ended", "call_id": call["id"], "reason": "missed"}]
    )
    accept = {"x25519": X25519, "kem_ct": KEM_CT}
    assert (await client.post(f"/v1/voice/calls/{call['id']}/accept", json=accept, headers=nora)).status_code == 409

    # Au tour du travailleur.
    monkeypatch.undo()
    call = await _ring(client, lina, "nora")
    _later(monkeypatch, 46)
    async for session in database.session():
        await VoiceService.for_session(session, settings, app.state.live, app.state.push).expire()
    assert at_nora.of("call_ended")[-1] == {"type": "call_ended", "call_id": call["id"], "reason": "missed"}
    assert (await client.get(f"/v1/voice/calls/{call['id']}", headers=nora)).json()["state"] == "missed"


async def test_ice_servers(client: AsyncClient, settings: Settings, sign_up: SignUp) -> None:
    lina = await sign_up("lina")
    # Sans relais : aucun serveur (jamais de STUN public d'un tiers).
    empty = (await client.get("/v1/voice/ice", headers=lina)).json()
    assert empty == {"ice_servers": [], "ttl": 3600}
    assert (await client.get("/v1/voice/ice")).status_code == 401

    settings.turn_host = "diniz.example.org"
    settings.turn_secret = SecretStr("secret-de-test")
    before = int(datetime.now(UTC).timestamp())
    ice = (await client.get("/v1/voice/ice", headers=lina)).json()
    assert ice["ttl"] == 3600
    [server] = ice["ice_servers"]
    assert server["urls"] == [
        "stun:diniz.example.org:3478",
        "turn:diniz.example.org:3478?transport=udp",
        "turn:diniz.example.org:3478?transport=tcp",
    ]
    expires, account = server["username"].split(":")
    assert account == uuid.UUID((await client.get("/v1/accounts/me", headers=lina)).json()["id"]).hex
    assert before + 3600 <= int(expires) <= before + 3605
    # Ce que coturn recalcule (use-auth-secret) : base64(HMAC-SHA1(secret, nom)).
    expected = base64.b64encode(hmac.new(b"secret-de-test", server["username"].encode(), hashlib.sha1).digest())
    assert server["credential"] == expected.decode()


async def test_an_erased_account_takes_its_devices_and_calls_with_it(
    client: AsyncClient, database: Database, sign_up: SignUp, monkeypatch: pytest.MonkeyPatch
) -> None:
    lina, nora, sami = await sign_up("lina"), await sign_up("nora"), await sign_up("sami")
    device = {"platform": "ios", "kind": "voip", "token": "ab" * 32, "sandbox": True}
    assert (await client.put("/v1/me/devices", json=device, headers=lina)).status_code == 204
    await _ring(client, lina, "nora")
    await _ring(client, sami, "lina")

    await client.post("/v1/me/deletion", json={"handle": "lina"}, headers=lina)
    later = datetime.now(UTC) + timedelta(days=31)
    monkeypatch.setattr(identity_service, "now", lambda: later)
    await client.post("/v1/me/deletion", json={"handle": "nope"}, headers=sami)  # déclenche l'effacement

    async for session in database.session():
        assert await session.scalar(select(func.count()).select_from(Device)) == 0
        assert await session.scalar(select(func.count()).select_from(Call)) == 0
    assert (await client.get("/v1/voice/calls/" + str(uuid.uuid4()), headers=nora)).status_code == 404


def test_the_live_connection_brings_a_ringing_call(tmp_path: Path) -> None:
    """Par la vraie connexion temps réel : l'appel qui sonne déjà arrive à la connexion, la signalisation passe."""
    settings = Settings(
        _env_file=None,
        environment="test",
        accounts_verified_by_default=True,
        signup_requires_email=False,
        media_dir=str(tmp_path / "media"),
        database_url=f"sqlite+aiosqlite:///{tmp_path / 'appels.db'}",
    )
    with TestClient(create_app(settings, Database(settings.database_url))) as http:

        def account(handle: str) -> dict[str, str]:
            created = http.post(
                "/v1/accounts", json={"handle": handle, "display_name": handle.title(), "password": TEST_PASSWORD}
            )
            return {"Authorization": f"Bearer {created.json()['access_token']}"}

        lina, nora = account("lina"), account("nora")
        call = http.post("/v1/voice/calls", json={"callee": "nora", "x25519": X25519, "mlkem": MLKEM}, headers=lina)
        call_id = call.json()["id"]
        with http.websocket_connect("/v1/live", headers=nora) as at_nora:
            incoming = at_nora.receive_json()
            assert incoming["type"] == "call_incoming" and incoming["call_id"] == call_id
            assert incoming["caller"]["handle"] == "lina" and incoming["mlkem"] == MLKEM
            with http.websocket_connect("/v1/live", headers=lina) as at_lina:
                accept = {"x25519": X25519, "kem_ct": KEM_CT}
                assert http.post(f"/v1/voice/calls/{call_id}/accept", json=accept, headers=nora).status_code == 200
                assert at_lina.receive_json()["type"] == "call_accepted"
                payload = base64.b64encode(b"offre chiffree").decode()
                http.post(f"/v1/voice/calls/{call_id}/signal", json={"payload": payload}, headers=lina)
                assert at_nora.receive_json() == {"type": "call_signal", "call_id": call_id, "payload": payload}
                http.post(f"/v1/voice/calls/{call_id}/end", headers=lina)
                assert at_lina.receive_json()["reason"] == "ended"
                assert at_nora.receive_json()["reason"] == "ended"

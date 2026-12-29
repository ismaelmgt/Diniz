"""Notifications Apple (APNs) : jetons des téléphones, appel entrant (VoIP), appel manqué, message reçu, lignes de
l'activité, résumé du soir, pastille de l'icône.

Apple est remplacé par un faux réseau (un transport httpx d'essai) : la requête HTTP/2 qui partirait est examinée telle
quelle (adresse, en-têtes, jeton JWT ES256 vérifié avec la clé publique, corps) ; ses réponses (410, BadDeviceToken)
sont celles d'Apple.
"""

import base64
import json
import uuid
from collections.abc import AsyncIterator
from datetime import UTC, datetime, timedelta
from pathlib import Path
from typing import Any

import httpx
import pytest
from cryptography.exceptions import InvalidSignature
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.hazmat.primitives.asymmetric.utils import encode_dss_signature
from fastapi import FastAPI
from httpx import ASGITransport, AsyncClient

from app.core.config import Settings
from app.core.db import Database
from app.core.push import BellEvent
from app.main import create_app
from app.modules.notifications.service import Digest
from app.modules.voice.apns import ApnsClient
from app.modules.voice.models import Device
from app.modules.voice.push import Pusher, bell_text, digest_slot, digest_text
from tests.conftest import SignUp, upload_image

X25519 = base64.b64encode(bytes(32)).decode()
MLKEM = base64.b64encode(bytes(1184)).decode()
VOIP_LINA, ALERT_NORA, VOIP_NORA = "aa" * 32, "bb" * 32, "cc" * 32


class Apple:
    """Le faux service d'Apple : il note chaque requête et répond comme Apple (jeton connu, ou refusé)."""

    def __init__(self, key: ec.EllipticCurvePrivateKey) -> None:
        self.public_key = key.public_key()
        self.requests: list[httpx.Request] = []
        self.gone: set[str] = set()
        self.bad: set[str] = set()

    def __call__(self, request: httpx.Request) -> httpx.Response:
        self.requests.append(request)
        token = request.url.path.rsplit("/", 1)[-1]
        if token in self.gone:
            return httpx.Response(410, json={"reason": "Unregistered", "timestamp": 0})
        if token in self.bad:
            return httpx.Response(400, json={"reason": "BadDeviceToken"})
        return httpx.Response(200, headers={"apns-id": str(uuid.uuid4())})

    def body(self, index: int = -1) -> dict[str, Any]:
        return dict(json.loads(self.requests[index].content))

    def check_jwt(self, request: httpx.Request) -> dict[str, Any]:
        scheme, _, token = request.headers["authorization"].partition(" ")
        assert scheme == "bearer"
        header, claims, signature = token.split(".")

        def decode(part: str) -> bytes:
            return base64.urlsafe_b64decode(part + "=" * (-len(part) % 4))

        raw = decode(signature)
        der = encode_dss_signature(int.from_bytes(raw[:32], "big"), int.from_bytes(raw[32:], "big"))
        try:
            self.public_key.verify(der, f"{header}.{claims}".encode(), ec.ECDSA(hashes.SHA256()))
        except InvalidSignature:  # pragma: no cover - le test échoue avec un message clair
            pytest.fail("Jeton JWT mal signé")
        return {"header": json.loads(decode(header)), "claims": json.loads(decode(claims))}


@pytest.fixture
def apple(tmp_path: Path, settings: Settings) -> Apple:
    """Une clé .p8 d'essai (P-256, comme celles d'Apple), créée pour le test."""
    key = ec.generate_private_key(ec.SECP256R1())
    path = tmp_path / "AuthKey_TEST.p8"
    path.write_bytes(
        key.private_bytes(serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8, serialization.NoEncryption())
    )
    settings.apns_key_path = str(path)
    settings.apns_key_id = "TESTKEY123"
    return Apple(key)


@pytest.fixture
def app(database: Database, settings: Settings, apple: Apple) -> FastAPI:
    app = create_app(settings, database)
    app.state.push = Pusher(database, settings, ApnsClient(settings, transport=httpx.MockTransport(apple)))
    database.push = app.state.push
    return app


@pytest.fixture
async def client(app: FastAPI, database: Database) -> AsyncIterator[AsyncClient]:
    await database.create_all()
    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as http:
        yield http
    await database.dispose()


async def _device(client: AsyncClient, who: dict[str, str], kind: str, token: str, **extra: Any) -> None:
    body = {"platform": "ios", "kind": kind, "token": token, "sandbox": True}
    assert (await client.put("/v1/me/devices", json=body, headers={**who, **extra})).status_code == 204


async def _settle(app: FastAPI) -> None:
    await app.state.push.drain()


async def test_an_incoming_call_rings_the_iphone(
    client: AsyncClient, app: FastAPI, apple: Apple, sign_up: SignUp
) -> None:
    lina, nora = await sign_up("lina"), await sign_up("nora")
    await _device(client, nora, "voip", VOIP_NORA)
    await _device(client, nora, "alert", ALERT_NORA)

    call = (
        await client.post("/v1/voice/calls", json={"callee": "nora", "x25519": X25519, "mlkem": MLKEM}, headers=lina)
    ).json()
    await _settle(app)
    [voip] = apple.requests
    assert voip.url == f"https://api.sandbox.push.apple.com/3/device/{VOIP_NORA}"
    assert voip.headers["apns-topic"] == "app.diniz.ios.voip"
    assert voip.headers["apns-push-type"] == "voip"
    assert voip.headers["apns-priority"] == "10"
    assert voip.headers["apns-expiration"] == "0"
    assert apple.body() == {
        "call_id": call["id"],
        "caller": {"handle": "lina", "display_name": "Lina", "avatar_url": ""},
        "x25519": X25519,
        "mlkem": MLKEM,
    }
    jwt = apple.check_jwt(voip)
    assert jwt["header"] == {"alg": "ES256", "kid": "TESTKEY123"}
    assert jwt["claims"]["iss"] == "TEAMID0000"

    # Annulé avant la réponse : pas de push VoIP, une alerte « Appel manqué ».
    await client.post(f"/v1/voice/calls/{call['id']}/end", headers=lina)
    await _settle(app)
    missed = apple.requests[-1]
    assert len(apple.requests) == 2 and missed.url.path.endswith(ALERT_NORA)
    assert missed.headers["apns-topic"] == "app.diniz.ios" and missed.headers["apns-push-type"] == "alert"
    assert apple.body() == {
        # La pastille : rien à lire (un appel manqué n'est ni dans l'activité ni dans une conversation).
        "aps": {"alert": {"body": "Appel manqué de Lina"}, "sound": "default", "badge": 0},
        "call_id": call["id"],
    }
    # Le jeton signé est gardé (50 minutes) : le même pour les deux envois.
    assert missed.headers["authorization"] == voip.headers["authorization"]

    # Refusé : ni push VoIP en plus, ni alerte.
    call = (
        await client.post("/v1/voice/calls", json={"callee": "nora", "x25519": X25519, "mlkem": MLKEM}, headers=lina)
    ).json()
    await client.post(f"/v1/voice/calls/{call['id']}/decline", headers=nora)
    await _settle(app)
    assert [r.headers["apns-push-type"] for r in apple.requests] == ["voip", "alert", "voip"]


async def test_a_message_alerts_only_those_who_are_away(
    client: AsyncClient, app: FastAPI, apple: Apple, sign_up: SignUp
) -> None:
    lina, nora = await sign_up("lina"), await sign_up("nora")
    await _device(client, nora, "alert", ALERT_NORA, **{"Accept-Language": "en-US"})
    await _device(client, nora, "voip", VOIP_NORA)
    assert (await client.put("/v1/creators/lina/following", headers=nora)).status_code == 200
    chat = (await client.post("/v1/messages/conversations", json={"handles": ["nora"]}, headers=lina)).json()
    path = f"/v1/messages/conversations/{chat['id']}/messages"

    assert (await client.post(path, json={"text": "Rendez-vous au port"}, headers=lina)).status_code == 201
    await _settle(app)
    [alert] = apple.requests
    assert alert.url.path.endswith(ALERT_NORA) and alert.headers["apns-push-type"] == "alert"
    # Jamais le texte du message ; dans la langue de l'app du téléphone.
    assert apple.body() == {
        "aps": {
            "alert": {"title": "Lina", "body": "New message"},
            "sound": "default",
            "thread-id": chat["id"],
            "badge": 1,
        },
        "conversation_id": chat["id"],
    }

    # Connectée en direct : l'évènement temps réel suffit.
    nora_id = uuid.UUID((await client.get("/v1/accounts/me", headers=nora)).json()["id"])

    class Socket:
        async def send_json(self, event: dict[str, Any]) -> None:
            pass

    socket = Socket()
    app.state.live.add(nora_id, socket)
    await client.post(path, json={"text": "Tu es là ?"}, headers=lina)
    await _settle(app)
    assert len(apple.requests) == 1
    app.state.live.remove(nora_id, socket)

    # En sourdine : rien.
    assert (
        await client.put(f"/v1/messages/conversations/{chat['id']}/mute", json={"muted": True}, headers=nora)
    ).status_code == 200
    await client.post(path, json={"text": "Encore moi"}, headers=lina)
    await _settle(app)
    assert len(apple.requests) == 1


async def test_device_tokens_follow_their_account_and_their_connection(
    client: AsyncClient, app: FastAPI, apple: Apple, sign_up: SignUp
) -> None:
    lina, nora, sami = await sign_up("lina"), await sign_up("nora"), await sign_up("sami")
    await _device(client, lina, "voip", VOIP_LINA)
    # Le même téléphone passe au compte de Nora : le jeton change de compte.
    await _device(client, nora, "voip", VOIP_LINA)
    body = {"x25519": X25519, "mlkem": MLKEM}
    await client.post("/v1/voice/calls", json={"callee": "lina", **body}, headers=sami)
    await _settle(app)
    assert apple.requests == []
    call = (await client.post("/v1/voice/calls", json={"callee": "nora", **body}, headers=sami)).json()
    await _settle(app)
    assert [r.url.path.rsplit("/", 1)[-1] for r in apple.requests] == [VOIP_LINA]
    await client.post(f"/v1/voice/calls/{call['id']}/end", headers=sami)

    # Retiré : plus rien.
    assert (await client.delete(f"/v1/me/devices/{VOIP_LINA}", headers=nora)).status_code == 204
    call = (await client.post("/v1/voice/calls", json={"callee": "nora", **body}, headers=sami)).json()
    await client.post(f"/v1/voice/calls/{call['id']}/end", headers=sami)
    await _settle(app)
    assert len(apple.requests) == 1

    # Déconnectée : le jeton de ce téléphone part avec la connexion.
    await _device(client, nora, "voip", VOIP_NORA)
    assert (await client.delete("/v1/sessions/current", headers=nora)).status_code == 204
    await client.post("/v1/voice/calls", json={"callee": "nora", **body}, headers=sami)
    await _settle(app)
    assert len(apple.requests) == 1


async def test_tokens_refused_by_apple_are_erased(
    client: AsyncClient, app: FastAPI, apple: Apple, database: Database, sign_up: SignUp
) -> None:
    lina, nora = await sign_up("lina"), await sign_up("nora")
    await _device(client, nora, "voip", VOIP_NORA)
    await _device(client, nora, "alert", ALERT_NORA)
    apple.gone.add(VOIP_NORA)
    apple.bad.add(ALERT_NORA)
    call = (
        await client.post("/v1/voice/calls", json={"callee": "nora", "x25519": X25519, "mlkem": MLKEM}, headers=lina)
    ).json()
    await client.post(f"/v1/voice/calls/{call['id']}/end", headers=lina)
    await _settle(app)
    assert len(apple.requests) == 2

    # Les deux jetons sont effacés : l'appel suivant ne tente plus rien.
    call = (
        await client.post("/v1/voice/calls", json={"callee": "nora", "x25519": X25519, "mlkem": MLKEM}, headers=lina)
    ).json()
    await client.post(f"/v1/voice/calls/{call['id']}/end", headers=lina)
    await _settle(app)
    assert len(apple.requests) == 2


async def test_without_settings_nothing_is_pushed_and_nothing_fails(
    tmp_path: Path, database: Database, sign_up: SignUp
) -> None:
    settings = Settings(_env_file=None, environment="test", media_dir=str(tmp_path / "media"))
    apple = Apple(ec.generate_private_key(ec.SECP256R1()))
    pusher = Pusher(database, settings, ApnsClient(settings, transport=httpx.MockTransport(apple)))
    assert not pusher.enabled
    pusher.incoming_call(uuid.uuid4(), {"call_id": "x"})
    pusher.new_message([uuid.uuid4()], "Lina", "conversation")
    await pusher.close()
    assert apple.requests == []

    # Une clé illisible : éteint aussi, sans erreur.
    (tmp_path / "abimee.p8").write_text("pas une clé")
    settings.apns_key_path, settings.apns_key_id = str(tmp_path / "abimee.p8"), "TESTKEY123"
    assert not ApnsClient(settings).enabled


async def test_apple_out_of_reach_never_fails_the_request(
    client: AsyncClient, app: FastAPI, settings: Settings, database: Database, sign_up: SignUp
) -> None:
    def unreachable(request: httpx.Request) -> httpx.Response:
        raise httpx.ConnectError("injoignable", request=request)

    app.state.push = Pusher(database, settings, ApnsClient(settings, transport=httpx.MockTransport(unreachable)))
    lina, nora = await sign_up("lina"), await sign_up("nora")
    await _device(client, nora, "voip", VOIP_NORA)
    response = await client.post(
        "/v1/voice/calls", json={"callee": "nora", "x25519": X25519, "mlkem": MLKEM}, headers=lina
    )
    await _settle(app)
    assert response.status_code == 200 and response.json()["state"] == "ringing"


# -------------------------------------------------------------------------------- l'activité sur le téléphone


async def _me(client: AsyncClient, who: dict[str, str]) -> uuid.UUID:
    return uuid.UUID((await client.get("/v1/accounts/me", headers=who)).json()["id"])


async def _badge(client: AsyncClient, who: dict[str, str]) -> int:
    response = await client.get("/v1/me/badge", headers=who)
    assert response.status_code == 200
    return int(response.json()["count"])


async def _publish(client: AsyncClient, creator: dict[str, str], title: str) -> str:
    media_id = await upload_image(client, creator)
    response = await client.post(
        "/v1/contents", json={"domain": "cinema", "title": title, "media_id": media_id}, headers=creator
    )
    assert response.status_code == 201, response.text
    return str(response.json()["id"])


async def test_a_challenge_reaches_the_phone_and_opens_the_duel(
    client: AsyncClient, app: FastAPI, apple: Apple, sign_up: SignUp
) -> None:
    lina, lou = await sign_up("lina"), await sign_up("lou")
    await client.post("/v1/me/notifications/read", headers=lina)
    await _device(client, lina, "alert", ALERT_NORA, **{"Accept-Language": "en-US"})
    battle = (
        await client.post(
            "/v1/battles",
            json={"domain": "cinema", "theme": "Nuit urbaine", "duration_hours": 24, "invitees": ["lina"]},
            headers=lou,
        )
    ).json()
    await _settle(app)
    [alert] = apple.requests
    assert alert.headers["apns-push-type"] == "alert" and alert.headers["apns-topic"] == "app.diniz.ios"
    assert apple.body() == {
        "aps": {
            "alert": {"body": "Lou challenges you: “Nuit urbaine”"},
            "sound": "default",
            "thread-id": f"battle-{battle['id']}",
            "badge": 1,
        },
        "open": {"screen": "battle", "id": battle["id"]},
    }
    assert await _badge(client, lina) == 1

    # Lue dans l'activité : la pastille retombe à 0 sur les téléphones du compte, sans alerte ni son.
    assert (await client.post("/v1/me/notifications/read", headers=lina)).status_code == 204
    await _settle(app)
    assert apple.body() == {"aps": {"badge": 0}}
    assert apple.requests[-1].headers["apns-priority"] == "5"
    assert await _badge(client, lina) == 0
    # Rien de neuf à lire : pas de pastille de plus.
    await client.post("/v1/me/notifications/read", headers=lina)
    await _settle(app)
    assert len(apple.requests) == 2


async def test_the_bell_settings_also_decide_the_phone(
    client: AsyncClient, app: FastAPI, apple: Apple, sign_up: SignUp
) -> None:
    lina, lou = await sign_up("lina"), await sign_up("lou")
    await _device(client, lina, "alert", ALERT_NORA)
    settings = (await client.get("/v1/me/notification-settings", headers=lina)).json()
    settings["challenge"] = False
    await client.put("/v1/me/notification-settings", json=settings, headers=lina)
    await client.post(
        "/v1/battles",
        json={"domain": "cinema", "theme": "Nuit urbaine", "duration_hours": 24, "invitees": ["lina"]},
        headers=lou,
    )
    await _settle(app)
    assert apple.requests == []

    # Une demande d'abonnement (allumée par défaut) part, et ouvre les demandes.
    await client.put("/v1/me/privacy", json={"is_private": True}, headers=lina)
    await client.put("/v1/creators/lina/following", headers=lou)
    await _settle(app)
    assert len(apple.requests) == 1
    body = apple.body()
    assert body["aps"]["alert"] == {"body": "Lou demande à s'abonner"}
    assert body["open"] == {"screen": "follow_requests", "id": ""}

    # Acceptée : le demandeur l'apprend sur son téléphone, et la toucher ouvre le profil de qui a accepté.
    await _device(client, lou, "alert", VOIP_NORA)
    await client.put("/v1/me/follow-requests/lou", headers=lina)
    await _settle(app)
    body = apple.body()
    assert body["aps"]["alert"] == {"body": "Lina a accepté ta demande d'abonnement"}
    assert body["open"] == {"screen": "profile", "id": "lina"}


async def test_a_message_counts_in_the_badge_until_it_is_read(
    client: AsyncClient, app: FastAPI, apple: Apple, sign_up: SignUp
) -> None:
    lina, nora = await sign_up("lina"), await sign_up("nora")
    await client.post("/v1/me/notifications/read", headers=nora)
    await _device(client, nora, "alert", ALERT_NORA)
    await client.put("/v1/creators/lina/following", headers=nora)
    chat = (await client.post("/v1/messages/conversations", json={"handles": ["nora"]}, headers=lina)).json()
    path = f"/v1/messages/conversations/{chat['id']}/messages"
    await client.post(path, json={"text": "Rendez-vous au port"}, headers=lina)
    await _settle(app)
    assert apple.body()["aps"]["badge"] == 1
    assert await _badge(client, nora) == 1

    # Nora ouvre la conversation : la pastille retombe.
    assert (await client.get(path, headers=nora)).status_code == 200
    await _settle(app)
    assert apple.body() == {"aps": {"badge": 0}}
    assert await _badge(client, nora) == 0


async def test_aura_and_new_works_wait_for_the_evening_digest(
    client: AsyncClient, app: FastAPI, apple: Apple, database: Database, sign_up: SignUp
) -> None:
    lina, sami, lou = await sign_up("lina"), await sign_up("sami"), await sign_up("lou")
    for who in (lina, sami, lou):
        await client.post("/v1/me/notifications/read", headers=who)
    await _device(client, lina, "alert", ALERT_NORA, **{"Accept-Language": "en-US"})
    await _device(client, lou, "alert", VOIP_LINA)
    lou_settings = (await client.get("/v1/me/notification-settings", headers=lou)).json()
    await client.put("/v1/me/notification-settings", json={**lou_settings, "new_work": True}, headers=lou)
    await client.put("/v1/creators/lina/following", headers=lou)

    rivage = await _publish(client, lina, "Rivage")
    for fan in (sami, lou, sami):
        await client.post(f"/v1/contents/{rivage}/aura", json={"points": 1, "watched_ratio": 1}, headers=fan)
    await _settle(app)
    assert apple.requests == []  # jamais une alerte par don ni par œuvre

    # 18 h 59 à Paris : pas encore l'heure.
    pusher: Pusher = app.state.push
    evening = datetime(2026, 11, 24, 18, 0, tzinfo=UTC)  # 19 h à Paris (UTC+1 en novembre)
    await pusher.digests(evening - timedelta(minutes=1))
    assert apple.requests == []
    await pusher.digests(evening)
    bodies = {r.url.path.rsplit("/", 1)[-1]: dict(json.loads(r.content)) for r in apple.requests}
    assert set(bodies) == {ALERT_NORA, VOIP_LINA}
    aura = bodies[ALERT_NORA]
    assert aura["aps"]["alert"]["body"].startswith("Aura received on “Rivage”: +")
    assert "sound" not in aura["aps"] and aura["aps"]["thread-id"] == "digest"
    assert aura["open"] == {"screen": "activity", "id": ""}
    assert bodies[VOIP_LINA]["aps"]["alert"]["body"] == "Nouvelle œuvre de Lina : « Rivage »"
    assert all(r.headers["apns-priority"] == "5" for r in apple.requests)

    # Une seule fois par soir ; le lendemain, ce qui a été lu entre-temps n'y est plus.
    await pusher.digests(evening + timedelta(minutes=1))
    assert len(apple.requests) == 2
    await client.post("/v1/me/notifications/read", headers=lina)
    await _settle(app)
    sent = len(apple.requests)
    await pusher.digests(evening + timedelta(days=1))
    next_day = [dict(json.loads(r.content)) for r in apple.requests[sent:]]
    assert all("alert" not in b["aps"] or "Aura" not in b["aps"]["alert"]["body"] for b in next_day)


def test_the_digest_follows_the_phone_clock() -> None:
    device = Device(token="t", time_zone="America/Montreal", digest_at=None)
    evening = datetime(2026, 11, 25, 0, 0, tzinfo=UTC)  # 19 h à Montréal
    assert digest_slot(device, evening - timedelta(minutes=5)) is None
    slot = digest_slot(device, evening)
    assert slot is not None and slot.hour == 19
    # Trop tard (serveur arrêté plus de 3 heures) : il attend le soir suivant.
    assert digest_slot(device, evening + timedelta(hours=4)) is None
    # Déjà fait.
    device.digest_at = evening
    assert digest_slot(device, evening + timedelta(minutes=30)) is None
    # Un fuseau inconnu : Paris.
    paris = Device(token="u", time_zone="Mars/Olympus", digest_at=None)
    assert digest_slot(paris, datetime(2026, 11, 24, 18, 0, tzinfo=UTC)) is not None


def test_a_digest_names_three_people_at_most() -> None:
    digest = Digest(aura=2.5, works=[("Lina", "A"), ("Sami", "B"), ("Lina", "C"), ("Lou", "D"), ("Noé", "E")])
    assert digest_text("fr", digest) == "Aura reçue : +2,5\nNouvelles œuvres de Lina, Sami, Lou…"
    assert digest_text("en", Digest(aura=3.0)) == "Aura received: +3"


def test_an_empty_name_is_never_shown_between_quotes() -> None:
    """Un duel de l'arène n'a pas de thème, et une œuvre peut être publiée sans texte : jamais « »."""
    result = BellEvent(recipient_id=uuid.uuid4(), kind="battle_result", rank=1)
    assert bell_text("fr", result) == "Battle « Arène » terminée. Ta place : 1"
    started = BellEvent(recipient_id=uuid.uuid4(), kind="duel_started")
    assert bell_text("fr", started) == "Ton œuvre « Sans titre » entre en battle"
    assert digest_text("fr", Digest(works=[("Lina", "")])) == "Nouvelle œuvre de Lina : « Sans titre »"
    for language in ("en", "es", "ar"):
        assert "Arène" not in (bell_text(language, result) or "Arène")
        assert "Sans titre" not in digest_text(language, Digest(works=[("Lina", "")]))

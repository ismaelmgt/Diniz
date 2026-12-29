"""Les achats : la transaction signée d'Apple vérifiée jusqu'à Apple Root CA G3, les notifications serveur v2, le mode
Xcode des essais locaux, Google Play éteint sans réglage (et vérifié avec, par un faux transport httpx)."""

import base64
import hashlib
import json
import uuid
from collections.abc import AsyncIterator
from dataclasses import dataclass, field
from datetime import UTC, datetime, timedelta
from pathlib import Path
from urllib.parse import parse_qs

import httpx
import pytest
from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec, padding, rsa
from httpx import ASGITransport, AsyncClient

from app.core.config import Settings
from app.core.db import Database
from app.core.errors import PurchaseRefusedError
from app.main import create_app
from app.modules.store.apple import ROOT_PATH, AppleVerifier, apple_root
from app.modules.store.google import GooglePlay
from tests.conftest import TEST_PASSWORD
from tests.storekit import apple_like_chain, notification, sign, transaction, xcode_chain

# Apple Root CA - G3, telle que publiée par Apple (https://www.apple.com/certificateauthority/).
APPLE_ROOT_G3_SHA256 = "63343abfb89a6a03ebb57e9b3f5fa7be7c4f5c756f3017b3a8c488c3653e9179"
MONTHLY = "app.diniz.collab.mensuel"


def test_the_pinned_apple_root_is_apple_root_ca_g3() -> None:
    assert hashlib.sha256(ROOT_PATH.read_bytes()).hexdigest() == APPLE_ROOT_G3_SHA256
    root = apple_root()
    assert root.subject.rfc4514_string() == root.issuer.rfc4514_string()  # auto-signé
    assert "CN=Apple Root CA - G3" in root.subject.rfc4514_string()
    root.verify_directly_issued_by(root)
    key = root.public_key()
    assert isinstance(key, ec.EllipticCurvePublicKey) and isinstance(key.curve, ec.SECP384R1)


def _verifier(root: x509.Certificate | None = None, *, sandbox: bool = True, xcode: bool = False) -> AppleVerifier:
    return AppleVerifier("app.diniz.ios", accept_sandbox=sandbox, accept_xcode=xcode, root=root)


def test_a_signed_transaction_is_checked_up_to_the_root() -> None:
    chain = apple_like_chain()
    account = uuid.uuid4()
    later = datetime.now(UTC) + timedelta(days=30)
    jws = sign(transaction(account, MONTHLY, environment="Production", expires=later), chain)

    found = _verifier(chain.root).transaction(jws)
    assert found.product_id == MONTHLY and found.app_account_token == str(account)
    assert found.expires_at is not None and abs((found.expires_at - later).total_seconds()) < 1

    # La même chaîne, mais pas jusqu'à Apple Root CA G3 : refusée.
    with pytest.raises(PurchaseRefusedError):
        _verifier().transaction(jws)
    # Une autre racine, même bien faite : refusée.
    with pytest.raises(PurchaseRefusedError):
        _verifier(apple_like_chain().root).transaction(jws)


def test_a_forged_or_foreign_transaction_is_refused() -> None:
    chain = apple_like_chain()
    jws = sign(transaction(uuid.uuid4(), MONTHLY, environment="Production"), chain)
    head, body, signature = jws.split(".")
    # Le contenu changé après la signature (un autre produit) : la signature ne tient plus.
    forged = json.loads(unb64(body))
    forged["productId"] = "app.diniz.collab.annuel"
    with pytest.raises(PurchaseRefusedError):
        _verifier(chain.root).transaction(f"{head}.{b64(json.dumps(forged).encode())}.{signature}")
    # Signée par une autre clé que celle du certificat.
    other = apple_like_chain()
    resigned = sign(transaction(uuid.uuid4(), MONTHLY, environment="Production"), other)
    _, body2, signature2 = resigned.split(".")
    with pytest.raises(PurchaseRefusedError):
        _verifier(chain.root).transaction(f"{head}.{body2}.{signature2}")
    # Des certificats sans les marques d'Apple.
    unmarked = apple_like_chain(marks=False)
    with pytest.raises(PurchaseRefusedError):
        _verifier(unmarked.root).transaction(
            sign(transaction(uuid.uuid4(), MONTHLY, environment="Production"), unmarked)
        )
    # Une autre app.
    with pytest.raises(PurchaseRefusedError, match="autre app"):
        _verifier(chain.root).transaction(
            sign(transaction(uuid.uuid4(), MONTHLY, environment="Production", bundle="com.autre.app"), chain)
        )
    # Du charabia.
    with pytest.raises(PurchaseRefusedError):
        _verifier(chain.root).transaction("pas.un.jws")


def test_sandbox_and_xcode_follow_their_settings() -> None:
    chain = apple_like_chain()
    sandbox = sign(transaction(uuid.uuid4(), MONTHLY, environment="Sandbox"), chain)
    assert _verifier(chain.root, sandbox=True).transaction(sandbox).environment == "Sandbox"
    with pytest.raises(PurchaseRefusedError, match="essai"):
        _verifier(chain.root, sandbox=False).transaction(sandbox)

    xcode = xcode_chain()
    local = sign(transaction(uuid.uuid4(), MONTHLY, environment="Xcode"), xcode)
    assert _verifier(xcode=True).transaction(local).environment == "Xcode"
    with pytest.raises(PurchaseRefusedError):
        _verifier(xcode=False).transaction(local)
    # Une chaîne de Xcode qui se dirait « Production » : refusée, même en mode Xcode.
    with pytest.raises(PurchaseRefusedError):
        _verifier(xcode=True).transaction(sign(transaction(uuid.uuid4(), MONTHLY, environment="Production"), xcode))


def test_settings_never_accept_xcode_in_production() -> None:
    assert Settings(_env_file=None, environment="production", store_accept_xcode=True).store_xcode_accepted is False
    assert Settings(_env_file=None, environment="development", store_accept_xcode=True).store_xcode_accepted is True
    assert Settings(_env_file=None, environment="production").store_sandbox_accepted is False
    assert Settings(_env_file=None, environment="development").store_sandbox_accepted is True
    assert Settings(_env_file=None, environment="production", store_accept_sandbox=True).store_sandbox_accepted


def test_a_notification_is_verified_with_its_transaction() -> None:
    chain = apple_like_chain()
    signed = sign(transaction(uuid.uuid4(), MONTHLY, environment="Production", expires=datetime.now(UTC)), chain)
    payload = sign(notification("DID_RENEW", signed, environment="Production"), chain)
    found = _verifier(chain.root).notification(payload)
    assert found.notification_type == "DID_RENEW" and found.transaction is not None
    with pytest.raises(PurchaseRefusedError):
        _verifier().notification(payload)


def b64(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode()


def unb64(part: str) -> bytes:
    return base64.urlsafe_b64decode(part + "=" * (-len(part) % 4))


# ─── Par l'API, en mode Xcode (essais locaux) ───


@pytest.fixture
def settings(tmp_path: Path) -> Settings:
    return Settings(
        _env_file=None,
        environment="test",
        accounts_verified_by_default=True,
        signup_requires_email=False,
        media_dir=str(tmp_path / "media"),
        store_accept_xcode=True,
        collab_free_for_all=False,  # le code d'achat, en sommeil : DINIZ est gratuit par défaut
    )


async def _account(client: AsyncClient, handle: str) -> tuple[dict[str, str], uuid.UUID]:
    created = await client.post(
        "/v1/accounts", json={"handle": handle, "display_name": handle.title(), "password": TEST_PASSWORD}
    )
    assert created.status_code == 201, created.text
    return {"Authorization": f"Bearer {created.json()['access_token']}"}, uuid.UUID(created.json()["account"]["id"])


async def test_a_subscription_opens_collab_then_apple_notifications_follow_it(client: AsyncClient) -> None:
    lina, lina_id = await _account(client, "lina")
    nora, _ = await _account(client, "nora")
    chain = xcode_chain()
    assert (await client.get("/v1/me/collab", headers=lina)).json() == {
        "active": False,
        "until": "",
        "plan": "",
        "platform": "",
        "guest_project_id": "",
        "guest_pass_available": True,
        "store_open": True,
        "licences_open": False,
    }

    month = datetime.now(UTC) + timedelta(days=30)
    signed = sign(transaction(lina_id, MONTHLY, transaction_id="1000", expires=month), chain)
    bought = await client.post("/v1/store/apple/transactions", json={"jws": signed}, headers=lina)
    assert bought.status_code == 200, bought.text
    assert bought.json()["active"] and bought.json()["plan"] == "mensuel" and bought.json()["platform"] == "apple"
    # Au lancement, l'app renvoie la même transaction : rien ne change.
    again = await client.post("/v1/store/apple/transactions", json={"jws": signed}, headers=lina)
    assert again.status_code == 200 and again.json()["active"]
    # Un autre compte ne peut pas la reprendre.
    stolen = await client.post("/v1/store/apple/transactions", json={"jws": signed}, headers=nora)
    assert stolen.status_code == 403 and stolen.json()["code"] == "achat_refuse"
    # Une licence ne passe pas par là.
    licence = sign(transaction(lina_id, "app.diniz.licence.p499"), chain)
    assert (await client.post("/v1/store/apple/transactions", json={"jws": licence}, headers=lina)).status_code == 403

    # Renouvellement (notification d'Apple) : une nouvelle transaction, la fin repoussée.
    year = datetime.now(UTC) + timedelta(days=365)
    renewed = sign(transaction(lina_id, MONTHLY, transaction_id="1001", original_id="1000", expires=year), chain)
    note = await client.post(
        "/v1/store/apple/notifications", json={"signedPayload": sign(notification("DID_RENEW", renewed), chain)}
    )
    assert note.status_code == 200, note.text
    until = datetime.fromisoformat((await client.get("/v1/me/collab", headers=lina)).json()["until"])
    assert abs((until - year).total_seconds()) < 1

    # Remboursement des deux : plus d'abonnement.
    for tid, ends in (("1001", year), ("1000", month)):
        refunded = sign(
            transaction(
                lina_id, MONTHLY, transaction_id=tid, original_id="1000", expires=ends, revoked=datetime.now(UTC)
            ),
            chain,
        )
        payload = sign(notification("REFUND", refunded), chain)
        assert (await client.post("/v1/store/apple/notifications", json={"signedPayload": payload})).status_code == 200
    assert (await client.get("/v1/me/collab", headers=lina)).json()["active"] is False

    # Une notification dont la signature n'est pas celle de son certificat : refusée (même en mode Xcode).
    head, body, _ = sign(notification("DID_RENEW", renewed), chain).split(".")
    other = sign(notification("DID_RENEW", renewed), xcode_chain()).split(".")[2]
    forged = f"{head}.{body}.{other}"
    assert (await client.post("/v1/store/apple/notifications", json={"signedPayload": forged})).status_code == 403


async def test_a_subscription_for_another_account_is_refused(client: AsyncClient) -> None:
    lina, _ = await _account(client, "lina")
    signed = sign(transaction(uuid.uuid4(), MONTHLY, expires=datetime.now(UTC) + timedelta(days=30)), xcode_chain())
    refused = await client.post("/v1/store/apple/transactions", json={"jws": signed}, headers=lina)
    assert refused.status_code == 403 and "rattaché" in refused.json()["message"]


async def test_google_is_off_without_its_service_account(client: AsyncClient) -> None:
    lina, _ = await _account(client, "lina")
    refused = await client.post(
        "/v1/store/google/purchases", json={"product_id": "app.diniz.collab", "token": "jeton"}, headers=lina
    )
    assert refused.status_code == 503
    assert refused.json()["message"] == "Les achats sur Android ouvrent bientôt."


@dataclass
class FakeGoogle:
    """Ce que le faux Google Play a reçu, et le compte rattaché à l'achat qu'il décrit."""

    calls: list[str] = field(default_factory=list)
    account: str = ""


@pytest.fixture
async def google_client(tmp_path: Path, database: Database) -> AsyncIterator[tuple[AsyncClient, FakeGoogle]]:
    """Google Play réglé (un compte de service d'essai) et joint par un faux transport : Google n'est jamais appelé."""
    key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
    pem = key.private_bytes(serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8, serialization.NoEncryption())
    account_file = tmp_path / "compte-de-service.json"
    account_file.write_text(
        json.dumps({"client_email": "essai@exemple.iam", "private_key": pem.decode(), "token_uri": "https://jeton"})
    )
    settings = Settings(
        _env_file=None,
        environment="test",
        accounts_verified_by_default=True,
        signup_requires_email=False,
        media_dir=str(tmp_path / "media"),
        google_play_key_path=str(account_file),
    )
    fake = FakeGoogle()

    def google(request: httpx.Request) -> httpx.Response:
        fake.calls.append(f"{request.method} {request.url.path}")
        if request.url.host == "jeton":
            # Le JWT du compte de service, signé RS256 avec sa clé.
            assertion = parse_qs(request.content.decode())["assertion"][0]
            head, body, signature = assertion.split(".")
            key.public_key().verify(unb64(signature), f"{head}.{body}".encode(), padding.PKCS1v15(), hashes.SHA256())
            return httpx.Response(200, json={"access_token": "acces", "expires_in": 3600})
        assert request.headers["Authorization"] == "Bearer acces"
        if request.url.path.endswith(":acknowledge"):
            return httpx.Response(200, json={})
        expiry = (datetime.now(UTC) + timedelta(days=30)).strftime("%Y-%m-%dT%H:%M:%S.123456789Z")
        return httpx.Response(
            200,
            json={
                "subscriptionState": "SUBSCRIPTION_STATE_ACTIVE",
                "acknowledgementState": "ACKNOWLEDGEMENT_STATE_PENDING",
                "latestOrderId": "GPA.0000-0000",
                "externalAccountIdentifiers": {"obfuscatedExternalAccountId": fake.account},
                "lineItems": [
                    {"productId": "app.diniz.collab", "expiryTime": expiry, "offerDetails": {"basePlanId": "annuel"}}
                ],
            },
        )

    app = create_app(settings, database)
    app.state.google_play = GooglePlay(settings, transport=httpx.MockTransport(google))
    await database.create_all()
    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as http:
        yield http, fake
    await database.dispose()


async def test_a_google_subscription_is_verified_and_acknowledged(
    google_client: tuple[AsyncClient, FakeGoogle],
) -> None:
    client, fake = google_client
    lina, lina_id = await _account(client, "lina")
    fake.account = str(lina_id)
    bought = await client.post(
        "/v1/store/google/purchases", json={"product_id": "app.diniz.collab", "token": "jeton-lina"}, headers=lina
    )
    assert bought.status_code == 200, bought.text
    assert bought.json()["active"] and bought.json()["plan"] == "annuel" and bought.json()["platform"] == "google"
    assert any(c.endswith(":acknowledge") for c in fake.calls)

    # Le même jeton, présenté par un autre compte : refusé.
    nora, _ = await _account(client, "nora")
    stolen = await client.post(
        "/v1/store/google/purchases", json={"product_id": "app.diniz.collab", "token": "jeton-lina"}, headers=nora
    )
    assert stolen.status_code == 403

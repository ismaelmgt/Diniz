"""Les achats Google Play, vérifiés par l'API Google Play Developer avec un compte de service.

Le compte de service : un fichier JSON (`client_email`, `private_key`, `token_uri`), son chemin dans backend/.env
(`DINIZ_GOOGLE_PLAY_KEY_PATH`). Le serveur signe un JWT (RS256, avec `cryptography`) contre un jeton d'accès, puis lit
l'achat. Sans ce réglage, rien n'est lu et l'achat Android est refusé : jamais d'achat accepté sans vérification.
"""

import base64
import json
import logging
import re
import time
from dataclasses import dataclass
from datetime import UTC, datetime
from pathlib import Path
from typing import Any
from urllib.parse import quote

import httpx
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import padding, rsa

from app.core.config import Settings
from app.core.errors import PurchaseRefusedError, StoreClosedError

logger = logging.getLogger(__name__)

API = "https://androidpublisher.googleapis.com/androidpublisher/v3/applications"
SCOPE = "https://www.googleapis.com/auth/androidpublisher"
DEFAULT_TOKEN_URI = "https://oauth2.googleapis.com/token"


@dataclass(frozen=True)
class GoogleSubscription:
    product_id: str
    plan: str  # l'offre de base : mensuel | annuel
    state: str  # SUBSCRIPTION_STATE_ACTIVE…
    expires_at: datetime | None
    account_token: str  # obfuscatedExternalAccountId : l'UUID du compte DINIZ
    order_id: str
    test: bool
    acknowledged: bool


@dataclass(frozen=True)
class GoogleProduct:
    product_id: str
    purchased: bool
    account_token: str
    order_id: str
    purchased_at: datetime
    test: bool
    acknowledged: bool
    consumed: bool


def closed() -> StoreClosedError:
    return StoreClosedError("Les achats sur Android ouvrent bientôt.")


def silent() -> StoreClosedError:
    return StoreClosedError("Google Play ne répond pas : réessaie dans un instant.")


class GooglePlay:
    def __init__(self, settings: Settings, transport: httpx.AsyncBaseTransport | None = None) -> None:
        self._package = settings.google_play_package
        self._key_path = settings.google_play_key_path
        self._timeout = settings.google_play_timeout_s
        self._transport = transport
        self._token: tuple[str, float] | None = None

    @property
    def enabled(self) -> bool:
        return bool(self._key_path) and Path(self._key_path).is_file()

    async def subscription(self, token: str) -> GoogleSubscription:
        data = await self._get(f"/{self._package}/purchases/subscriptionsv2/tokens/{quote(token, safe='')}")
        items = data.get("lineItems") or [{}]
        item = items[0] if isinstance(items[0], dict) else {}
        accounts = data.get("externalAccountIdentifiers") or {}
        return GoogleSubscription(
            product_id=str(item.get("productId") or ""),
            plan=str((item.get("offerDetails") or {}).get("basePlanId") or ""),
            state=str(data.get("subscriptionState") or ""),
            expires_at=_rfc3339(item.get("expiryTime")),
            account_token=str(accounts.get("obfuscatedExternalAccountId") or "").lower(),
            order_id=str(data.get("latestOrderId") or ""),
            test="testPurchase" in data,
            acknowledged=data.get("acknowledgementState") == "ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED",
        )

    async def product(self, product_id: str, token: str) -> GoogleProduct:
        path = f"/{self._package}/purchases/products/{quote(product_id, safe='')}/tokens/{quote(token, safe='')}"
        data = await self._get(path)
        return GoogleProduct(
            product_id=product_id,
            purchased=data.get("purchaseState") == 0,
            account_token=str(data.get("obfuscatedExternalAccountId") or "").lower(),
            order_id=str(data.get("orderId") or ""),
            purchased_at=datetime.fromtimestamp(int(data.get("purchaseTimeMillis") or 0) / 1000, UTC),
            # purchaseType 0 : un achat de test (compte testeur de la console).
            test=data.get("purchaseType") == 0,
            acknowledged=data.get("acknowledgementState") == 1,
            consumed=data.get("consumptionState") == 1,
        )

    async def acknowledge_subscription(self, subscription_id: str, token: str) -> None:
        sub, tok = quote(subscription_id, safe=""), quote(token, safe="")
        await self._post(f"/{self._package}/purchases/subscriptions/{sub}/tokens/{tok}:acknowledge")

    async def acknowledge_product(self, product_id: str, token: str) -> None:
        product, tok = quote(product_id, safe=""), quote(token, safe="")
        await self._post(f"/{self._package}/purchases/products/{product}/tokens/{tok}:acknowledge")

    # ─── HTTP ───

    async def _get(self, path: str) -> dict[str, Any]:
        response = await self._call("GET", path)
        if response.status_code in (400, 404, 410):
            raise PurchaseRefusedError("Cet achat n'a pas pu être vérifié.")
        if response.status_code != 200:
            logger.warning("Google Play : %s refusé (%s)", path.split("/tokens/")[0], response.status_code)
            raise silent()
        data = response.json()
        return data if isinstance(data, dict) else {}

    async def _post(self, path: str) -> None:
        """Acquitter : un échec n'annule pas l'achat déjà vérifié (Google le rembourse au bout de 3 jours sans
        acquittement ; l'app le renverra au lancement)."""
        try:
            response = await self._call("POST", path)
        except StoreClosedError:
            return
        if response.status_code not in (200, 204):
            logger.warning("Google Play : acquittement refusé (%s)", response.status_code)

    async def _call(self, method: str, path: str) -> httpx.Response:
        if not self.enabled:
            raise closed()
        try:
            async with httpx.AsyncClient(transport=self._transport, timeout=self._timeout) as http:
                access = await self._access_token(http)
                return await http.request(method, API + path, headers={"Authorization": f"Bearer {access}"})
        except httpx.HTTPError as error:
            logger.warning("Google Play sans réponse (%s)", type(error).__name__)
            raise silent() from None
        except (KeyError, ValueError, OSError) as error:
            # Le fichier du compte de service est illisible : comme sans réglage.
            logger.warning("Google Play : compte de service illisible (%s)", type(error).__name__)
            raise closed() from None

    async def _access_token(self, http: httpx.AsyncClient) -> str:
        if self._token is not None and self._token[1] > time.time() + 60:
            return self._token[0]
        account = json.loads(Path(self._key_path).read_text(encoding="utf-8"))
        token_uri = str(account.get("token_uri") or DEFAULT_TOKEN_URI)
        issued = int(time.time())
        claims = {"iss": account["client_email"], "scope": SCOPE, "aud": token_uri, "iat": issued, "exp": issued + 3600}
        key = serialization.load_pem_private_key(str(account["private_key"]).encode(), password=None)
        if not isinstance(key, rsa.RSAPrivateKey):
            raise closed()
        assertion = _signed_jwt(claims, key)
        response = await http.post(
            token_uri, data={"grant_type": "urn:ietf:params:oauth:grant-type:jwt-bearer", "assertion": assertion}
        )
        if response.status_code != 200:
            logger.warning("Google Play : jeton d'accès refusé (%s)", response.status_code)
            raise silent()
        answer = response.json()
        self._token = (str(answer["access_token"]), time.time() + float(answer.get("expires_in", 3600)))
        return self._token[0]


def _signed_jwt(claims: dict[str, Any], key: rsa.RSAPrivateKey) -> str:
    def b64(data: bytes) -> str:
        return base64.urlsafe_b64encode(data).rstrip(b"=").decode()

    head = b64(json.dumps({"alg": "RS256", "typ": "JWT"}, separators=(",", ":")).encode())
    body = b64(json.dumps(claims, separators=(",", ":")).encode())
    signature = key.sign(f"{head}.{body}".encode(), padding.PKCS1v15(), hashes.SHA256())
    return f"{head}.{body}.{b64(signature)}"


_FRACTION = re.compile(r"\.(\d{6})\d+")


def _rfc3339(raw: Any) -> datetime | None:
    """« 2026-12-24T10:00:00.123456789Z » : Python lit six décimales au plus."""
    if not isinstance(raw, str) or not raw:
        return None
    try:
        return datetime.fromisoformat(_FRACTION.sub(r".\1", raw).replace("Z", "+00:00"))
    except ValueError:
        return None

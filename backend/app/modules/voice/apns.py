"""Le client du service de notifications d'Apple (APNs) : HTTP/2, authentifié par un jeton JWT ES256.

La clé (.p8) reste sur le disque du serveur, son chemin et son identifiant dans `.env` (DINIZ_APNS_KEY_PATH,
DINIZ_APNS_KEY_ID). Sans eux, rien ne part et rien n'échoue. Le jeton signé est gardé 50 minutes (Apple le refuse
au-delà d'une heure et n'aime pas qu'on en change trop souvent). Ni la clé ni le jeton ne sont jamais journalisés.
"""

import base64
import contextlib
import json
import logging
import time
from enum import StrEnum
from pathlib import Path
from typing import Any

import httpx
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.hazmat.primitives.asymmetric.utils import decode_dss_signature

from app.core.config import Settings

PRODUCTION_HOST = "api.push.apple.com"
SANDBOX_HOST = "api.sandbox.push.apple.com"
JWT_LIFETIME_S = 50 * 60
TIMEOUT_S = 10.0
# Les réponses d'Apple qui disent que le jeton du téléphone ne vaut plus rien : il est effacé.
_GONE_REASONS = {"BadDeviceToken", "Unregistered", "DeviceTokenNotForTopic"}
# Les réponses qui disent que notre jeton JWT ne vaut plus : on en signe un autre au prochain envoi.
_STALE_JWT_REASONS = {"ExpiredProviderToken", "InvalidProviderToken"}
_log = logging.getLogger("diniz.push")


class Delivery(StrEnum):
    SENT = "sent"
    GONE = "gone"  # jeton refusé par Apple : à effacer
    FAILED = "failed"  # erreur passagère, ou réglage faux : rien à effacer


def _b64url(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode()


class ApnsClient:
    def __init__(self, settings: Settings, transport: httpx.AsyncBaseTransport | None = None) -> None:
        self._key_path = settings.apns_key_path
        self._key_id = settings.apns_key_id
        self._team_id = settings.apns_team_id
        self.bundle_id = settings.apns_bundle_id
        self._transport = transport
        self._key: ec.EllipticCurvePrivateKey | None = None
        self._broken = False
        self._jwt: tuple[str, float] | None = None
        self._client: httpx.AsyncClient | None = None

    @property
    def enabled(self) -> bool:
        """Vrai quand les réglages sont là et la clé lisible."""
        if self._broken or not (self._key_path and self._key_id and self._team_id and self.bundle_id):
            return False
        return self._load_key() is not None

    def _load_key(self) -> ec.EllipticCurvePrivateKey | None:
        if self._key is None and not self._broken:
            try:
                key = serialization.load_pem_private_key(Path(self._key_path).read_bytes(), password=None)
            except (OSError, ValueError, TypeError):
                key = None
            if not isinstance(key, ec.EllipticCurvePrivateKey):
                # Jamais le contenu du fichier : seulement le fait qu'il ne convient pas.
                _log.warning("Clé APNs illisible ou d'un autre type : les notifications Apple restent éteintes.")
                self._broken = True
                return None
            self._key = key
        return self._key

    def _bearer(self) -> str:
        """Le jeton JWT ES256 signé par notre clé, gardé 50 minutes."""
        now = time.time()
        if self._jwt is not None and now - self._jwt[1] < JWT_LIFETIME_S:
            return self._jwt[0]
        key = self._load_key()
        assert key is not None
        header = _b64url(json.dumps({"alg": "ES256", "kid": self._key_id}, separators=(",", ":")).encode())
        claims = _b64url(json.dumps({"iss": self._team_id, "iat": int(now)}, separators=(",", ":")).encode())
        signing_input = f"{header}.{claims}".encode()
        r, s = decode_dss_signature(key.sign(signing_input, ec.ECDSA(hashes.SHA256())))
        signature = _b64url(r.to_bytes(32, "big") + s.to_bytes(32, "big"))
        token = f"{header}.{claims}.{signature}"
        self._jwt = (token, now)
        return token

    def _http(self) -> httpx.AsyncClient:
        if self._client is None:
            self._client = httpx.AsyncClient(http2=True, timeout=TIMEOUT_S, transport=self._transport)
        return self._client

    async def send(
        self,
        device_token: str,
        payload: dict[str, Any],
        *,
        sandbox: bool,
        push_type: str,
        topic: str,
        priority: int = 10,
        expiration: int | None = None,
        collapse_id: str | None = None,
    ) -> Delivery:
        """Envoie une notification à un téléphone. Ne lève jamais : le résultat dit s'il faut effacer le jeton."""
        if not self.enabled:
            return Delivery.FAILED
        headers = {
            "authorization": f"bearer {self._bearer()}",
            "apns-topic": topic,
            "apns-push-type": push_type,
            "apns-priority": str(priority),
        }
        if expiration is not None:
            headers["apns-expiration"] = str(expiration)
        if collapse_id:
            headers["apns-collapse-id"] = collapse_id[:64]
        host = SANDBOX_HOST if sandbox else PRODUCTION_HOST
        try:
            response = await self._http().post(
                f"https://{host}/3/device/{device_token}",
                content=json.dumps(payload, ensure_ascii=False, separators=(",", ":")).encode(),
                headers=headers,
            )
        except httpx.HTTPError as error:
            _log.warning("APNs injoignable (%s)", type(error).__name__)
            return Delivery.FAILED
        if response.status_code == 200:
            return Delivery.SENT
        reason = ""
        with contextlib.suppress(ValueError, AttributeError):
            reason = str(response.json().get("reason", ""))
        if response.status_code == 410 or reason in _GONE_REASONS:
            return Delivery.GONE
        if reason in _STALE_JWT_REASONS:
            self._jwt = None
        _log.warning("APNs a refusé une notification : %s %s", response.status_code, reason)
        return Delivery.FAILED

    async def close(self) -> None:
        if self._client is not None:
            await self._client.aclose()
            self._client = None

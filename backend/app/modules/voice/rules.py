"""Les règles des appels audio, sans base ni réseau."""

import base64
import binascii
import hashlib
import hmac
import uuid
from datetime import datetime, timedelta

# Sans réponse en 45 s, l'appel est manqué.
RING_TIMEOUT = timedelta(seconds=45)
# Les identifiants du relais TURN valent une heure.
TURN_TTL = timedelta(hours=1)
# Une charge de signalisation (chiffrée, opaque) : 16 Ko au plus une fois décodée.
MAX_SIGNAL = 16 * 1024
# Les tailles des clés publiques de l'échange hybride (protocole commun).
X25519_SIZE = 32
MLKEM_PUBLIC_SIZE = 1184
MLKEM_CIPHERTEXT_SIZE = 1088

# Les états où l'appel occupe encore ses deux parties.
LIVE_STATES = ("ringing", "active")


def decoded_size(value: str) -> int | None:
    """La taille en octets d'un texte en base64 standard, ou None s'il n'en est pas."""
    try:
        return len(base64.b64decode(value, validate=True))
    except (binascii.Error, ValueError):
        return None


def rang_out(created_at: datetime, now: datetime) -> bool:
    return now - created_at >= RING_TIMEOUT


def turn_credentials(secret: str, account_id: uuid.UUID, now: datetime) -> tuple[str, str]:
    """Les identifiants temporaires de coturn (`use-auth-secret`) : `<expiration unix>:<compte>` et
    base64(HMAC-SHA1(secret, nom))."""
    expires = int((now + TURN_TTL).timestamp())
    username = f"{expires}:{account_id.hex}"
    digest = hmac.new(secret.encode(), username.encode(), hashlib.sha1).digest()
    return username, base64.b64encode(digest).decode()


def turn_urls(host: str, port: int = 3478) -> list[str]:
    return [f"stun:{host}:{port}", f"turn:{host}:{port}?transport=udp", f"turn:{host}:{port}?transport=tcp"]

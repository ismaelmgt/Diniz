"""Les règles pures des directs : le jeton d'accès à une salle LiveKit (un JWT signé HS256), et combien de temps un
direct oublié reste « en direct »."""

import base64
import hashlib
import hmac
import json
from collections.abc import Mapping
from datetime import datetime, timedelta

# Un direct jamais terminé (l'app fermée d'un coup) cesse d'être annoncé au bout de ce temps.
MAX_LENGTH = timedelta(hours=6)
# Une clé publique ML-DSA-65 (FIPS 204) : 1952 octets.
MLDSA65_PUBLIC_KEY_BYTES = 1952
# Une petite image JPEG du direct, pour sa vignette, pas une photo.
SNAPSHOT_MAX_BYTES = 400 * 1024
# Un jeton ne sert qu'à entrer : LiveKit renouvelle lui-même celui de qui est dans la salle. Court, il ne laisse pas
# revenir, avec un vieux jeton, quelqu'un qui a été bloqué ou retiré (le ménage de chaque minute le fait sortir).
TOKEN_TTL = timedelta(minutes=10)


def room_name(stream_id: str) -> str:
    return f"live-{stream_id}"


def _b64(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode()


def access_token(
    api_key: str, api_secret: str, *, identity: str, name: str, room: str, can_publish: bool, now: datetime
) -> str:
    """Le jeton LiveKit d'une personne pour une salle : l'artiste publie, ses abonnés regardent seulement."""
    header = {"alg": "HS256", "typ": "JWT"}
    claims = {
        "iss": api_key,
        "sub": identity,
        "name": name,
        "nbf": int(now.timestamp()) - 10,
        "exp": int((now + TOKEN_TTL).timestamp()),
        "video": {
            "room": room,
            "roomJoin": True,
            "canPublish": can_publish,
            "canSubscribe": True,
            "canPublishData": True,  # la clé d'un direct chiffré passe par les messages de la salle
        },
    }

    return _signed(header, claims, api_secret)


def admin_token(api_key: str, api_secret: str, *, room: str, create: bool, now: datetime) -> str:
    """Le jeton du serveur Diniz pour administrer une salle (lister, faire sortir, fermer) : une minute."""
    grants: dict[str, object] = {"room": room, "roomAdmin": True}
    if create:
        grants["roomCreate"] = True  # fermer une salle demande ce droit
    claims = {
        "iss": api_key,
        "sub": "diniz",
        "nbf": int(now.timestamp()) - 10,
        "exp": int((now + timedelta(minutes=1)).timestamp()),
        "video": grants,
    }
    return _signed({"alg": "HS256", "typ": "JWT"}, claims, api_secret)


def _signed(header: Mapping[str, object], claims: Mapping[str, object], api_secret: str) -> str:
    def part(value: Mapping[str, object]) -> str:
        return _b64(json.dumps(value, separators=(",", ":")).encode())

    signing = f"{part(header)}.{part(claims)}"
    signature = hmac.new(api_secret.encode(), signing.encode(), hashlib.sha256).digest()
    return f"{signing}.{_b64(signature)}"

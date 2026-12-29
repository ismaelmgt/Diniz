"""Des transactions signées d'essai, fabriquées avec `cryptography` : une fausse chaîne « à la Apple » (racine,
intermédiaire, signataire, avec les marques d'Apple) et la chaîne d'un seul certificat de Xcode (fichier .storekit).

Jamais de vraie clé ni de vraie transaction : tout est créé à chaque essai.
"""

import base64
import json
import uuid
from dataclasses import dataclass
from datetime import UTC, datetime, timedelta
from typing import Any

from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.hazmat.primitives.asymmetric.utils import decode_dss_signature
from cryptography.x509.oid import NameOID

from app.modules.store.apple import INTERMEDIATE_OID, LEAF_OID

BUNDLE = "app.diniz.ios"


def _name(common: str) -> x509.Name:
    return x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, common)])


def _certificate(
    subject: str,
    key: ec.EllipticCurvePrivateKey,
    issuer: str,
    issuer_key: ec.EllipticCurvePrivateKey,
    *,
    ca: bool,
    marks: tuple[x509.ObjectIdentifier, ...] = (),
    days: int = 365,
) -> x509.Certificate:
    start = datetime.now(UTC) - timedelta(days=1)
    builder = (
        x509.CertificateBuilder()
        .subject_name(_name(subject))
        .issuer_name(_name(issuer))
        .public_key(key.public_key())
        .serial_number(x509.random_serial_number())
        .not_valid_before(start)
        .not_valid_after(start + timedelta(days=days))
        .add_extension(x509.BasicConstraints(ca=ca, path_length=None), critical=True)
    )
    for mark in marks:
        builder = builder.add_extension(x509.UnrecognizedExtension(mark, b"\x05\x00"), critical=False)
    algorithm = hashes.SHA384() if isinstance(issuer_key.curve, ec.SECP384R1) else hashes.SHA256()
    return builder.sign(issuer_key, algorithm)


@dataclass
class Chain:
    root: x509.Certificate
    certificates: list[x509.Certificate]
    signer: ec.EllipticCurvePrivateKey


def apple_like_chain(*, marks: bool = True) -> Chain:
    """Une chaîne comme celle d'Apple : racine P-384, intermédiaire, signataire P-256."""
    root_key = ec.generate_private_key(ec.SECP384R1())
    middle_key = ec.generate_private_key(ec.SECP384R1())
    leaf_key = ec.generate_private_key(ec.SECP256R1())
    root = _certificate("Essai Root CA", root_key, "Essai Root CA", root_key, ca=True, days=3650)
    middle = _certificate(
        "Essai WWDR", middle_key, "Essai Root CA", root_key, ca=True, marks=(INTERMEDIATE_OID,) if marks else ()
    )
    leaf = _certificate(
        "Essai StoreKit", leaf_key, "Essai WWDR", middle_key, ca=False, marks=(LEAF_OID,) if marks else ()
    )
    return Chain(root=root, certificates=[leaf, middle, root], signer=leaf_key)


def xcode_chain() -> Chain:
    """La chaîne d'une transaction signée par Xcode : un seul certificat, émis par lui-même."""
    key = ec.generate_private_key(ec.SECP256R1())
    certificate = _certificate("StoreKit Testing in Xcode", key, "StoreKit Testing in Xcode", key, ca=True)
    return Chain(root=certificate, certificates=[certificate], signer=key)


def _b64(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode()


def sign(payload: dict[str, Any], chain: Chain) -> str:
    """Un JWS ES256 avec la chaîne dans `x5c`, comme ceux de StoreKit 2."""
    header = {
        "alg": "ES256",
        "x5c": [base64.b64encode(c.public_bytes(serialization.Encoding.DER)).decode() for c in chain.certificates],
    }
    head = _b64(json.dumps(header).encode())
    body = _b64(json.dumps(payload).encode())
    r, s = decode_dss_signature(chain.signer.sign(f"{head}.{body}".encode(), ec.ECDSA(hashes.SHA256())))
    return f"{head}.{body}.{_b64(r.to_bytes(32, 'big') + s.to_bytes(32, 'big'))}"


def _ms(moment: datetime) -> int:
    return int(moment.timestamp() * 1000)


def transaction(
    account_id: uuid.UUID | str,
    product_id: str,
    *,
    environment: str = "Xcode",
    transaction_id: str | None = None,
    original_id: str | None = None,
    expires: datetime | None = None,
    revoked: datetime | None = None,
    bundle: str = BUNDLE,
) -> dict[str, Any]:
    """Le contenu d'une transaction StoreKit 2 : un abonnement si `expires` est donné, sinon un consommable."""
    now = datetime.now(UTC)
    tid = transaction_id or str(uuid.uuid4().int)[:16]
    payload: dict[str, Any] = {
        "transactionId": tid,
        "originalTransactionId": original_id or tid,
        "bundleId": bundle,
        "productId": product_id,
        "purchaseDate": _ms(now),
        "type": "Auto-Renewable Subscription" if expires else "Consumable",
        "appAccountToken": str(account_id),
        "environment": environment,
        "signedDate": _ms(now),
    }
    if expires is not None:
        payload["expiresDate"] = _ms(expires)
    if revoked is not None:
        payload["revocationDate"] = _ms(revoked)
    return payload


def notification(kind: str, signed_transaction: str, environment: str = "Xcode", subtype: str = "") -> dict[str, Any]:
    """Le contenu d'une notification serveur v2."""
    return {
        "notificationType": kind,
        "subtype": subtype,
        "notificationUUID": str(uuid.uuid4()),
        "version": "2.0",
        "signedDate": _ms(datetime.now(UTC)),
        "data": {"bundleId": BUNDLE, "environment": environment, "signedTransactionInfo": signed_transaction},
    }

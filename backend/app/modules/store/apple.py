"""Les transactions signées de l'App Store (StoreKit 2) et les notifications serveur v2 d'Apple, vérifiées ici.

Une transaction est un JWS (ES256). Son en-tête porte la chaîne `x5c` : le certificat qui a signé, celui d'Apple
qui l'a émis, puis Apple Root CA G3. On vérifie chaque maillon jusqu'à notre copie du certificat racine
(`apple_root_ca_g3.cer`, rangée dans le dépôt), la validité de chacun à la date de la signature, les marques d'Apple
(OID 1.2.840.113635.100.6.11.1 sur le signataire, 1.2.840.113635.100.6.2.1 sur l'intermédiaire), puis la signature.

Essais locaux : une transaction du fichier .storekit de Xcode est signée par Xcode, pas par Apple. Avec le réglage
`DINIZ_STORE_ACCEPT_XCODE` (jamais en production), elle est acceptée si sa propre chaîne est cohérente, que sa
signature est juste et qu'elle se dit `environment = Xcode`.
"""

import base64
import json
from dataclasses import dataclass
from datetime import UTC, datetime
from functools import cache
from pathlib import Path
from typing import Any

from cryptography import x509
from cryptography.exceptions import InvalidSignature
from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.hazmat.primitives.asymmetric.utils import encode_dss_signature
from cryptography.x509.oid import ObjectIdentifier

from app.core.errors import PurchaseRefusedError

ROOT_PATH = Path(__file__).with_name("apple_root_ca_g3.cer")
LEAF_OID = ObjectIdentifier("1.2.840.113635.100.6.11.1")
INTERMEDIATE_OID = ObjectIdentifier("1.2.840.113635.100.6.2.1")

PRODUCTION, SANDBOX, XCODE = "Production", "Sandbox", "Xcode"


@cache
def apple_root() -> x509.Certificate:
    return x509.load_der_x509_certificate(ROOT_PATH.read_bytes())


@dataclass(frozen=True)
class AppleTransaction:
    transaction_id: str
    original_transaction_id: str
    product_id: str
    bundle_id: str
    app_account_token: str
    environment: str
    kind: str  # « Auto-Renewable Subscription », « Consumable »…
    purchased_at: datetime
    expires_at: datetime | None
    revoked_at: datetime | None


@dataclass(frozen=True)
class AppleNotification:
    notification_type: str
    subtype: str
    environment: str
    bundle_id: str
    transaction: AppleTransaction | None


def unverifiable() -> PurchaseRefusedError:
    return PurchaseRefusedError("Cet achat n'a pas pu être vérifié.")


class AppleVerifier:
    """Vérifie un JWS de l'App Store. `root` : le certificat racine de confiance (Apple Root CA G3 ; un autre dans
    les essais de la vérification elle-même)."""

    def __init__(
        self,
        bundle_id: str,
        *,
        accept_sandbox: bool,
        accept_xcode: bool,
        root: x509.Certificate | None = None,
    ) -> None:
        self._bundle_id = bundle_id
        self._sandbox = accept_sandbox
        self._xcode = accept_xcode
        self._root = root or apple_root()

    def transaction(self, jws: str) -> AppleTransaction:
        """Une transaction signée, vérifiée, de notre app et d'un environnement accepté."""
        payload = self.verify(jws)
        found = _transaction(payload)
        if found.bundle_id != self._bundle_id:
            raise PurchaseRefusedError("Cet achat vient d'une autre app.")
        return found

    def notification(self, signed_payload: str) -> AppleNotification:
        """Une notification serveur v2, vérifiée, avec sa transaction vérifiée elle aussi (s'il y en a une)."""
        payload = self.verify(signed_payload)
        data = payload.get("data") or {}
        bundle = str(data.get("bundleId") or "")
        if bundle and bundle != self._bundle_id:
            raise PurchaseRefusedError("Cet achat vient d'une autre app.")
        signed = data.get("signedTransactionInfo")
        return AppleNotification(
            notification_type=str(payload.get("notificationType") or ""),
            subtype=str(payload.get("subtype") or ""),
            environment=str(data.get("environment") or ""),
            bundle_id=bundle,
            transaction=self.transaction(signed) if isinstance(signed, str) and signed else None,
        )

    def verify(self, jws: str) -> dict[str, Any]:
        """Le contenu d'un JWS dont la chaîne et la signature sont justes, dans un environnement accepté."""
        try:
            head, body, signature = jws.strip().split(".")
            header = json.loads(_unb64(head))
            payload = json.loads(_unb64(body))
            raw_signature = _unb64(signature)
            chain = [x509.load_der_x509_certificate(base64.b64decode(c)) for c in header.get("x5c") or []]
        except (ValueError, TypeError, AttributeError):
            raise unverifiable() from None
        if header.get("alg") != "ES256" or not chain or not isinstance(payload, dict):
            raise unverifiable()
        signed_at = _moment(payload.get("signedDate")) or datetime.now(UTC)
        # Une transaction porte son environnement ; une notification, dans `data` (ou `summary`).
        inner = payload.get("data") or payload.get("summary") or {}
        nested = inner.get("environment") if isinstance(inner, dict) else ""
        environment = str(payload.get("environment") or nested or "")
        try:
            _check_apple_chain(chain, self._root, signed_at)
        except (ValueError, TypeError, InvalidSignature):
            # Pas signé par Apple : seule une transaction de Xcode peut passer, et seulement en essai local.
            if not (self._xcode and environment == XCODE):
                raise unverifiable() from None
            try:
                _check_own_chain(chain)
            except (ValueError, TypeError, InvalidSignature):
                raise unverifiable() from None
        else:
            if environment == XCODE:
                raise unverifiable()
        _check_signature(chain[0], f"{head}.{body}".encode(), raw_signature)
        if environment == SANDBOX and not self._sandbox:
            raise PurchaseRefusedError("Les achats d'essai ne sont pas acceptés ici.")
        if environment not in (PRODUCTION, SANDBOX, XCODE):
            raise unverifiable()
        return payload


def _check_apple_chain(chain: list[x509.Certificate], root: x509.Certificate, at: datetime) -> None:
    """Signataire ← intermédiaire d'Apple ← notre certificat racine ; chacun valide à la date de la signature."""
    if len(chain) != 3:
        raise ValueError("chaine_incomplete")
    leaf, intermediate, top = chain
    if top.fingerprint(hashes.SHA256()) != root.fingerprint(hashes.SHA256()):
        raise ValueError("racine_inconnue")
    for certificate, issuer in ((leaf, intermediate), (intermediate, root)):
        certificate.verify_directly_issued_by(issuer)
        if not certificate.not_valid_before_utc <= at <= certificate.not_valid_after_utc:
            raise ValueError("certificat_perime")
    constraints = intermediate.extensions.get_extension_for_class(x509.BasicConstraints).value
    if not constraints.ca:
        raise ValueError("intermediaire_sans_autorite")
    try:
        leaf.extensions.get_extension_for_oid(LEAF_OID)
        intermediate.extensions.get_extension_for_oid(INTERMEDIATE_OID)
    except x509.ExtensionNotFound:
        raise ValueError("marque_apple_absente") from None


def _check_own_chain(chain: list[x509.Certificate]) -> None:
    """La chaîne de Xcode : chaque certificat émis par le suivant, le dernier par lui-même."""
    for certificate, issuer in zip(chain, [*chain[1:], chain[-1]], strict=True):
        certificate.verify_directly_issued_by(issuer)


def _check_signature(signer: x509.Certificate, signed: bytes, signature: bytes) -> None:
    key = signer.public_key()
    if not isinstance(key, ec.EllipticCurvePublicKey) or len(signature) != 64:
        raise unverifiable()
    der = encode_dss_signature(int.from_bytes(signature[:32], "big"), int.from_bytes(signature[32:], "big"))
    try:
        key.verify(der, signed, ec.ECDSA(hashes.SHA256()))
    except InvalidSignature:
        raise unverifiable() from None


def _transaction(payload: dict[str, Any]) -> AppleTransaction:
    try:
        return AppleTransaction(
            transaction_id=str(payload["transactionId"]),
            original_transaction_id=str(payload.get("originalTransactionId") or payload["transactionId"]),
            product_id=str(payload["productId"]),
            bundle_id=str(payload.get("bundleId") or ""),
            app_account_token=str(payload.get("appAccountToken") or "").lower(),
            environment=str(payload.get("environment") or ""),
            kind=str(payload.get("type") or ""),
            purchased_at=_moment(payload.get("purchaseDate")) or datetime.now(UTC),
            expires_at=_moment(payload.get("expiresDate")),
            revoked_at=_moment(payload.get("revocationDate")),
        )
    except KeyError:
        raise unverifiable() from None


def _moment(milliseconds: Any) -> datetime | None:
    """Les dates d'Apple : des millisecondes depuis 1970."""
    if isinstance(milliseconds, int | float) and not isinstance(milliseconds, bool):
        return datetime.fromtimestamp(milliseconds / 1000, UTC)
    return None


def _unb64(part: str) -> bytes:
    return base64.urlsafe_b64decode(part + "=" * (-len(part) % 4))

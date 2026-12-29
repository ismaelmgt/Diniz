"""Les achats : l'abonnement Collab et les licences, vérifiés auprès d'Apple ou de Google, rattachés à un compte.

Un achat porte l'UUID du compte qui paie (`appAccountToken` sur l'iPhone, `obfuscatedAccountId` sur Android) : le
serveur refuse un achat rattaché à un autre compte, et une transaction déjà utilisée. Le droit à Collab
(`collab_until`) est recalculé à chaque achat vérifié et à chaque notification d'Apple (renouvellement, remboursement,
révocation) : la plus lointaine fin d'abonnement encore valable.
"""

import hashlib
import uuid
from datetime import UTC, datetime

from sqlalchemy.ext.asyncio import AsyncSession

from app.core.config import Settings
from app.core.errors import NotFoundError, PurchaseRefusedError
from app.modules.collab_access.schemas import CollabOut
from app.modules.collab_access.service import CollabAccessService
from app.modules.identity.schemas import AccountOut
from app.modules.identity.service import IdentityService
from app.modules.store.apple import SANDBOX, AppleTransaction, AppleVerifier
from app.modules.store.google import GooglePlay, closed
from app.modules.store.models import StoreTransaction
from app.modules.store.products import GOOGLE_SUBSCRIPTION, SUBSCRIPTIONS, is_licence, is_subscription
from app.modules.store.repository import StoreRepository
from app.modules.store.schemas import VerifiedPurchase

APPLE, GOOGLE = "apple", "google"
# Un abonnement Google qui donne encore accès jusqu'à sa date de fin (annulé : il ne se renouvellera pas).
GOOGLE_VALID = {"SUBSCRIPTION_STATE_ACTIVE", "SUBSCRIPTION_STATE_CANCELED", "SUBSCRIPTION_STATE_IN_GRACE_PERIOD"}
# Notifications d'Apple qui retirent l'achat, ou le rendent.
REVOKING = {"REFUND", "REVOKE"}
RESTORING = {"REFUND_REVERSED"}


def _now() -> datetime:
    return datetime.now(UTC)


def _aware(moment: datetime) -> datetime:
    return moment if moment.tzinfo else moment.replace(tzinfo=UTC)


def not_yours() -> PurchaseRefusedError:
    return PurchaseRefusedError("Cet achat n'est pas rattaché à ton compte.")


def already_used() -> PurchaseRefusedError:
    return PurchaseRefusedError("Cet achat a déjà servi.")


def wrong_product() -> PurchaseRefusedError:
    return PurchaseRefusedError("Ce produit ne correspond pas à cette offre.")


def licence_elsewhere() -> PurchaseRefusedError:
    return PurchaseRefusedError("Une licence s'achète depuis l'œuvre.")


def no_test_purchases() -> PurchaseRefusedError:
    return PurchaseRefusedError("Les achats d'essai ne sont pas acceptés ici.")


class StoreService:
    def __init__(
        self,
        store: StoreRepository,
        collab: CollabAccessService,
        identity: IdentityService,
        apple: AppleVerifier,
        google: GooglePlay,
        accept_sandbox: bool,
    ) -> None:
        self._store = store
        self._collab = collab
        self._identity = identity
        self._apple = apple
        self._google = google
        self._sandbox = accept_sandbox

    @classmethod
    def for_session(cls, session: AsyncSession, settings: Settings, google: GooglePlay | None = None) -> "StoreService":
        return cls(
            StoreRepository(session),
            CollabAccessService.for_session(session, settings),
            IdentityService.for_session(session),
            AppleVerifier(
                settings.store_bundle_id,
                accept_sandbox=settings.store_sandbox_accepted,
                accept_xcode=settings.store_xcode_accepted,
            ),
            google or GooglePlay(settings),
            settings.store_sandbox_accepted,
        )

    # ─── L'abonnement Collab ───

    async def apple_transaction(self, me: AccountOut, jws: str) -> CollabOut:
        """Après un achat, et au lancement (`Transaction.currentEntitlements`) : l'abonnement vérifié, puis le droit."""
        transaction = self._apple.transaction(jws)
        if not is_subscription(transaction.product_id):
            raise licence_elsewhere()
        if transaction.app_account_token != str(me.id):
            raise not_yours()
        await self._keep_apple(transaction, me.id, "subscription")
        await self._refresh(me.id)
        return await self._collab.status(me.id)

    async def google_purchase(self, me: AccountOut, product_id: str, token: str) -> CollabOut:
        if not is_subscription(product_id):
            raise licence_elsewhere()
        if not self._google.enabled:
            raise closed()
        found = await self._google.subscription(token)
        if found.product_id != GOOGLE_SUBSCRIPTION or found.plan not in SUBSCRIPTIONS.values():
            raise wrong_product()
        if found.test and not self._sandbox:
            raise no_test_purchases()
        if found.account_token != str(me.id):
            raise not_yours()
        digest = _token_digest(token)
        row = await self._store.transaction(GOOGLE, digest)
        if row is not None and row.account_id != me.id:
            raise not_yours()
        expires = found.expires_at if found.state in GOOGLE_VALID else None
        if row is None:
            await self._store.add(
                StoreTransaction(
                    platform=GOOGLE,
                    transaction_id=digest,
                    original_transaction_id=digest,
                    account_id=me.id,
                    product_id=f"{GOOGLE_SUBSCRIPTION}.{found.plan}",
                    kind="subscription",
                    environment=SANDBOX if found.test else "Production",
                    order_id=found.order_id[:64],
                    purchased_at=_now(),
                    expires_at=expires,
                )
            )
        else:
            row.product_id, row.expires_at = f"{GOOGLE_SUBSCRIPTION}.{found.plan}", expires
            row.order_id = found.order_id[:64]
            row.updated_at = _now()
        if not found.acknowledged and found.state == "SUBSCRIPTION_STATE_ACTIVE":
            await self._google.acknowledge_subscription(GOOGLE_SUBSCRIPTION, token)
        await self._refresh(me.id)
        return await self._collab.status(me.id)

    async def apple_notification(self, signed_payload: str) -> None:
        """Une notification serveur v2 d'Apple (renouvellement, expiration, remboursement, révocation…), vérifiée."""
        notification = self._apple.notification(signed_payload)
        transaction = notification.transaction
        if transaction is None:
            return
        subscription = is_subscription(transaction.product_id)
        if not subscription and not is_licence(transaction.product_id):
            return
        account_id = await self._store.account_of_original(APPLE, transaction.original_transaction_id)
        if account_id is None:
            account_id = await self._account(transaction.app_account_token)
        if account_id is None:
            return  # un achat que nous ne connaissons pas : rien à rattacher
        row = await self._store.transaction(APPLE, transaction.transaction_id)
        if row is None and not subscription:
            return  # une licence jamais remise à DINIZ : aucune licence n'a été créée
        if row is None:
            row = await self._keep_apple(transaction, account_id, "subscription")
        else:
            row.expires_at, row.revoked_at = transaction.expires_at, transaction.revoked_at
        if notification.notification_type in REVOKING or transaction.revoked_at is not None:
            row.state = "refunded"
            row.revoked_at = transaction.revoked_at or _now()
        elif notification.notification_type in RESTORING:
            row.state, row.revoked_at = "active", None
        row.updated_at = _now()
        if subscription:
            await self._refresh(account_id)
        else:
            await self._store.save()

    # ─── Les licences (module licences seulement) ───

    async def licence_purchase(
        self, me: AccountOut, product_id: str, apple_jws: str, google_token: str
    ) -> VerifiedPurchase:
        """Une licence payée : vérifiée (produit, compte, transaction neuve) et enregistrée. Ne valide pas la session :
        la licence se valide avec elle."""
        if not is_licence(product_id):
            raise wrong_product()
        if apple_jws.strip():
            transaction = self._apple.transaction(apple_jws)
            if transaction.product_id != product_id:
                raise wrong_product()
            if transaction.app_account_token != str(me.id):
                raise not_yours()
            if transaction.revoked_at is not None:
                raise PurchaseRefusedError("Cet achat a été remboursé.")
            if await self._store.transaction(APPLE, transaction.transaction_id) is not None:
                raise already_used()
            row = await self._keep_apple(transaction, me.id, "licence")
        elif google_token.strip():
            if not self._google.enabled:
                raise closed()
            found = await self._google.product(product_id, google_token)
            if not found.purchased:
                raise PurchaseRefusedError("Cet achat n'est pas encore payé.")
            if found.test and not self._sandbox:
                raise no_test_purchases()
            if found.account_token != str(me.id):
                raise not_yours()
            digest = _token_digest(google_token)
            if await self._store.transaction(GOOGLE, digest) is not None:
                raise already_used()
            row = await self._store.add(
                StoreTransaction(
                    platform=GOOGLE,
                    transaction_id=digest,
                    original_transaction_id=digest,
                    account_id=me.id,
                    product_id=product_id,
                    kind="licence",
                    environment=SANDBOX if found.test else "Production",
                    order_id=found.order_id[:64],
                    purchased_at=found.purchased_at,
                )
            )
            if not found.acknowledged and not found.consumed:
                await self._google.acknowledge_product(product_id, google_token)
        else:
            raise PurchaseRefusedError("Joins la preuve d'achat de l'App Store ou de Google Play.")
        return VerifiedPurchase(
            id=row.id,
            platform=row.platform,
            product_id=row.product_id,
            environment=row.environment,
            purchased_at=_aware(row.purchased_at),
        )

    async def refunded(self, transaction_ids: list[uuid.UUID]) -> set[uuid.UUID]:
        """Parmi ces achats, ceux qu'Apple ou Google ont remboursés."""
        return await self._store.refunded(transaction_ids)

    # ─── Outils ───

    async def _keep_apple(self, transaction: AppleTransaction, account_id: uuid.UUID, kind: str) -> StoreTransaction:
        """La transaction, gardée (ou mise à jour) pour ce compte ; refusée si elle appartient à un autre."""
        owner = await self._store.account_of_original(APPLE, transaction.original_transaction_id)
        if owner is not None and owner != account_id:
            raise not_yours()
        row = await self._store.transaction(APPLE, transaction.transaction_id)
        if row is not None:
            if row.account_id != account_id:
                raise not_yours()
            row.expires_at, row.revoked_at = transaction.expires_at, transaction.revoked_at
            if transaction.revoked_at is not None:
                row.state = "refunded"
            row.updated_at = _now()
            return row
        return await self._store.add(
            StoreTransaction(
                platform=APPLE,
                transaction_id=transaction.transaction_id[:128],
                original_transaction_id=transaction.original_transaction_id[:128],
                account_id=account_id,
                product_id=transaction.product_id[:64],
                kind=kind,
                environment=transaction.environment,
                purchased_at=transaction.purchased_at,
                expires_at=transaction.expires_at,
                revoked_at=transaction.revoked_at,
                state="refunded" if transaction.revoked_at is not None else "active",
            )
        )

    async def _refresh(self, account_id: uuid.UUID) -> None:
        """Le droit à Collab : la fin la plus lointaine parmi ses abonnements encore valables. Valide la session."""
        alive = [
            row
            for row in await self._store.subscriptions_of(account_id)
            if row.state == "active" and row.revoked_at is None and row.expires_at is not None
        ]
        best = max(alive, key=lambda row: _aware(row.expires_at or _now()), default=None)
        if best is None or best.expires_at is None:
            await self._collab.set_subscription(account_id, None, "", "")
            return
        plan = SUBSCRIPTIONS.get(best.product_id, best.product_id.rsplit(".", 1)[-1])
        await self._collab.set_subscription(account_id, _aware(best.expires_at), plan, best.platform)

    async def _account(self, token: str) -> uuid.UUID | None:
        try:
            account_id = uuid.UUID(token)
            await self._identity.get_account(account_id)
        except (ValueError, NotFoundError):
            return None
        return account_id


def _token_digest(token: str) -> str:
    return hashlib.sha256(token.strip().encode()).hexdigest()

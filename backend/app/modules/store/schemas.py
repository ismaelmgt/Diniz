import uuid
from dataclasses import dataclass
from datetime import datetime

from pydantic import BaseModel, Field


class AppleTransactionIn(BaseModel):
    jws: str = Field(description="La transaction signée de StoreKit 2 (`jwsRepresentation`)")


class AppleNotificationIn(BaseModel):
    """Le corps d'une notification serveur v2 d'Apple."""

    signedPayload: str  # noqa: N815 (le nom choisi par Apple)


class GooglePurchaseIn(BaseModel):
    product_id: str = Field(description="app.diniz.collab (ou app.diniz.collab.mensuel / .annuel)")
    token: str = Field(description="Le jeton d'achat de Google Play (`purchaseToken`)")


class StoreAckOut(BaseModel):
    received: bool


@dataclass(frozen=True)
class VerifiedPurchase:
    """Une licence payée, vérifiée et rattachée au compte : la transaction neuve, enregistrée (pas encore validée)."""

    id: uuid.UUID
    platform: str
    product_id: str
    environment: str
    purchased_at: datetime

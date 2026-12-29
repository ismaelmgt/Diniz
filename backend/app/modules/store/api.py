from typing import Annotated

from fastapi import APIRouter, Depends, Request

from app.core.deps import SessionDep, SettingsDep
from app.core.errors import error_responses
from app.modules.collab_access.schemas import CollabOut
from app.modules.identity.api import CurrentAccount
from app.modules.store.schemas import AppleNotificationIn, AppleTransactionIn, GooglePurchaseIn, StoreAckOut
from app.modules.store.service import StoreService

router = APIRouter(prefix="/v1/store", tags=["achats"])


def _service(request: Request, session: SessionDep, settings: SettingsDep) -> StoreService:
    return StoreService.for_session(session, settings, request.app.state.google_play)


Service = Annotated[StoreService, Depends(_service)]


@router.post(
    "/apple/transactions",
    operation_id="sendAppleTransaction",
    summary="Un abonnement Collab acheté ou en cours (StoreKit 2) : vérifié, puis mon droit à Collab",
    responses=error_responses(401, 403),
)
async def apple_transaction(data: AppleTransactionIn, account: CurrentAccount, service: Service) -> CollabOut:
    return await service.apple_transaction(account, data.jws)


@router.post(
    "/apple/notifications",
    operation_id="receiveAppleNotification",
    summary="Notifications serveur v2 d'Apple (adresse à donner dans App Store Connect)",
    responses=error_responses(403),
    include_in_schema=False,
)
async def apple_notification(data: AppleNotificationIn, service: Service) -> StoreAckOut:
    await service.apple_notification(data.signedPayload)
    return StoreAckOut(received=True)


@router.post(
    "/google/purchases",
    operation_id="sendGooglePurchase",
    summary="Un abonnement Collab acheté sur Google Play : vérifié, acquitté, puis mon droit à Collab",
    responses=error_responses(401, 403, 503),
)
async def google_purchase(data: GooglePurchaseIn, account: CurrentAccount, service: Service) -> CollabOut:
    return await service.google_purchase(account, data.product_id, data.token)

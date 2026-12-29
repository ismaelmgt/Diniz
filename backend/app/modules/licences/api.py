import uuid
from typing import Annotated, Any

from fastapi import APIRouter, Depends, Query, Request, Response, status
from fastapi.responses import FileResponse

from app.core.deps import SessionDep, SettingsDep
from app.core.errors import error_responses
from app.modules.identity.api import CurrentAccount
from app.modules.licences.schemas import (
    LicenceIn,
    LicenceOfferIn,
    LicenceOfferOut,
    LicenceOut,
    RevenueOut,
    SellerIn,
    SellerOut,
)
from app.modules.licences.service import LicenceService

contents_router = APIRouter(prefix="/v1/contents", tags=["licences"])
router = APIRouter(prefix="/v1/licences", tags=["licences"])
me_router = APIRouter(prefix="/v1/me", tags=["licences"])


def _service(request: Request, session: SessionDep, settings: SettingsDep) -> LicenceService:
    return LicenceService.for_session(session, settings, request.app.state.google_play)


Service = Annotated[LicenceService, Depends(_service)]
_PDF: dict[int | str, dict[str, Any]] = {
    200: {"content": {"application/pdf": {"schema": {"type": "string", "format": "binary"}}}}
}
_FILE: dict[int | str, dict[str, Any]] = {
    200: {"content": {"application/octet-stream": {"schema": {"type": "string", "format": "binary"}}}}
}


@contents_router.get(
    "/{content_id}/licence",
    operation_id="getContentLicence",
    summary="La licence d'une œuvre : l'offre, les parts, les accords des co-auteurs, la raison d'un refus",
    responses=error_responses(401, 404),
)
async def offer(content_id: uuid.UUID, account: CurrentAccount, service: Service) -> LicenceOfferOut:
    return await service.offer(account, content_id)


@contents_router.put(
    "/{content_id}/licence",
    operation_id="setContentLicence",
    summary="Proposer (ou retirer) une licence sur mon œuvre (auteurs seulement)",
    responses=error_responses(400, 401, 403, 404, 409),
)
async def set_offer(
    content_id: uuid.UUID, data: LicenceOfferIn, account: CurrentAccount, service: Service
) -> LicenceOfferOut:
    return await service.set_offer(account, content_id, data)


@contents_router.post(
    "/{content_id}/licence/consent",
    operation_id="consentContentLicence",
    summary="Co-auteur : accepter la vente de la licence proposée",
    responses=error_responses(401, 403, 404, 409),
)
async def consent(content_id: uuid.UUID, account: CurrentAccount, service: Service) -> LicenceOfferOut:
    return await service.consent(account, content_id)


@me_router.get(
    "/licence-seller",
    operation_id="getLicenceSeller",
    summary="Ma déclaration d'âge pour vendre des licences",
    responses=error_responses(401),
)
async def seller(account: CurrentAccount, service: Service) -> SellerOut:
    return await service.seller(account)


@me_router.post(
    "/licence-seller",
    operation_id="declareLicenceSeller",
    summary="Déclarer avoir 18 ans ou plus (gardé avec sa date) pour vendre des licences",
    responses=error_responses(401),
)
async def declare(data: SellerIn, account: CurrentAccount, service: Service) -> SellerOut:
    return await service.declare(account, data.adult)


@router.post(
    "",
    operation_id="buyLicence",
    summary="Acheter une licence : l'achat vérifié, le numéro, le certificat inscrit à KHIS Rights",
    status_code=status.HTTP_201_CREATED,
    responses=error_responses(401, 403, 404, 409, 503),
)
async def buy(data: LicenceIn, account: CurrentAccount, service: Service) -> LicenceOut:
    return await service.buy(account, data)


@me_router.get(
    "/licences", operation_id="listMyLicences", summary="Mes licences achetées", responses=error_responses(401)
)
async def mine(account: CurrentAccount, service: Service) -> list[LicenceOut]:
    return await service.mine(account)


@me_router.get(
    "/revenue",
    operation_id="getMyRevenue",
    summary="Mes revenus des licences, pour un mois (le mois en cours par défaut)",
    responses=error_responses(401, 422),
)
async def revenue(
    account: CurrentAccount,
    service: Service,
    month: Annotated[str, Query(pattern=r"^(\d{4}-(0[1-9]|1[0-2]))?$", description="AAAA-MM")] = "",
) -> RevenueOut:
    return await service.revenue(account, month)


@router.get(
    "/{licence_id}",
    operation_id="getLicence",
    summary="Le certificat d'une de mes licences",
    responses=error_responses(401, 404),
)
async def licence(licence_id: uuid.UUID, account: CurrentAccount, service: Service) -> LicenceOut:
    return await service.licence(account, licence_id)


@router.get(
    "/{licence_id}/file",
    operation_id="getLicenceFile",
    summary="Le fichier original d'une de mes licences",
    response_class=FileResponse,
    responses={**_FILE, **error_responses(401, 403, 404)},
)
async def licence_file(licence_id: uuid.UUID, account: CurrentAccount, service: Service) -> FileResponse:
    path, filename = await service.file(account, licence_id)
    return FileResponse(path, filename=filename, media_type="application/octet-stream")


@router.get(
    "/{licence_id}/certificate.pdf",
    operation_id="getLicenceCertificate",
    summary="Le certificat d'une de mes licences, en PDF",
    response_class=Response,
    responses={**_PDF, **error_responses(401, 404)},
)
async def certificate(licence_id: uuid.UUID, account: CurrentAccount, service: Service) -> Response:
    pdf, filename = await service.certificate(account, licence_id)
    return Response(
        content=pdf, media_type="application/pdf", headers={"Content-Disposition": f'attachment; filename="{filename}"'}
    )

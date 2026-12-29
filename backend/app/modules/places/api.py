from typing import Annotated

from fastapi import APIRouter, Depends, Query

from app.core.errors import error_responses
from app.modules.identity.api import CurrentAccount
from app.modules.places.schemas import CityOut
from app.modules.places.service import PlaceService

router = APIRouter(prefix="/v1/places", tags=["lieux"])

Service = Annotated[PlaceService, Depends(PlaceService)]


@router.get(
    "/cities",
    operation_id="suggestCities",
    summary="Villes du monde qui commencent comme la saisie",
    responses=error_responses(401),
)
async def cities(
    account: CurrentAccount, service: Service, q: Annotated[str, Query(max_length=60)] = ""
) -> list[CityOut]:
    return await service.cities(q)

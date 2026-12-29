from typing import Annotated

from fastapi import APIRouter, Depends

from app.core.config import Settings, get_settings
from app.modules.catalog import service
from app.modules.catalog.schemas import DomainOut

router = APIRouter(prefix="/v1/domains", tags=["catalogue"])


@router.get("", operation_id="listDomains", summary="Lister les salons ouverts")
async def list_domains(settings: Annotated[Settings, Depends(get_settings)]) -> list[DomainOut]:
    return service.list_domains(settings.open_domains)

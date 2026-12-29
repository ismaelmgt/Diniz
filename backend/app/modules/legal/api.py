from fastapi import APIRouter
from fastapi.responses import HTMLResponse

from app.modules.legal.schemas import LegalPage, LegalTextOut
from app.modules.legal.service import LegalService, web_page

router = APIRouter(prefix="/v1/legal", tags=["legal"])


@router.get(
    "/{page}",
    operation_id="getLegalText",
    summary="Un texte légal : mentions légales, conditions d'utilisation ou politique de confidentialité",
)
async def text(page: LegalPage) -> LegalTextOut:
    return LegalService().text(page)


@router.get("/{page}/page", response_class=HTMLResponse, include_in_schema=False)
async def page(page: LegalPage) -> HTMLResponse:
    """Le même texte en page web publique : https://diniz.example.org/v1/legal/confidentialite/page."""
    return HTMLResponse(web_page(LegalService().text(page)))

from typing import Any

from fastapi import FastAPI, Request
from fastapi.responses import JSONResponse
from pydantic import BaseModel

from app.core.i18n import tr


class ErrorOut(BaseModel):
    """Erreur métier lisible : `message` peut être montré tel quel à l'utilisateur."""

    code: str
    message: str


class DomainError(Exception):
    """Erreur métier, traduite en réponse HTTP propre (jamais de trace brute côté client)."""

    status_code = 400
    code = "erreur_metier"

    def __init__(self, message: str) -> None:
        super().__init__(message)
        self.message = message


class NotFoundError(DomainError):
    status_code = 404
    code = "introuvable"


class ConflictError(DomainError):
    status_code = 409
    code = "conflit"


class UnauthorizedError(DomainError):
    status_code = 401
    code = "non_authentifie"


class TooManyAttemptsError(DomainError):
    """Trop d'essais : l'action est bloquée un moment (protection contre la force brute)."""

    status_code = 429
    code = "trop_d_essais"


class RuleViolationError(DomainError):
    """Une règle d'aura refuse l'action (plafond par œuvre, don à soi-même…)."""

    status_code = 403
    code = "regle_aura"


class ForbiddenError(DomainError):
    """L'action est réservée (équipe de modération) ou interdite à ce compte (suspendu)."""

    status_code = 403
    code = "interdit"


class CollabRequiredError(DomainError):
    """Collab est payant : cette action demande l'abonnement (ou l'invitation offerte, dans son projet)."""

    status_code = 403
    code = "collab_required"


class PurchaseRefusedError(DomainError):
    """Un achat que le serveur n'accepte pas : signature invalide, autre compte, transaction déjà utilisée…"""

    status_code = 403
    code = "achat_refuse"


class StoreClosedError(DomainError):
    """Les achats par cette boutique ne sont pas encore ouverts sur ce serveur."""

    status_code = 503
    code = "achats_fermes"


def install_error_handlers(app: FastAPI) -> None:
    @app.exception_handler(DomainError)
    async def _domain_error(_: Request, exc: DomainError) -> JSONResponse:
        headers = {"WWW-Authenticate": "Bearer"} if isinstance(exc, UnauthorizedError) else None
        return JSONResponse(
            status_code=exc.status_code, content={"code": exc.code, "message": tr(exc.message)}, headers=headers
        )


def error_responses(*statuses: int) -> dict[int | str, dict[str, Any]]:
    """Documente les erreurs métier d'une route dans le contrat OpenAPI."""
    return {status: {"model": ErrorOut} for status in statuses}

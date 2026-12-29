import uuid
from datetime import datetime
from typing import Annotated

from fastapi import APIRouter, Depends, Query, status

from app.core.deps import SessionDep, SettingsDep
from app.core.errors import error_responses
from app.modules.identity.api import CurrentAccount, CurrentModerator
from app.modules.moderation.schemas import (
    AppealCaseOut,
    AppealIn,
    AppealOut,
    AppealSettleIn,
    CaseDetailOut,
    CaseOut,
    ContactOut,
    DecisionIn,
    DecisionOut,
    JournalOut,
    NoticeOut,
    ProblemOut,
    SuspendedOut,
    TargetKind,
    TemplatesOut,
    TransparencyOut,
)
from app.modules.moderation.service import ModerationService

# Réservé à l'équipe (rôle accordé en ligne de commande sur le serveur), sauf la lecture d'une décision par
# un compte qu'elle concerne et le recours de son auteur (/notices), et les points de contact (/contact, public).
router = APIRouter(prefix="/v1/moderation", tags=["moderation"])

# Marque des routes de l'équipe : elles sortent du contrat des apps publiques (api/openapi.json) et ne restent que dans
# celui du moniteur (api/openapi-moniteur.json), voir tools/export_openapi.py.
TEAM = {"x-diniz-equipe": True}


def _service(session: SessionDep, settings: SettingsDep) -> ModerationService:
    return ModerationService.for_session(session, settings)


Service = Annotated[ModerationService, Depends(_service)]


@router.get(
    "/queue",
    operation_id="moderationQueue",
    openapi_extra=TEAM,
    summary="File de modération, le dossier le plus urgent d'abord",
    responses=error_responses(401, 403),
)
async def queue(
    _: CurrentModerator, service: Service, limit: Annotated[int, Query(ge=1, le=200)] = 50
) -> list[CaseOut]:
    return await service.queue(limit)


@router.get(
    "/cases/{target_kind}/{target}",
    operation_id="moderationCase",
    openapi_extra=TEAM,
    summary="Un dossier : la cible telle quelle, ses signalements et les décisions passées",
    responses=error_responses(401, 403, 404),
)
async def case(target_kind: TargetKind, target: str, _: CurrentModerator, service: Service) -> CaseDetailOut:
    return await service.case(target_kind, target)


@router.post(
    "/cases/{target_kind}/{target}/claim",
    operation_id="claimModerationCase",
    openapi_extra=TEAM,
    summary="Prendre un dossier (ses signalements passent « en cours »)",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401, 403),
)
async def claim(target_kind: TargetKind, target: str, _: CurrentModerator, service: Service) -> None:
    await service.claim(target_kind, target)


@router.post(
    "/decisions",
    operation_id="createModerationDecision",
    openapi_extra=TEAM,
    summary="Décider, avec une motivation que l'auteur lira",
    status_code=status.HTTP_201_CREATED,
    responses=error_responses(401, 403, 404),
)
async def decide(data: DecisionIn, moderator: CurrentModerator, service: Service) -> DecisionOut:
    return await service.decide(moderator, data)


@router.get(
    "/notices/{decision_id}",
    operation_id="getModerationNotice",
    summary="Lire une décision qui me concerne (auteur : motivation entière ; signaleur : la suite donnée)",
    responses=error_responses(401, 404),
)
async def notice(decision_id: uuid.UUID, account: CurrentAccount, service: Service) -> NoticeOut:
    return await service.notice(account, decision_id)


@router.post(
    "/notices/{decision_id}/appeal",
    operation_id="appealModerationDecision",
    summary="Contester une décision qui me touche, dans les six mois (ouvert même à un compte suspendu)",
    status_code=status.HTTP_201_CREATED,
    responses=error_responses(401, 403, 404),
)
async def appeal(decision_id: uuid.UUID, data: AppealIn, account: CurrentAccount, service: Service) -> AppealOut:
    return await service.appeal(account, decision_id, data)


@router.get(
    "/appeals",
    operation_id="moderationAppeals",
    openapi_extra=TEAM,
    summary="Recours en examen, le plus ancien d'abord",
    responses=error_responses(401, 403),
)
async def appeals(
    moderator: CurrentModerator, service: Service, limit: Annotated[int, Query(ge=1, le=200)] = 50
) -> list[AppealCaseOut]:
    return await service.appeals(moderator, limit)


@router.get(
    "/appeals/{decision_id}",
    operation_id="moderationAppeal",
    openapi_extra=TEAM,
    summary="Un recours, la décision contestée et tout le dossier",
    responses=error_responses(401, 403, 404),
)
async def appeal_case(decision_id: uuid.UUID, moderator: CurrentModerator, service: Service) -> AppealCaseOut:
    return await service.appeal_case(moderator, decision_id)


@router.post(
    "/appeals/{decision_id}/settle",
    operation_id="settleModerationAppeal",
    openapi_extra=TEAM,
    summary="Trancher un recours (par un autre modérateur que celui qui a décidé)",
    responses=error_responses(401, 403, 404),
)
async def settle(
    decision_id: uuid.UUID, data: AppealSettleIn, moderator: CurrentModerator, service: Service
) -> AppealOut:
    return await service.settle(moderator, decision_id, data)


@router.get(
    "/contact",
    operation_id="moderationContact",
    summary="Points de contact (DSA, art. 11 et 12), public",
)
async def contact(settings: SettingsDep) -> ContactOut:
    return ModerationService.contact(settings)


@router.get(
    "/transparency",
    operation_id="moderationTransparency",
    openapi_extra=TEAM,
    summary="Rapport de transparence d'une période [since, until[ : des comptes, jamais un nom",
    responses=error_responses(401, 403),
)
async def transparency(since: datetime, until: datetime, _: CurrentModerator, service: Service) -> TransparencyOut:
    return await service.transparency(since, until)


# ─── Le moniteur : ce qui accompagne la file ───


@router.get(
    "/templates",
    operation_id="moderationTemplates",
    openapi_extra=TEAM,
    summary="Motivations types : règle et phrase déjà écrites pour chaque motif (équipe de modération)",
    responses=error_responses(401, 403),
)
async def templates(_: CurrentModerator) -> TemplatesOut:
    return ModerationService.templates()


@router.get(
    "/suspended",
    operation_id="moderationSuspended",
    openapi_extra=TEAM,
    summary="Comptes suspendus en ce moment, la suspension qui finit la première d'abord",
    responses=error_responses(401, 403),
)
async def suspended(_: CurrentModerator, service: Service) -> list[SuspendedOut]:
    return await service.suspended()


@router.get(
    "/journal",
    operation_id="moderationJournal",
    openapi_extra=TEAM,
    summary="Les dernières décisions, de l'équipe et de l'examen automatique, la plus récente d'abord",
    responses=error_responses(401, 403),
)
async def journal(
    _: CurrentModerator, service: Service, limit: Annotated[int, Query(ge=1, le=200)] = 50
) -> list[JournalOut]:
    return await service.journal(limit)


@router.get(
    "/problems",
    operation_id="moderationProblems",
    openapi_extra=TEAM,
    summary="Problèmes de l'app signalés par les membres et pas encore vus, le plus ancien d'abord",
    responses=error_responses(401, 403),
)
async def problems(_: CurrentModerator, service: Service) -> list[ProblemOut]:
    return await service.problems()


@router.post(
    "/problems/{report_id}/done",
    operation_id="closeModerationProblem",
    openapi_extra=TEAM,
    summary="Marquer un problème de l'app comme vu",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401, 403, 404),
)
async def close_problem(report_id: uuid.UUID, _: CurrentModerator, service: Service) -> None:
    await service.close_problem(report_id)

import uuid
from typing import Annotated

from fastapi import APIRouter, Depends, Query, status

from app.core.deps import SessionDep, SettingsDep
from app.core.errors import error_responses
from app.modules.battles.schemas import (
    BattleCountOut,
    BattleHomeOut,
    BattleOut,
    BattleScope,
    ChallengeIn,
    DuelIn,
    EntryIn,
    JudgedOut,
    PlayIn,
    RespondIn,
    SeasonOut,
    ThemeProposalIn,
    ThemesOut,
    ThemeVoteIn,
)
from app.modules.battles.service import BattleService
from app.modules.identity.api import CurrentAccount, OptionalAccount
from app.shared.domains import ArtDomain

router = APIRouter(prefix="/v1/battles", tags=["battles"])


def _service(session: SessionDep, settings: SettingsDep) -> BattleService:
    return BattleService.for_session(session, settings)


Service = Annotated[BattleService, Depends(_service)]


@router.post(
    "",
    status_code=status.HTTP_201_CREATED,
    operation_id="challenge",
    summary="Défier un ou plusieurs créateurs (battles d'avant la version D)",
    responses=error_responses(401, 403, 404),
)
async def challenge(data: ChallengeIn, account: CurrentAccount, service: Service) -> BattleOut:
    return await service.challenge(account, data)


@router.get("", operation_id="listBattles", summary="Battles en cours, résultats, invitations ou les miennes")
async def list_battles(
    scope: BattleScope,
    viewer: OptionalAccount,
    service: Service,
    domain: ArtDomain | None = None,
    limit: Annotated[
        int | None, Query(ge=1, le=100, description="Seulement les premières à finir (le Salon en montre trois)")
    ] = None,
) -> list[BattleOut]:
    return await service.list(scope, viewer, domain, limit)


@router.get(
    "/count",
    operation_id="countBattles",
    summary="Combien de battles en cours (ou de résultats), d'un salon ou de tous, sans les détailler",
)
async def count_battles(scope: BattleScope, service: Service, domain: ArtDomain | None = None) -> BattleCountOut:
    return BattleCountOut(count=await service.count(scope, domain))


# ─── Version D : un thème, deux œuvres, le public choisit avec son aura ───


@router.get(
    "/arena",
    operation_id="battleArena",
    summary="L'arène : les duels au vote que Diniz a montés, d'un salon ou de tous, à juger avec son aura",
)
async def arena(
    viewer: OptionalAccount,
    service: Service,
    domain: ArtDomain | None = None,
    limit: Annotated[int, Query(ge=1, le=50, description="Duels par page ; redemander au bout pour la suite")] = 30,
) -> list[BattleOut]:
    return await service.arena(viewer, domain, limit)


@router.get(
    "/judged",
    operation_id="battlesJudged",
    summary="Tes jugements : les duels où j'ai donné de l'aura, leurs résultats, combien de fois j'ai vu juste",
    responses=error_responses(401),
)
async def judged(account: CurrentAccount, service: Service) -> JudgedOut:
    return await service.judged(account)


@router.get(
    "/home",
    operation_id="battlesHome",
    summary="L'onglet Battles : thème du jour, duel à la une, mes duels, ma place dans la saison",
)
async def home(domain: ArtDomain, viewer: OptionalAccount, service: Service) -> BattleHomeOut:
    return await service.home(viewer, domain)


@router.post(
    "/play",
    operation_id="playDuel",
    summary="Jouer : un adversaire de mon niveau sur le thème du jour (ou l'attente du premier qui convient)",
    responses=error_responses(401),
)
async def play(data: PlayIn, account: CurrentAccount, service: Service) -> BattleOut:
    return await service.play(account, data.domain)


@router.post(
    "/duel",
    status_code=status.HTTP_201_CREATED,
    operation_id="challengeDuel",
    summary="Défier une personne, sur le thème de son choix ou celui du jour ; le duel commence quand elle accepte",
    responses=error_responses(401, 403, 404),
)
async def duel(data: DuelIn, account: CurrentAccount, service: Service) -> BattleOut:
    return await service.duel(account, data.domain, data.opponent, data.theme)


@router.get("/season", operation_id="battleSeason", summary="La saison du salon : classement, ma place, la finale")
async def season(domain: ArtDomain, viewer: OptionalAccount, service: Service) -> SeasonOut:
    return await service.season(viewer, domain)


@router.get("/themes", operation_id="battleThemes", summary="Le thème du jour et les thèmes proposés pour demain")
async def themes(domain: ArtDomain, viewer: OptionalAccount, service: Service) -> ThemesOut:
    return await service.themes(viewer, domain)


@router.post(
    "/themes/vote",
    operation_id="voteBattleTheme",
    summary="Voter pour le thème de demain (on peut changer d'avis jusqu'à minuit)",
    responses=error_responses(401, 403),
)
async def vote_theme(data: ThemeVoteIn, account: CurrentAccount, service: Service) -> ThemesOut:
    return await service.vote_theme(account, data.domain, data.theme)


@router.post(
    "/themes/propose",
    operation_id="proposeBattleTheme",
    summary="Proposer un thème pour demain (un par personne et par jour) ; le plus soutenu devient le thème du jour",
    responses=error_responses(401, 403),
)
async def propose_theme(data: ThemeProposalIn, account: CurrentAccount, service: Service) -> ThemesOut:
    return await service.propose_theme(account, data.domain, data.theme)


@router.get("/{battle_id}", operation_id="getBattle", summary="Détail d'une battle", responses=error_responses(404))
async def get_battle(battle_id: uuid.UUID, viewer: OptionalAccount, service: Service) -> BattleOut:
    return await service.detail(battle_id, viewer)


@router.post(
    "/{battle_id}/respond",
    operation_id="respondToBattle",
    summary="Accepter ou refuser un défi (un refus reste privé)",
    responses=error_responses(401, 404, 409),
)
async def respond(battle_id: uuid.UUID, data: RespondIn, account: CurrentAccount, service: Service) -> BattleOut:
    return await service.respond(account, battle_id, data.accept)


@router.post(
    "/{battle_id}/entry",
    operation_id="submitBattleEntry",
    summary="Envoyer sa participation (anonyme jusqu'à la clôture)",
    responses=error_responses(401, 403, 404, 409),
)
async def submit_entry(battle_id: uuid.UUID, data: EntryIn, account: CurrentAccount, service: Service) -> BattleOut:
    return await service.submit_entry(account, battle_id, data)


@router.post(
    "/{battle_id}/withdraw",
    operation_id="withdrawFromDuel",
    summary="Se désister d'un duel tant que le vote n'a pas commencé (forfait si l'adversaire a déjà envoyé son œuvre)",
    responses=error_responses(401, 403, 404, 409),
)
async def withdraw(battle_id: uuid.UUID, account: CurrentAccount, service: Service) -> BattleOut:
    return await service.withdraw(account, battle_id)


@router.post(
    "/{battle_id}/rematch",
    status_code=status.HTTP_201_CREATED,
    operation_id="rematchDuel",
    summary="La revanche (perdant du premier duel) ou la belle (à 1 partout) : même thème, même rythme",
    responses=error_responses(401, 403, 404),
)
async def rematch(battle_id: uuid.UUID, account: CurrentAccount, service: Service) -> BattleOut:
    return await service.rematch(account, battle_id)

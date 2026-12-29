import ipaddress
import re
import uuid
from datetime import timedelta
from typing import Annotated, Any

from fastapi import APIRouter, Depends, Request, Response, status
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer

from app.core.attempts import Attempts, Limit
from app.core.deps import SessionDep, SettingsDep
from app.core.errors import ForbiddenError, TooManyAttemptsError, UnauthorizedError, error_responses
from app.core.i18n import N_, tr
from app.core.mail import Mailer, get_mailer
from app.modules.identity.schemas import (
    AccountCreate,
    AccountCreated,
    AccountOut,
    ChallengePolicyIn,
    EmailCodeIn,
    EmailIn,
    EmailRecoverIn,
    EmailRecoveryRequestIn,
    HandleOut,
    LoginIn,
    MeOut,
    PasswordChangeIn,
    RecoverIn,
    RecoveryCodesOut,
    SessionOut,
)
from app.modules.identity.service import IdentityService, email_key, normalized_email
from app.modules.notifications.service import NotificationService

router = APIRouter(prefix="/v1/accounts", tags=["identite"])
sessions_router = APIRouter(prefix="/v1/sessions", tags=["identite"])
_bearer = HTTPBearer(auto_error=False)


def _service(session: SessionDep) -> IdentityService:
    return IdentityService.for_session(session)


Service = Annotated[IdentityService, Depends(_service)]


# Le frein des essais (app.core.attempts) : par adresse et par adresse + identifiant, jamais un compte bloqué.
LOGIN_PAIR = Limit(5, timedelta(minutes=15))
LOGIN_ADDRESS = Limit(30, timedelta(hours=1))
LOGIN_HANDLE = Limit(100, timedelta(hours=1))  # toutes adresses confondues : ne joue que sous une vraie attaque
RECOVER_PAIR = Limit(5, timedelta(hours=1))
RECOVER_ADDRESS = Limit(10, timedelta(hours=1))
SIGNUP_ADDRESS = Limit(20, timedelta(hours=1))
# Les codes par e-mail : quelques-uns par adresse e-mail et par adresse réseau, jamais une boîte inondée.
EMAIL_CODES_EMAIL = Limit(5, timedelta(hours=1))
EMAIL_CODES_ADDRESS = Limit(15, timedelta(hours=1))
# Tous les codes confondus, par jour : Brevo gratuit envoie 300 mails par jour ; il en reste pour la sécurité. Seuls
# les mails partis y comptent : une récupération sur un identifiant inconnu ou un envoi refusé n'usent pas celui des
# autres (un script ne bloque plus toutes les inscriptions à coups de demandes sans mail).
EMAIL_CODES_DAY = Limit(200, timedelta(days=1))
_EMAIL_CODES_ALL = "email-code:*"
HANDLE_ADDRESS = Limit(300, timedelta(minutes=10))
TOO_MANY = N_("Trop d'essais. Réessaie dans un quart d'heure.")
TOO_MANY_LATER = N_("Trop d'essais. Réessaie plus tard.")


# Le frein des actions d'un compte connecté (anti-spam) : un usage normal ne l'atteint jamais ; au-delà, on attend
# un peu. Jamais de compte bloqué : la fenêtre glisse, l'action repart d'elle-même.
SLOW_DOWN = N_("Doucement : réessaie dans quelques minutes.")
MESSAGES = Limit(30, timedelta(minutes=1))
REACTIONS = Limit(120, timedelta(minutes=1))
NEW_CONVERSATIONS = Limit(30, timedelta(days=1))
REPORTS = Limit(20, timedelta(hours=1))
FOLLOWS = Limit(100, timedelta(hours=1))
PUBLICATIONS = Limit(30, timedelta(days=1))
PROJECT_PROPOSALS = Limit(30, timedelta(days=1))
FRAGMENTS = Limit(60, timedelta(days=1))
RELAYS = Limit(100, timedelta(days=1))
STREAMS = Limit(20, timedelta(days=1))


def _attempts(request: Request) -> Attempts:
    attempts: Attempts = request.app.state.attempts
    return attempts


AttemptsDep = Annotated[Attempts, Depends(_attempts)]


def _address(request: Request) -> str:
    """L'adresse IP de l'appareil ; en IPv6, son réseau /64 : une box en donne des milliards, une par essai sinon."""
    host = request.client.host if request.client else "?"
    try:
        ip = ipaddress.ip_address(host)
    except ValueError:
        return host
    if isinstance(ip, ipaddress.IPv6Address):
        if ip.ipv4_mapped is not None:
            return str(ip.ipv4_mapped)
        return str(ipaddress.ip_network(f"{ip}/64", strict=False))
    return str(ip)


def _device(request: Request) -> str:
    """Le nom de l'appareil envoyé par l'app (« iPhone, iOS 27 »), pour la liste des appareils connectés."""
    return " ".join(request.headers.get("x-diniz-device", "").split())[:80]


# Un compte suspendu peut encore lire, se déconnecter, demander la suppression de son compte (RGPD) et
# contester une décision (DSA, art. 20), mais plus rien faire d'autre.
_READ_METHODS = {"GET", "HEAD", "OPTIONS"}
_ALLOWED_WHEN_SUSPENDED = ("/v1/sessions", "/v1/me/deletion")
_APPEAL = re.compile(r"^/v1/moderation/notices/[0-9a-fA-F-]+/appeal$")


async def current_account(
    request: Request, service: Service, credentials: Annotated[HTTPAuthorizationCredentials | None, Depends(_bearer)]
) -> AccountOut:
    if credentials is None:
        raise UnauthorizedError("Connexion requise.")
    account = await service.authenticate(credentials.credentials)
    path = request.url.path
    if request.method not in _READ_METHODS and not (path.startswith(_ALLOWED_WHEN_SUSPENDED) or _APPEAL.match(path)):
        until = await service.suspended_until(account.id)
        if until is not None:
            raise ForbiddenError(tr("Compte suspendu jusqu'au {date}.", date=f"{until:%d/%m/%Y}"))
    return account


# Dépendance publique : les autres modules l'utilisent pour connaître l'auteur d'une action.
CurrentAccount = Annotated[AccountOut, Depends(current_account)]


def per_account(action: str, limit: Limit) -> Any:
    """Une dépendance de route : au plus `limit` fois `action` par compte (publier, écrire, signaler…)."""

    async def check(request: Request, account: CurrentAccount) -> None:
        attempts: Attempts = request.app.state.attempts
        key = f"{action}:{account.id}"
        if attempts.blocked([(key, limit)]):
            raise TooManyAttemptsError(SLOW_DOWN)
        attempts.record([key])

    return Depends(check)


async def current_moderator(account: CurrentAccount, service: Service) -> AccountOut:
    await service.require_staff(account)
    return account


# Routes de l'équipe de modération (rôle accordé en ligne de commande, jamais par l'API).
CurrentModerator = Annotated[AccountOut, Depends(current_moderator)]


async def current_token(credentials: Annotated[HTTPAuthorizationCredentials | None, Depends(_bearer)]) -> str:
    if credentials is None:
        raise UnauthorizedError("Connexion requise.")
    return credentials.credentials


CurrentToken = Annotated[str, Depends(current_token)]


async def optional_account(
    service: Service, credentials: Annotated[HTTPAuthorizationCredentials | None, Depends(_bearer)]
) -> AccountOut | None:
    if credentials is None:
        return None
    try:
        return await service.authenticate(credentials.credentials)
    except UnauthorizedError:
        return None


# Lecture publique qui s'adapte quand l'utilisateur est connecté (ex. ordre des participations d'une battle).
OptionalAccount = Annotated[AccountOut | None, Depends(optional_account)]


@router.post(
    "",
    status_code=status.HTTP_201_CREATED,
    operation_id="createAccount",
    summary="Créer un compte",
    responses=error_responses(403, 409, 429),
)
async def create_account(
    data: AccountCreate, request: Request, service: Service, settings: SettingsDep, attempts: AttemptsDep
) -> AccountCreated:
    key = f"signup:{_address(request)}"
    if attempts.blocked([(key, SIGNUP_ADDRESS)]):
        raise TooManyAttemptsError(TOO_MANY_LATER)
    attempts.record([key])
    return await service.create_account(
        data,
        verified=settings.accounts_verified_by_default,
        device=_device(request),
        email_required=settings.signup_requires_email,
    )


MailerDep = Annotated[Mailer | None, Depends(get_mailer)]


def _limit_codes(attempts: Attempts, request: Request, target: str) -> None:
    """`target` : une adresse e-mail (comptée par boîte : « +étiquette » et points de Gmail n'y changent rien) ou
    « recover:identifiant ». Une adresse mal formée est refusée avant de compter : des adresses fausses en série
    n'useraient pas les envois du jour de tout le monde. La boîte et la machine comptent chaque demande ; l'envoi du
    jour, lui, ne compte qu'un mail parti (`_count_sent`)."""
    if target.startswith("recover:"):
        box = target.strip().lower().replace("recover:@", "recover:")
    else:
        box = email_key(normalized_email(target))
    keys = [
        (f"email-code:{box}", EMAIL_CODES_EMAIL),
        (f"email-code:{_address(request)}", EMAIL_CODES_ADDRESS),
    ]
    if attempts.blocked([*keys, (_EMAIL_CODES_ALL, EMAIL_CODES_DAY)]):
        raise TooManyAttemptsError(TOO_MANY_LATER)
    attempts.record([key for key, _ in keys])


def _count_sent(attempts: Attempts, sent: bool) -> None:
    """Un mail est parti : il compte dans l'envoi du jour, tous codes confondus."""
    if sent:
        attempts.record([_EMAIL_CODES_ALL])


@router.post(
    "/email-codes",
    status_code=status.HTTP_204_NO_CONTENT,
    operation_id="sendSignupEmailCode",
    summary="Inscription : recevoir un code à 6 chiffres sur mon adresse e-mail (valable 15 minutes)",
    responses=error_responses(403, 409, 429),
)
async def send_signup_email_code(
    data: EmailIn, request: Request, service: Service, attempts: AttemptsDep, mailer: MailerDep
) -> Response:
    _limit_codes(attempts, request, data.email)
    _count_sent(attempts, await service.send_signup_code(data.email, mailer))
    return Response(status_code=status.HTTP_204_NO_CONTENT)


@router.get("/me", operation_id="getMe", summary="Mon compte", responses=error_responses(401))
async def get_me(token: CurrentToken, service: Service) -> MeOut:
    return await service.me(token)


@router.put(
    "/me/password",
    status_code=status.HTTP_204_NO_CONTENT,
    operation_id="changePassword",
    summary="Changer (ou définir) mon mot de passe ; les autres appareils sont déconnectés",
    responses=error_responses(401, 403),
)
async def change_password(data: PasswordChangeIn, token: CurrentToken, service: Service) -> Response:
    await service.change_password(token, data)
    return Response(status_code=status.HTTP_204_NO_CONTENT)


@router.post(
    "/me/email",
    status_code=status.HTTP_204_NO_CONTENT,
    operation_id="sendEmailChangeCode",
    summary="Ajouter ou changer mon adresse e-mail : un code est envoyé sur la nouvelle adresse",
    responses=error_responses(401, 403, 409, 429),
)
async def send_email_change_code(
    data: EmailIn, request: Request, account: CurrentAccount, service: Service, attempts: AttemptsDep, mailer: MailerDep
) -> Response:
    _limit_codes(attempts, request, data.email)
    _count_sent(attempts, await service.send_email_change_code(account.id, data.email, mailer))
    return Response(status_code=status.HTTP_204_NO_CONTENT)


@router.post(
    "/me/email/confirm",
    status_code=status.HTTP_204_NO_CONTENT,
    operation_id="confirmEmail",
    summary="Le code reçu sur la nouvelle adresse : elle devient celle de mon compte",
    responses=error_responses(401, 403, 409),
)
async def confirm_email(data: EmailCodeIn, account: CurrentAccount, service: Service) -> Response:
    await service.confirm_email(account.id, data.code)
    return Response(status_code=status.HTTP_204_NO_CONTENT)


@router.put(
    "/me/challenge-policy",
    status_code=status.HTTP_204_NO_CONTENT,
    operation_id="setChallengePolicy",
    summary="Qui peut me défier en battle : tout le monde, mes proches (abonnés) ou personne",
    responses=error_responses(401),
)
async def set_challenge_policy(data: ChallengePolicyIn, account: CurrentAccount, service: Service) -> Response:
    await service.set_challenge_policy(account.id, data.policy)
    return Response(status_code=status.HTTP_204_NO_CONTENT)


@sessions_router.post(
    "",
    status_code=status.HTTP_201_CREATED,
    operation_id="login",
    summary="Se connecter avec son identifiant et son mot de passe",
    responses=error_responses(401, 429),
)
async def login(
    data: LoginIn, request: Request, service: Service, attempts: AttemptsDep, session: SessionDep
) -> AccountCreated:
    address, handle = _address(request), data.handle.strip().lower()
    pair, by_address, by_handle = f"login:{address}:{handle}", f"login:{address}", f"login-handle:{handle}"
    # Le frein par adresse et par identifiant dure une heure : « un quart d'heure » ne vaut que pour le couple.
    if attempts.blocked([(by_address, LOGIN_ADDRESS), (by_handle, LOGIN_HANDLE)]):
        raise TooManyAttemptsError(TOO_MANY_LATER)
    if attempts.blocked([(pair, LOGIN_PAIR)]):
        raise TooManyAttemptsError(TOO_MANY)
    try:
        created = await service.login(data, device=_device(request))
    except UnauthorizedError:
        attempts.record([pair, by_address, by_handle])
        raise
    attempts.clear([pair])
    await NotificationService.for_session(session).new_login(created.account.id, _device(request))
    return created


@sessions_router.post(
    "/recover",
    status_code=status.HTTP_201_CREATED,
    operation_id="recoverAccount",
    summary="Mot de passe oublié : un code de secours et un nouveau mot de passe (les autres appareils partent)",
    responses=error_responses(401, 403, 429),
)
async def recover(
    data: RecoverIn, request: Request, service: Service, attempts: AttemptsDep, session: SessionDep
) -> AccountCreated:
    address, handle = _address(request), data.handle.strip().lower().removeprefix("@")
    pair, by_address = f"recover:{address}:{handle}", f"recover:{address}"
    if attempts.blocked([(pair, RECOVER_PAIR), (by_address, RECOVER_ADDRESS)]):
        raise TooManyAttemptsError(TOO_MANY_LATER)
    try:
        created = await service.recover(data, device=_device(request))
    except UnauthorizedError:
        attempts.record([pair, by_address])
        raise
    attempts.clear([pair])
    await NotificationService.for_session(session).new_login(created.account.id, _device(request), recovered=True)
    return created


@sessions_router.post(
    "/recover/email-code",
    status_code=status.HTTP_204_NO_CONTENT,
    operation_id="sendRecoveryEmailCode",
    summary="Mot de passe oublié : un code sur l'adresse e-mail vérifiée du compte (même réponse s'il n'y en a pas)",
    responses=error_responses(403, 429),
)
async def send_recovery_email_code(
    data: EmailRecoveryRequestIn, request: Request, service: Service, attempts: AttemptsDep, mailer: MailerDep
) -> Response:
    _limit_codes(attempts, request, f"recover:{data.handle}")
    _count_sent(attempts, await service.send_recovery_code(data.handle, mailer))
    return Response(status_code=status.HTTP_204_NO_CONTENT)


@sessions_router.post(
    "/recover/email",
    status_code=status.HTTP_201_CREATED,
    operation_id="recoverAccountByEmail",
    summary="Mot de passe oublié : le code reçu par e-mail et un nouveau mot de passe (les autres appareils partent)",
    responses=error_responses(401, 403, 429),
)
async def recover_by_email(
    data: EmailRecoverIn, request: Request, service: Service, attempts: AttemptsDep, session: SessionDep
) -> AccountCreated:
    address, handle = _address(request), data.handle.strip().lower().removeprefix("@")
    pair, by_address = f"recover:{address}:{handle}", f"recover:{address}"
    if attempts.blocked([(pair, RECOVER_PAIR), (by_address, RECOVER_ADDRESS)]):
        raise TooManyAttemptsError(TOO_MANY_LATER)
    try:
        created = await service.recover_by_email(data, device=_device(request))
    except UnauthorizedError:
        attempts.record([pair, by_address])
        raise
    attempts.clear([pair])
    await NotificationService.for_session(session).new_login(created.account.id, _device(request), recovered=True)
    return created


@sessions_router.delete(
    "/current",
    status_code=status.HTTP_204_NO_CONTENT,
    operation_id="logout",
    summary="Se déconnecter de cet appareil",
    responses=error_responses(401),
)
async def logout(token: CurrentToken, service: Service) -> Response:
    await service.logout(token)
    return Response(status_code=status.HTTP_204_NO_CONTENT)


@router.get(
    "/handles/{handle}",
    operation_id="checkHandle",
    summary="Vérifier un identifiant : format, disponibilité, nom affiché du compte existant",
    responses=error_responses(429),
)
async def check_handle(handle: str, request: Request, service: Service, attempts: AttemptsDep) -> HandleOut:
    # Freiné par adresse : on ne passe pas en revue tous les identifiants existants.
    key = f"handles:{_address(request)}"
    if attempts.blocked([(key, HANDLE_ADDRESS)]):
        raise TooManyAttemptsError(TOO_MANY_LATER)
    attempts.record([key])
    return await service.check_handle(handle)


@router.get(
    "/me/sessions",
    operation_id="listSessions",
    summary="Mes appareils connectés, le plus récemment utilisé d'abord",
    responses=error_responses(401),
)
async def sessions(token: CurrentToken, service: Service) -> list[SessionOut]:
    return await service.sessions(token)


@router.delete(
    "/me/sessions/{session_id}",
    status_code=status.HTTP_204_NO_CONTENT,
    operation_id="endSession",
    summary="Déconnecter un de mes appareils",
    responses=error_responses(401, 404),
)
async def end_session(session_id: str, token: CurrentToken, service: Service) -> Response:
    await service.end_session(token, session_id)
    return Response(status_code=status.HTTP_204_NO_CONTENT)


@router.post(
    "/me/recovery-codes",
    operation_id="newRecoveryCodes",
    summary="De nouveaux codes de secours (montrés une seule fois) ; les anciens ne valent plus",
    responses=error_responses(401),
)
async def new_recovery_codes(account: CurrentAccount, service: Service) -> RecoveryCodesOut:
    return await service.new_recovery_codes(account.id)


@router.get("/{account_id}", operation_id="getAccount", summary="Lire un compte", responses=error_responses(404))
async def get_account(account_id: uuid.UUID, service: Service) -> AccountOut:
    """Un compte absent (suppression demandée, effacé ou suspendu) n'existe pas pour les autres."""
    return await service.get_visible(account_id)

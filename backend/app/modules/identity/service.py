import hashlib
import re
import secrets
import uuid
from collections.abc import Sequence
from datetime import UTC, datetime, timedelta

from sqlalchemy.ext.asyncio import AsyncSession

from app.core.errors import (
    ConflictError,
    ForbiddenError,
    NotFoundError,
    RuleViolationError,
    UnauthorizedError,
)
from app.core.i18n import N_, current_language, tr
from app.core.mail import MailContent, Mailer, MailUnavailableError, deliver_later, mail_of
from app.modules.identity.emails import (
    already_registered_email,
    code_email,
    deletion_requested_email,
    email_changed_email,
    password_changed_email,
    welcome_email,
)
from app.modules.identity.models import Account, EmailCode, SessionInfo
from app.modules.identity.names import refusal as name_refusal
from app.modules.identity.passwords import hash_password, needs_rehash, too_easy, verify_password
from app.modules.identity.repository import AccountRepository
from app.modules.identity.schemas import (
    HANDLE_PATTERN,
    AccountCreate,
    AccountCreated,
    AccountOut,
    ChallengePolicy,
    EmailRecoverIn,
    HandleOut,
    LoginIn,
    MeOut,
    PasswordChangeIn,
    RecoverIn,
    RecoveryCodesOut,
    SessionOut,
    StaffRole,
)

# La force brute est freinée par la machine qui essaie (app.core.attempts), jamais en bloquant le compte : sinon
# n'importe qui pourrait empêcher quelqu'un de se connecter en tapant cinq faux mots de passe.
# Une connexion (un appareil) inactive pendant 60 jours expire ; son activité se note au plus une fois par heure.
SESSION_IDLE = timedelta(days=60)
SESSION_TOUCH = timedelta(hours=1)
RECOVERY_CODES = 10
_CODE_ALPHABET = "abcdefghjkmnpqrstuvwxyz23456789"  # sans 0/o, 1/l/i : rien à confondre en recopiant
TOO_EASY = N_("Ce mot de passe est trop facile à deviner. Une phrase de quelques mots marche bien.")
WRONG_RECOVERY = N_("Identifiant ou code de secours incorrect.")
CODE_SHAPE = N_("Un code de secours ressemble à « k7m2-9qx4 ». Tape-en un, ou colle la liste.")
# Délai pendant lequel une suppression de compte peut être annulée en se reconnectant.
DELETION_GRACE = timedelta(days=30)
WRONG_CREDENTIALS = N_("Identifiant ou mot de passe incorrect.")
EMAIL_CODE_TTL = timedelta(minutes=15)
EMAIL_CODE_TRIES = 5
# Une seule adresse, sans nom ni chevrons ni virgule : les caractères permis d'une partie locale, puis un domaine.
_EMAIL = re.compile(r"^[a-z0-9.!#$%&'*+/=?^_`{|}~-]+@[a-z0-9-]+(\.[a-z0-9-]+)+$")
WRONG_EMAIL_CODE = N_("Ce code est incorrect ou a expiré. Demande-en un nouveau.")
EMAIL_SHAPE = N_("Cette adresse e-mail n'a pas l'air valide.")
EMAIL_TAKEN = N_("Cette adresse sert déjà à un compte.")
EMAIL_REQUIRED = N_("Une adresse e-mail vérifiée est nécessaire pour créer un compte.")
MAIL_CLOSED = N_("L'envoi d'e-mails n'est pas encore ouvert. Réessaie plus tard.")


class WrongEmailCodeError(RuleViolationError):
    """Inscription : le code reçu par e-mail est faux ou a expiré. Le même refus (403, même message), avec son propre
    `code` : l'app renvoie à l'étape du code, sans le confondre avec un nom refusé ou un mot de passe trop simple."""

    code = "code_email_incorrect"


_DOTLESS = frozenset({"gmail.com", "googlemail.com"})


def email_key(email: str) -> str:
    """La boîte derrière une adresse : sans « +étiquette » (toutes les messageries courantes la livrent à la même
    boîte), et pour Gmail sans les points (pre.nom = prenom) et googlemail.com = gmail.com."""
    local, _, domain = email.partition("@")
    local = local.split("+", 1)[0] or local
    if domain in _DOTLESS:
        local, domain = local.replace(".", ""), "gmail.com"
    return f"{local}@{domain}"


def normalized_email(email: str) -> str:
    """Une adresse en minuscules, sans espaces autour ; refusée si elle n'en a pas la forme."""
    email = email.strip().lower()
    if not _EMAIL.match(email) or len(email) > 254:
        raise RuleViolationError(tr(EMAIL_SHAPE))
    return email


def _hash(token: str) -> str:
    return hashlib.sha256(token.encode()).hexdigest()


def _new_code() -> str:
    """Un code de secours : 8 caractères en deux groupes (« k7m2-9qx4 »), environ 40 bits de hasard."""
    raw = "".join(secrets.choice(_CODE_ALPHABET) for _ in range(8))
    return f"{raw[:4]}-{raw[4:]}"


def _email_code_hash(code_id: uuid.UUID, code: str) -> str:
    return _hash(f"{code_id.hex}:{code}")


def _latin_digits(text: str) -> str:
    """Les chiffres d'un code tapé, ramenés à 0-9 : un clavier arabe écrit « ١٢٣ », un clavier persan « ۱۲۳ »."""
    return "".join(str(int(c)) if c.isdecimal() else c for c in text)


def _code_hash(code: str) -> str:
    """L'empreinte d'un code tel qu'on le recopie : sans espaces ni tirets, en minuscules, chiffres de 0 à 9."""
    return _hash("".join(c for c in _latin_digits(code).lower() if c.isalnum()))


# Entre les deux moitiés : espaces, tirets (dont les tirets longs que le clavier met parfois), points.
_CODE = re.compile(r"(?<![a-z0-9])([a-z0-9]{4})[\s\-\u2013\u2014_.]*([a-z0-9]{4})(?![a-z0-9])")


def _codes_in(text: str) -> list[str]:
    """Les codes de secours écrits dans un texte : un seul tapé, ou la liste collée entière (« Copier les codes »).
    Au plus dix, comme dans la liste."""
    return [a + b for a, b in _CODE.findall(_latin_digits(text).lower())][:RECOVERY_CODES]


def _aware(moment: datetime) -> datetime:
    return moment if moment.tzinfo else moment.replace(tzinfo=UTC)


def now() -> datetime:
    """Horloge du module (remplacée dans les tests pour simuler la fin d'un verrou)."""
    return datetime.now(UTC)


# Le compte qui signe les décisions de l'examen automatique (le tiret le met hors de portée des inscriptions).
SYSTEM_HANDLE = "examen-auto"

# Le compte technique « Compte supprimé » : il reprend ce qu'un compte effacé laisse aux autres (sa place dans un
# classement, l'aura qu'il a donnée, un projet, une trace de modération), puis la ligne de la personne quitte la base.
# Un identifiant fixe (le même sur chaque serveur) ; le tiret de son identifiant le met hors de portée des inscriptions.
ERASED_ID = uuid.UUID(int=0)
ERASED_HANDLE = "compte-supprime"
ERASED_NAME = N_("Compte supprimé")
_ERASED_SINCE = datetime(2026, 1, 1, tzinfo=UTC)


def erased_card() -> AccountOut:
    """Ce que les autres voient d'un compte absent (suppression demandée, effacé ou suspendu) là où une trace reste :
    « Compte supprimé », sans identifiant (donc sans lien vers un profil), sans photo, sans présentation."""
    return AccountOut(
        id=ERASED_ID,
        handle="",
        display_name=tr(ERASED_NAME),
        verified=False,
        is_private=True,
        created_at=_ERASED_SINCE,
    )


class IdentityService:
    """Seule porte d'entrée du module identité pour le reste du backend."""

    def __init__(self, accounts: AccountRepository, mailer: Mailer | None = None) -> None:
        self._accounts = accounts
        self._mailer = mailer
        # Les comptes absents, lus une fois par service (donc par requête) ; oubliés dès qu'un compte change d'état.
        self._absent: set[uuid.UUID] | None = None

    @classmethod
    def for_session(cls, session: AsyncSession) -> "IdentityService":
        return cls(AccountRepository(session), mail_of(session.info))

    async def account_creations(self) -> list[tuple[uuid.UUID, datetime]]:
        """Chaque compte non effacé et sa date de création — pour compter, jamais pour nommer (Moniteur de l'équipe)."""
        return await self._accounts.creations()

    async def session_uses(self, since: datetime) -> list[tuple[uuid.UUID, datetime, str]]:
        """Le dernier usage de chaque appareil depuis `since`, avec son nom d'appareil (Moniteur de l'équipe)."""
        return await self._accounts.session_uses(since)

    async def create_account(
        self, data: AccountCreate, *, verified: bool, device: str = "", email_required: bool = False
    ) -> AccountCreated:
        """Un compte, connecté sur cet appareil, et ses codes de secours (montrés une seule fois). Avec une adresse
        e-mail, son code d'inscription doit être bon : l'adresse est alors vérifiée."""
        email = normalized_email(data.email) if data.email.strip() else ""
        if not email and email_required:
            raise RuleViolationError(tr(EMAIL_REQUIRED))
        if await self._accounts.get_by_handle(data.handle) is not None:
            raise ConflictError(tr("L'identifiant « {handle} » est déjà pris.", handle=data.handle))
        if (refused := name_refusal(data.handle) or name_refusal(data.display_name)) is not None:
            raise RuleViolationError(refused)
        if too_easy(data.password, data.handle):
            raise RuleViolationError(TOO_EASY)
        if email and not await self._take_email_code(
            await self._accounts.latest_email_code(email, "signup", None), data.email_code
        ):
            raise WrongEmailCodeError(tr(WRONG_EMAIL_CODE))
        # Après le code seulement : sans lui, rien ne dit si l'adresse a déjà un compte.
        if email and await self._accounts.get_by_email_key(email_key(email)) is not None:
            raise ConflictError(tr(EMAIL_TAKEN))
        token = secrets.token_urlsafe(32)
        account = await self._accounts.add_with_token(
            Account(
                handle=data.handle,
                display_name=data.display_name.strip(),
                verified=verified,
                password_hash=hash_password(data.password),
                email=email,
                email_key=email_key(email) if email else "",
                email_verified_at=now() if email else None,
                language=current_language(),
            ),
            _hash(token),
            device,
        )
        codes = await self._recovery_codes(account.id)
        if email:
            deliver_later(self._mailer, email, welcome_email(account.display_name))
        return AccountCreated(account=AccountOut.model_validate(account), access_token=token, recovery_codes=codes)

    async def login(self, data: LoginIn, device: str = "") -> AccountCreated:
        """Connexion : un nouveau jeton pour cet appareil. Le message d'erreur ne dit pas si l'identifiant existe."""
        account = await self._accounts.get_by_handle(data.handle.strip().lower())
        if account is None or not verify_password(data.password, account.password_hash):
            raise UnauthorizedError(WRONG_CREDENTIALS)
        if needs_rehash(account.password_hash):
            account.password_hash = hash_password(data.password)
        account.failed_logins = 0
        account.locked_until = None
        account.deletion_requested_at = None  # se reconnecter annule une suppression demandée
        self._absent = None
        token = secrets.token_urlsafe(32)
        await self._accounts.add_token(account.id, _hash(token), device)
        return AccountCreated(account=AccountOut.model_validate(account), access_token=token)

    async def recover(self, data: RecoverIn, device: str = "") -> AccountCreated:
        """Mot de passe oublié : un code de secours (il ne servira plus) et le nouveau mot de passe. Tous les appareils
        sont déconnectés ; celui-ci se connecte. Le message d'erreur ne dit pas si l'identifiant existe."""
        account = await self._accounts.get_by_handle(data.handle.strip().lower().removeprefix("@"))
        codes = _codes_in(data.code)
        if not codes:
            raise RuleViolationError(CODE_SHAPE)
        if too_easy(data.new_password, account.handle if account else ""):
            raise RuleViolationError(TOO_EASY)
        if account is None or not await self._take_one(account.id, codes):
            raise UnauthorizedError(WRONG_RECOVERY)
        account.password_hash = hash_password(data.new_password)
        account.deletion_requested_at = None
        self._absent = None
        await self._accounts.save()
        await self._accounts.delete_all_tokens(account.id)
        token = secrets.token_urlsafe(32)
        await self._accounts.add_token(account.id, _hash(token), device)
        return AccountCreated(account=AccountOut.model_validate(account), access_token=token)

    # ─── L'e-mail ───

    async def mail(self, account_id: uuid.UUID, content: MailContent) -> None:
        """Un mail au compte, à son adresse vérifiée (aucune : rien ne part), en arrière-plan."""
        account = await self._accounts.get(account_id)
        if account is None or account.erased_at is not None or account.email_verified_at is None:
            return
        deliver_later(self._mailer, account.email, content)

    async def mail_addresses(self, accounts: Sequence[uuid.UUID] | None = None) -> list[tuple[uuid.UUID, str]]:
        """Les comptes qui ont une adresse vérifiée (tous, ou ceux-là), avec elle : pour un mail à chacun."""
        return await self._accounts.verified_emails(list(accounts) if accounts is not None else None)

    async def send_signup_code(self, email: str, mailer: Mailer | None) -> bool:
        """Inscription : un code sur cette adresse. Si un compte s'en sert déjà, la boîte reçoit à la place « tu as
        déjà un compte » : la réponse est la même, rien ne dit à qui la demande si l'adresse a un compte. Ce mail
        rappelle l'identifiant du compte (la connexion et la récupération le demandent) : seule la boîte du compte le
        lit. Vrai : un mail est parti (l'un ou l'autre)."""
        email = normalized_email(email)
        if (account := await self._accounts.get_by_email_key(email_key(email))) is not None:
            if mailer is None:
                raise RuleViolationError(tr(MAIL_CLOSED))
            deliver_later(mailer, email, already_registered_email(account.handle))
            return True
        await self._send_code(email, "signup", None, mailer)
        return True

    async def send_email_change_code(self, account_id: uuid.UUID, email: str, mailer: Mailer | None) -> bool:
        """Ajouter (ou changer) l'adresse de mon compte : un code sur la nouvelle adresse. Vrai : il est parti."""
        email = normalized_email(email)
        owner = await self._accounts.get_by_email_key(email_key(email))
        if owner is not None and owner.id != account_id:
            raise ConflictError(tr(EMAIL_TAKEN))
        await self._send_code(email, "add", account_id, mailer)
        return True

    async def confirm_email(self, account_id: uuid.UUID, code: str) -> None:
        """Le code reçu sur la nouvelle adresse : elle devient celle du compte, vérifiée."""
        pending = await self._accounts.latest_email_code_for(account_id, "add")
        if pending is None or not await self._take_email_code(pending, code):
            raise RuleViolationError(tr(WRONG_EMAIL_CODE))
        owner = await self._accounts.get_by_email_key(email_key(pending.email))
        if owner is not None and owner.id != account_id:
            raise ConflictError(tr(EMAIL_TAKEN))
        account = await self._accounts.get(account_id)
        if account is None:
            raise UnauthorizedError(WRONG_CREDENTIALS)
        previous = account.email if account.email_verified_at else ""
        account.email, account.email_key, account.email_verified_at = pending.email, email_key(pending.email), now()
        await self._accounts.save()
        if previous and previous != pending.email:
            deliver_later(self._mailer, previous, email_changed_email(pending.email))

    async def send_recovery_code(self, handle: str, mailer: Mailer | None) -> bool:
        """Mot de passe oublié : un code sur l'adresse vérifiée du compte. Rien ne dit si le compte existe ni s'il a
        une adresse : la réponse est la même. Vrai : un code est parti (le serveur seul le sait, jamais la réponse)."""
        account = await self._accounts.get_by_handle(handle.strip().lower().removeprefix("@"))
        if account is None or not account.email or account.email_verified_at is None or account.erased_at is not None:
            if mailer is None:
                raise RuleViolationError(tr(MAIL_CLOSED))
            return False
        # En fond : la réponse arrive aussi vite qu'un compte ait une adresse ou non.
        await self._send_code(account.email, "reset", account.id, mailer, background=True)
        return True

    async def recover_by_email(self, data: EmailRecoverIn, device: str = "") -> AccountCreated:
        """Mot de passe oublié : le code reçu par e-mail et le nouveau mot de passe. Tous les appareils sont
        déconnectés ; celui-ci se connecte."""
        account = await self._accounts.get_by_handle(data.handle.strip().lower().removeprefix("@"))
        if too_easy(data.new_password, account.handle if account else ""):
            raise RuleViolationError(TOO_EASY)
        pending = await self._accounts.latest_email_code_for(account.id, "reset") if account else None
        if account is None or not await self._take_email_code(pending, data.code):
            raise UnauthorizedError(tr(WRONG_EMAIL_CODE))
        account.password_hash = hash_password(data.new_password)
        account.deletion_requested_at = None
        self._absent = None
        await self._accounts.save()
        await self._accounts.delete_all_tokens(account.id)
        token = secrets.token_urlsafe(32)
        await self._accounts.add_token(account.id, _hash(token), device)
        return AccountCreated(account=AccountOut.model_validate(account), access_token=token)

    async def _send_code(
        self, email: str, purpose: str, account_id: uuid.UUID | None, mailer: Mailer | None, *, background: bool = False
    ) -> None:
        if mailer is None:
            raise RuleViolationError(tr(MAIL_CLOSED))
        code = f"{secrets.randbelow(1_000_000):06d}"
        record = EmailCode(
            email=email, purpose=purpose, account_id=account_id, code_hash="", expires_at=now() + EMAIL_CODE_TTL
        )
        record.id = uuid.uuid4()
        record.code_hash = _email_code_hash(record.id, code)
        await self._accounts.add_email_code(record)
        mail = code_email(purpose, code)
        if background:
            deliver_later(mailer, email, mail)
            return
        try:
            await mailer.send(email, mail.subject, mail.text, html=mail.html, images=mail.images)
        except MailUnavailableError:
            raise RuleViolationError(tr(MAIL_CLOSED)) from None

    async def forget_email_codes(self, now: datetime) -> int:
        """Le ménage de chaque heure : les codes mail expirés depuis un jour partent, avec l'adresse qu'ils gardaient
        (celle d'une inscription jamais finie, RGPD). Rend le nombre de codes effacés."""
        return await self._accounts.forget_email_codes(now - timedelta(days=1))

    async def _take_email_code(self, pending: EmailCode | None, code: str) -> bool:
        """Le code est bon, encore valable, pas encore servi : il ne servira plus. Cinq essais au plus."""
        if pending is None or pending.used_at is not None or pending.attempts >= EMAIL_CODE_TRIES:
            return False
        if _aware(pending.expires_at) < now():
            return False
        typed = "".join(c for c in _latin_digits(code) if c.isdecimal())
        if not secrets.compare_digest(pending.code_hash, _email_code_hash(pending.id, typed)):
            pending.attempts += 1
            await self._accounts.save()
            return False
        pending.used_at = now()
        await self._accounts.save()
        return True

    async def _take_one(self, account_id: uuid.UUID, codes: list[str]) -> bool:
        """Utilise le premier code encore valable parmi ceux écrits (la liste collée : le premier qui sert)."""
        for code in codes:
            if await self._accounts.take_recovery_code(account_id, _code_hash(code)):
                return True
        return False

    async def new_recovery_codes(self, account_id: uuid.UUID) -> RecoveryCodesOut:
        """De nouveaux codes de secours ; les anciens ne valent plus."""
        return RecoveryCodesOut(codes=await self._recovery_codes(account_id))

    async def _recovery_codes(self, account_id: uuid.UUID) -> list[str]:
        codes = [_new_code() for _ in range(RECOVERY_CODES)]
        await self._accounts.replace_recovery_codes(account_id, [_code_hash(c) for c in codes])
        return codes

    # ------------------------------------------------------------ appareils connectés
    async def sessions(self, token: str) -> list[SessionOut]:
        account = await self._account_for(token)
        mine = _hash(token)
        return [
            SessionOut(
                id=s.id.hex,
                device=s.device,
                created_at=s.created_at,
                last_used_at=s.last_used_at,
                current=s.token_hash == mine,
            )
            for s in await self._accounts.sessions_of(account.id)
        ]

    async def end_session(self, token: str, session_id: str) -> None:
        """Déconnecter un de mes appareils (celui-ci compris)."""
        account = await self._account_for(token)
        try:
            found = await self._accounts.session_by_id(account.id, uuid.UUID(session_id))
        except ValueError:
            found = None
        if found is None:
            raise NotFoundError("Cet appareil n'est plus connecté.")
        await self._accounts.delete_token(found.token_hash)

    @staticmethod
    def session_key(token: str) -> str:
        """La clé d'une connexion (l'empreinte de son jeton, jamais le jeton) : ce qu'un autre module y rattache, comme
        le jeton push d'un téléphone, part avec elle à la déconnexion."""
        return _hash(token)

    async def live_session_keys(self, keys: Sequence[str]) -> set[str]:
        """Parmi ces clés de connexion, celles qui sont encore connectées (ni déconnectées, ni expirées)."""
        return await self._accounts.existing_token_hashes(keys)

    async def check_handle(self, handle: str) -> HandleOut:
        normalized = handle.strip().lower().removeprefix("@")
        if re.fullmatch(HANDLE_PATTERN, normalized) is None:
            return HandleOut(handle=normalized, valid=False, available=False, display_name="")
        account = await self._accounts.get_by_handle(normalized)
        if account is None and (refused := name_refusal(normalized)) is not None:
            return HandleOut(handle=normalized, valid=False, available=False, display_name="", refusal=refused)
        return HandleOut(
            handle=normalized,
            valid=True,
            available=account is None,
            display_name=account.display_name if account else "",
        )

    async def logout(self, token: str) -> None:
        """Déconnexion : seul le jeton de cet appareil est révoqué."""
        await self._accounts.delete_token(_hash(token))

    async def me(self, token: str) -> MeOut:
        account = await self._account_for(token)
        return MeOut(
            **AccountOut.model_validate(account).model_dump(),
            has_password=account.password_hash is not None,
            challenge_policy=ChallengePolicy(account.challenge_policy),
            recovery_codes_left=await self._accounts.recovery_codes_left(account.id),
            email=account.email if account.email_verified_at else "",
        )

    async def change_password(self, token: str, data: PasswordChangeIn) -> None:
        """Nouveau mot de passe : les autres appareils sont déconnectés, celui-ci reste connecté."""
        account = await self._account_for(token)
        if account.password_hash is not None and not verify_password(data.current_password, account.password_hash):
            raise RuleViolationError("Mot de passe actuel incorrect.")
        if too_easy(data.new_password, account.handle):
            raise RuleViolationError(TOO_EASY)
        account.password_hash = hash_password(data.new_password)
        account.failed_logins = 0
        account.locked_until = None
        await self._accounts.save()
        await self._accounts.delete_other_tokens(account.id, _hash(token))
        await self.mail(account.id, password_changed_email())

    async def set_challenge_policy(self, account_id: uuid.UUID, policy: ChallengePolicy) -> None:
        account = await self._accounts.get(account_id)
        if account is None:
            raise NotFoundError("Ce compte n'existe pas.")
        account.challenge_policy = policy.value
        await self._accounts.save()

    async def challenge_policy(self, account_id: uuid.UUID) -> ChallengePolicy:
        account = await self._accounts.get(account_id)
        return ChallengePolicy(account.challenge_policy) if account else ChallengePolicy.EVERYONE

    async def set_private(self, account_id: uuid.UUID, is_private: bool) -> None:
        account = await self._accounts.get(account_id)
        if account is None:
            raise NotFoundError("Ce compte n'existe pas.")
        account.is_private = is_private
        await self._accounts.save()

    async def update_profile(
        self,
        account_id: uuid.UUID,
        *,
        display_name: str,
        bio: str,
        pronouns: str,
        links: list[str],
        avatar_url: str | None,
    ) -> AccountOut:
        """Nom affiché, présentation, pronoms et liens ; la photo seulement si `avatar_url` n'est pas `None`."""
        account = await self._accounts.get(account_id)
        if account is None:
            raise NotFoundError("Ce compte n'existe pas.")
        account.display_name = display_name
        account.bio = bio
        account.pronouns = pronouns
        account.links = links
        if avatar_url is not None:
            account.avatar_url = avatar_url
        await self._accounts.save()
        return AccountOut.model_validate(account)

    async def set_pinned(self, account_id: uuid.UUID, work_ids: list[str]) -> AccountOut:
        account = await self._accounts.get(account_id)
        if account is None:
            raise NotFoundError("Ce compte n'existe pas.")
        account.pinned = work_ids
        await self._accounts.save()
        return AccountOut.model_validate(account)

    async def set_pinned_tab(self, account_id: uuid.UUID, tab: str, work_ids: list[str]) -> AccountOut:
        """Les épingles d'un onglet du profil : « infinite » (mes fils) ou « collab » (mes collaborations)."""
        account = await self._accounts.get(account_id)
        if account is None:
            raise NotFoundError("Ce compte n'existe pas.")
        if tab == "infinite":
            account.pinned_threads = work_ids
        else:
            account.pinned_collabs = work_ids
        await self._accounts.save()
        return AccountOut.model_validate(account)

    async def get_account(self, account_id: uuid.UUID) -> AccountOut:
        account = await self._accounts.get(account_id)
        if account is None:
            raise NotFoundError("Ce compte n'existe pas.")
        return AccountOut.model_validate(account)

    async def get_by_handle(self, handle: str) -> AccountOut:
        account = await self._accounts.get_by_handle(handle)
        if account is None or account.deletion_requested_at is not None or account.erased_at is not None:
            raise NotFoundError(tr("Aucun compte « {handle} ».", handle=handle))
        return AccountOut.model_validate(account)

    # ─── Ce que les autres voient d'un compte : la règle des absents ───

    async def absent_ids(self) -> set[uuid.UUID]:
        """Comptes en cours de suppression, effacés ou suspendus (les comptes techniques compris) : ni leur nom, ni leur
        identifiant, ni leur photo, ni leurs œuvres ne s'affichent pour les autres. Lus une fois par service."""
        if self._absent is None:
            self._absent = await self._accounts.absent_ids(now())
        return set(self._absent)

    async def private_ids(self) -> set[uuid.UUID]:
        """Les comptes privés : leurs œuvres ne se montrent qu'à leurs abonnés."""
        return await self._accounts.private_ids()

    async def is_absent(self, account_id: uuid.UUID) -> bool:
        return account_id in await self.absent_ids()

    async def present(self, account_id: uuid.UUID) -> AccountOut | None:
        """Le compte tel que les autres le voient, ou None s'il est absent ou n'existe plus : à retirer d'une liste."""
        if await self.is_absent(account_id):
            return None
        account = await self._accounts.get(account_id)
        return AccountOut.model_validate(account) if account is not None else None

    async def present_many(self, account_ids: list[uuid.UUID]) -> dict[uuid.UUID, AccountOut]:
        """Comme `present`, pour plusieurs comptes en une requête : ceux qui manquent sont absents ou disparus."""
        absent = await self.absent_ids()
        wanted = [i for i in dict.fromkeys(account_ids) if i not in absent]
        return {a.id: AccountOut.model_validate(a) for a in await self._accounts.many(wanted)}

    async def visible(self, account_id: uuid.UUID) -> AccountOut:
        """Le compte tel que les autres le voient, là où une trace doit rester (porteur d'un projet, auteur d'un
        message, place dans un classement, donateur) : lui-même, ou la carte « Compte supprimé »."""
        return await self.present(account_id) or erased_card()

    async def get_visible(self, account_id: uuid.UUID) -> AccountOut:
        """Un compte demandé par un autre : introuvable s'il est absent."""
        found = await self.present(account_id)
        if found is None:
            raise NotFoundError("Ce compte n'existe pas.")
        return found

    async def get_visible_by_handle(self, handle: str) -> AccountOut:
        """Un compte désigné par son identifiant pour être montré aux autres (profil, invitation, crédit, défi…) :
        introuvable s'il est absent, suspendu compris. La connexion et les usages internes gardent `get_by_handle`."""
        account = await self.get_by_handle(handle)
        if await self.is_absent(account.id):
            raise NotFoundError(tr("Aucun compte « {handle} ».", handle=handle))
        return account

    async def search(self, query: str, limit: int = 8) -> list[AccountOut]:
        """Comptes qui correspondent à une saisie (@identifiant ou nom) ; ceux qui commencent ainsi d'abord. Un compte
        absent (suspendu compris) n'y paraît jamais."""
        needle = query.strip().lower().removeprefix("@")
        if not needle:
            return []
        found = await self._accounts.search(needle, limit * 4, now())

        def rank(account: Account) -> tuple[int, int, str]:
            handle, name = account.handle.lower(), account.display_name.lower()
            starts = handle.startswith(needle) or any(word.startswith(needle) for word in name.split())
            return (0 if handle == needle else 1, 0 if starts else 1, handle)

        return [AccountOut.model_validate(a) for a in sorted(found, key=rank)[:limit]]

    async def request_deletion(self, account_id: uuid.UUID, confirm_handle: str) -> datetime:
        """Suppression demandée : déconnexion partout, compte invisible, effacement dans 30 jours."""
        account = await self._accounts.get(account_id)
        if account is None:
            raise NotFoundError("Ce compte n'existe pas.")
        if confirm_handle.strip().lower().removeprefix("@") != account.handle:
            raise RuleViolationError("L'identifiant tapé ne correspond pas à ton compte.")
        account.deletion_requested_at = now()
        self._absent = None
        await self._accounts.save()
        await self._accounts.delete_all_tokens(account.id)
        deadline = account.deletion_requested_at + DELETION_GRACE
        await self.mail(account.id, deletion_requested_email(deadline))
        return deadline

    # ─── Équipe et suspensions (modération) ───

    async def system_account_id(self) -> uuid.UUID:
        """Le compte technique qui signe les décisions de l'examen automatique : aucune personne derrière, aucune
        connexion possible (pas de mot de passe), invisible partout (effacé dès sa création). Son identifiant contient
        un tiret, refusé à l'inscription : personne ne peut le prendre."""
        found = await self._accounts.get_by_handle(SYSTEM_HANDLE)
        if found is not None:
            return found.id
        account = await self._accounts.add(
            Account(handle=SYSTEM_HANDLE, display_name="Examen automatique", verified=True, erased_at=now())
        )
        return account.id

    async def staff_role(self, account_id: uuid.UUID) -> StaffRole | None:
        role = await self._accounts.staff_role(account_id)
        return StaffRole(role) if role else None

    async def staff_ids(self, account_ids: list[uuid.UUID]) -> set[uuid.UUID]:
        """Parmi ces comptes, ceux de l'équipe (modérateurs, admins)."""
        return await self._accounts.staff_ids(account_ids)

    async def require_staff(self, account: AccountOut) -> StaffRole:
        role = await self.staff_role(account.id)
        if role is None:
            raise ForbiddenError("Réservé à l'équipe de modération.")
        return role

    async def set_staff_role(self, handle: str, role: StaffRole | None) -> AccountOut:
        """Accorder ou retirer un rôle d'équipe. Appelé seulement depuis la ligne de commande du serveur."""
        account = await self.get_by_handle(handle.strip().lower().removeprefix("@"))
        await self._accounts.set_staff_role(account.id, role.value if role else None)
        return account

    async def suspend(self, account_id: uuid.UUID, until: datetime | None) -> None:
        """Suspendre jusqu'à `until`, ou lever la suspension (None)."""
        await self.get_account(account_id)
        self._absent = None
        await self._accounts.set_suspension(account_id, until)

    async def suspensions(self) -> list[tuple[AccountOut, datetime]]:
        """Les comptes suspendus en ce moment (pour l'équipe de modération), la suspension qui finit la première
        d'abord. Un compte effacé depuis n'y est plus."""
        found = []
        for s in await self._accounts.suspensions(now()):
            account = await self._accounts.get(s.account_id)
            if account is not None and account.erased_at is None:
                found.append((await self.get_account(account.id), s.until))
        return found

    async def suspended_until(self, account_id: uuid.UUID) -> datetime | None:
        until = await self._accounts.suspended_until(account_id)
        return until if until is not None and until > now() else None

    async def due_for_erasure(self) -> list[uuid.UUID]:
        return await self._accounts.due_for_erasure(now() - DELETION_GRACE)

    async def erased_account_id(self) -> uuid.UUID:
        """Le compte technique « Compte supprimé », créé à son premier usage : aucune personne derrière, aucune
        connexion possible (pas de mot de passe), absent partout (effacé dès sa création), jamais montré comme une
        personne (les autres voient la carte `erased_card`)."""
        if await self._accounts.get(ERASED_ID) is None:
            await self._accounts.add(
                Account(
                    id=ERASED_ID,
                    handle=ERASED_HANDLE,
                    display_name=ERASED_NAME,
                    verified=False,
                    is_private=True,
                    erased_at=now(),
                )
            )
            self._absent = None
        return ERASED_ID

    async def erased_ids(self) -> list[uuid.UUID]:
        """Les comptes effacés dont la ligne est encore là (les anciens « supprime-… », ou ceux qu'une battle, un appel
        ou un signalement en cours retient) ; jamais les comptes techniques."""
        technical = {ERASED_ID}
        if (system := await self._accounts.get_by_handle(SYSTEM_HANDLE)) is not None:
            technical.add(system.id)
        return [i for i in await self._accounts.erased_ids() if i not in technical]

    async def erase(self, account_id: uuid.UUID) -> None:
        """Fin du délai : nom, identifiant et mot de passe disparaissent ; l'identifiant redevient libre. La ligne,
        elle, attend que plus rien ne la retienne pour quitter la base (AccountService.purge)."""
        account = await self._accounts.get(account_id)
        if account is None:
            return
        account.handle = f"supprime-{account.id.hex[:12]}"
        account.display_name = "Compte supprimé"
        account.avatar_url = ""
        account.bio = ""
        account.pronouns = ""
        account.links = []
        account.pinned = []
        account.password_hash = None
        account.email, account.email_key, account.email_verified_at = "", "", None
        account.is_private = True
        account.deletion_requested_at = None
        account.erased_at = now()
        self._absent = None
        await self._accounts.save()
        await self._accounts.delete_all_tokens(account.id)

    async def authenticate(self, token: str) -> AccountOut:
        return AccountOut.model_validate(await self._account_for(token))

    async def _account_for(self, token: str) -> Account:
        """Le compte d'un jeton encore valable ; une connexion restée inactive 60 jours expire (le jeton est oublié)."""
        token_hash = _hash(token)
        account = await self._accounts.get_by_token_hash(token_hash)
        if account is None:
            raise UnauthorizedError("Connexion requise.")
        at = now()
        info = await self._accounts.session_info(token_hash)
        if info is None:
            await self._accounts.add_session_info(
                SessionInfo(token_hash=token_hash, account_id=account.id, created_at=at, last_used_at=at)
            )
        elif at - info.last_used_at > SESSION_IDLE:
            await self._accounts.delete_token(token_hash)
            raise UnauthorizedError("Ta connexion a expiré. Reconnecte-toi.")
        elif at - info.last_used_at > SESSION_TOUCH:
            info.last_used_at = at
            await self._accounts.save()
        # La langue de l'app, notée quand elle change : le résumé de la semaine partira dans celle-ci.
        if (language := current_language()) and account.language != language:
            account.language = language
            await self._accounts.save()
        return account

    async def mail_language(self, account_id: uuid.UUID) -> str:
        """La langue de l'app de ce compte à son dernier passage ; le français sans elle."""
        account = await self._accounts.get(account_id)
        return (account.language if account is not None else "") or "fr"

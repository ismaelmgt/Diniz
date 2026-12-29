import uuid
from datetime import datetime
from enum import StrEnum

from pydantic import BaseModel, ConfigDict, Field

HANDLE_PATTERN = r"^[a-z0-9_.]{3,30}$"
PASSWORD_MIN, PASSWORD_MAX = 10, 128


class AccountCreate(BaseModel):
    handle: str = Field(pattern=HANDLE_PATTERN, description="Identifiant public, 3 à 30 caractères : a-z, 0-9, _ et .")
    display_name: str = Field(min_length=1, max_length=60)
    password: str = Field(
        min_length=PASSWORD_MIN, max_length=PASSWORD_MAX, description="10 caractères au moins ; une phrase marche bien"
    )
    email: str = Field(
        default="", max_length=254, description="Mon adresse e-mail, vérifiée par `email_code` ; vide : aucune"
    )
    email_code: str = Field(default="", max_length=12, description="Le code à 6 chiffres reçu à cette adresse")


class EmailIn(BaseModel):
    """Une adresse e-mail, à vérifier par un code envoyé dessus."""

    email: str = Field(min_length=3, max_length=254)


class EmailCodeIn(BaseModel):
    code: str = Field(min_length=1, max_length=12, description="Le code à 6 chiffres reçu par e-mail")


class EmailRecoveryRequestIn(BaseModel):
    """Mot de passe oublié : recevoir un code sur l'adresse vérifiée du compte."""

    handle: str = Field(min_length=1, max_length=30)


class EmailRecoverIn(BaseModel):
    """Mot de passe oublié : le code reçu par e-mail et le nouveau mot de passe."""

    handle: str = Field(min_length=1, max_length=30)
    code: str = Field(min_length=1, max_length=12)
    new_password: str = Field(min_length=PASSWORD_MIN, max_length=PASSWORD_MAX)


class HandleOut(BaseModel):
    """Vérification d'un identifiant (inscription : disponible ? connexion : à qui est-il ?).

    Les identifiants et noms affichés sont déjà publics (profils) : rien de plus n'est révélé.
    """

    handle: str
    valid: bool = Field(description="Respecte le format : 3 à 30 caractères, a-z, 0-9, _ et .")
    available: bool = Field(description="Libre pour une inscription")
    display_name: str = Field(description="Nom affiché du compte existant (vide si libre ou invalide)")
    refusal: str = Field(default="", description="Pourquoi ce nom n'est pas permis (charte, nom réservé) ; vide sinon")


class LoginIn(BaseModel):
    handle: str = Field(min_length=1, max_length=30)
    password: str = Field(min_length=1, max_length=PASSWORD_MAX)


class PasswordChangeIn(BaseModel):
    current_password: str = Field(
        default="", max_length=PASSWORD_MAX, description="Mot de passe actuel ; vide si le compte n'en a pas encore"
    )
    new_password: str = Field(min_length=PASSWORD_MIN, max_length=PASSWORD_MAX)


class AccountOut(BaseModel):
    model_config = ConfigDict(from_attributes=True)

    id: uuid.UUID
    handle: str
    display_name: str
    verified: bool
    is_private: bool = Field(description="Profil privé : la vitrine est réservée aux abonnés acceptés")
    created_at: datetime
    avatar_url: str = Field(default="", description="Photo de profil ; vide : les initiales")
    bio: str = Field(default="", description="Présentation, 150 signes au plus")
    pronouns: str = Field(default="", description="Pronoms, facultatifs")
    links: list[str] = Field(default_factory=list, description="Liens (https), 3 au plus")
    pinned: list[str] = Field(default_factory=list, description="Œuvres épinglées en tête de l'atelier, dans l'ordre")
    pinned_threads: list[str] = Field(
        default_factory=list,
        description="Fils épinglés en tête de l'onglet Infinite (leur départ), dans l'ordre",
    )
    pinned_collabs: list[str] = Field(
        default_factory=list, description="Collaborations épinglées en tête de l'onglet Collab, dans l'ordre"
    )


class StaffRole(StrEnum):
    """Rôle d'équipe : le modérateur traite la file et décide ; l'admin aussi (et plus tard, la transparence)."""

    MODERATOR = "moderator"
    ADMIN = "admin"


class ChallengePolicy(StrEnum):
    """Qui peut me défier en battle. « close » : mes abonnés, c'est-à-dire mes proches."""

    EVERYONE = "everyone"
    CLOSE = "close"
    NOBODY = "nobody"


class ChallengePolicyIn(BaseModel):
    policy: ChallengePolicy


class MeOut(AccountOut):
    """Mon compte, avec ce que je suis seul à voir."""

    has_password: bool = Field(description="Faux pour un compte créé avant les mots de passe : à définir dans Profil")
    challenge_policy: ChallengePolicy
    recovery_codes_left: int = Field(default=0, description="Codes de secours encore utilisables ; 0 : à créer")
    email: str = Field(default="", description="Mon adresse e-mail vérifiée ; vide : aucune")


class RecoverIn(BaseModel):
    """Mot de passe oublié : un code de secours (une seule fois) et le nouveau mot de passe."""

    handle: str = Field(min_length=1, max_length=30)
    code: str = Field(
        min_length=1,
        max_length=400,
        description="Un des codes de secours, avec ou sans tiret ; la liste collée entière marche aussi",
    )
    new_password: str = Field(min_length=PASSWORD_MIN, max_length=PASSWORD_MAX)


class RecoveryCodesOut(BaseModel):
    codes: list[str] = Field(description="Les nouveaux codes, montrés une seule fois ; les anciens ne valent plus")


class SessionOut(BaseModel):
    """Un appareil connecté au compte."""

    id: str
    device: str = Field(description="Le nom envoyé par l'app (« iPhone, iOS 27 ») ; vide pour une ancienne connexion")
    created_at: datetime
    last_used_at: datetime
    current: bool = Field(description="Vrai pour l'appareil qui demande")


class AccountCreated(BaseModel):
    account: AccountOut
    access_token: str = Field(description="À conserver par l'app (Keychain / Keystore). Il n'est montré qu'une fois.")
    recovery_codes: list[str] = Field(
        default_factory=list,
        description="À l'inscription seulement : les codes de secours, à montrer une seule fois (mot de passe oublié)",
    )

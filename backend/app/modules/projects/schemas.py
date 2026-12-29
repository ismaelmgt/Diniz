import uuid
from datetime import datetime
from enum import StrEnum

from pydantic import BaseModel, Field


class Compensation(StrEnum):
    PAID = "paid"
    VOLUNTEER = "volunteer"
    EXCHANGE = "exchange"


class Level(StrEnum):
    ALL = "all"
    CONFIRMED = "confirmed"
    PRO = "pro"


class Where(StrEnum):
    ON_SITE = "on_site"
    REMOTE = "remote"
    BOTH = "both"


class Means(StrEnum):
    NONE = "none"
    SMALL = "small"
    FUNDED = "funded"


DATE = r"^(\d{4}-\d{2}-\d{2})?$"
MONTH = r"^(\d{4}-(0[1-9]|1[0-2]))?$"


class RoleIn(BaseModel):
    name: str = Field(min_length=1, max_length=40, description="« Montage », « Voix »…")
    description: str = Field(default="", max_length=300, description="La mission")
    compensation: Compensation = Compensation.VOLUNTEER
    amount: str = Field(default="", max_length=40, description="« 600 € forfait »")
    level: Level = Level.ALL
    places: int = Field(default=1, ge=1, le=10)
    ask_sample: bool = False
    ask_motivation: bool = False
    ask_availability: bool = False


class ProjectIn(BaseModel):
    title: str = Field(min_length=1, max_length=80)
    pitch: str = Field(default="", max_length=1000)
    kind: str = Field(default="", max_length=40, description="Format : « Court métrage », « Featuring »…")
    city: str = Field(default="", max_length=60)
    where: Where = Where.ON_SITE
    shoot_start: str = Field(default="", pattern=DATE)
    shoot_end: str = Field(default="", pattern=DATE)
    release: str = Field(default="", pattern=MONTH, description="Mois de sortie visé (AAAA-MM) ; vide si non précisé")
    apply_until: str = Field(default="", pattern=DATE)
    means: Means = Means.NONE
    cover_media_id: str = Field(default="", max_length=36)
    reference_media_ids: list[str] = Field(default_factory=list, max_length=6)
    my_role: str = Field(min_length=1, max_length=40, description="Le rôle que tient le porteur du projet")
    roles: list[RoleIn] = Field(min_length=1, max_length=12, description="Rôles à pourvoir")


class ProjectEditIn(BaseModel):
    """Ce que le porteur corrige après coup : le texte, le lieu et les dates (la couverture et les rôles restent)."""

    title: str = Field(min_length=1, max_length=80)
    pitch: str = Field(default="", max_length=1000)
    kind: str = Field(default="", max_length=40)
    city: str = Field(default="", max_length=60)
    where: Where = Where.ON_SITE
    shoot_start: str = Field(default="", pattern=DATE)
    shoot_end: str = Field(default="", pattern=DATE)
    release: str = Field(default="", pattern=MONTH)
    apply_until: str = Field(default="", pattern=DATE)
    means: Means = Means.NONE


class PersonOut(BaseModel):
    handle: str
    display_name: str
    avatar_url: str = Field(default="", description="Photo de profil ; vide : les initiales")


class RoleOut(BaseModel):
    id: uuid.UUID
    name: str
    description: str
    compensation: Compensation
    amount: str
    level: Level
    ask_sample: bool
    ask_motivation: bool
    ask_availability: bool
    member_handle: str = Field(description="Membre qui tient le rôle ; vide s'il est libre")
    member_name: str = Field(description="Nom du membre ; vide s'il est libre")
    member_avatar_url: str = Field(default="", description="Photo du membre ; vide : les initiales")
    i_applied: bool = Field(description="J'ai déjà proposé ma candidature pour ce rôle")


class MyPlace(StrEnum):
    OWNER = "owner"
    MEMBER = "member"
    OUTSIDE = "outside"


class ProjectOut(BaseModel):
    id: uuid.UUID
    title: str
    pitch: str
    kind: str
    city: str
    where: Where
    shoot_start: str
    shoot_end: str
    release: str
    apply_until: str
    means: Means
    cover_url: str = Field(description="Image de couverture (chemin sur le serveur) ; vide : aucune")
    reference_urls: list[str]
    owner: PersonOut
    roles: list[RoleOut]
    is_open: bool
    my_place: MyPlace
    pending_applications: int = Field(description="Candidatures en attente (pour le porteur seulement, 0 sinon)")
    messages_count: int = Field(description="Messages de l'équipe (pour l'équipe seulement, 0 sinon)")
    created_at: datetime
    missing_role: str = Field(
        default="", description="Un rôle libre qui est l'un des miens (profil pro) : « Ton rôle y manque » ; vide sinon"
    )
    near: bool = Field(default=False, description="Le projet est dans ma ville (celle de mon profil pro)")
    work_id: str = Field(default="", description="L'œuvre publiée du projet ; vide : pas encore publiée")
    read_only: bool = Field(
        default=False,
        description="J'en fais partie, sans abonnement Collab : je lis tout, je n'écris plus (rien n'est effacé)",
    )


class ApplyIn(BaseModel):
    message: str = Field(default="", max_length=500, description="Mot de motivation")
    sample_media_id: str = Field(default="", max_length=36, description="Extrait de son travail (média envoyé avant)")
    available: bool = Field(default=False, description="Disponible aux dates du projet")


class ApplicationStatus(StrEnum):
    PENDING = "pending"
    ACCEPTED = "accepted"
    DECLINED = "declined"


class ApplicationOut(BaseModel):
    id: uuid.UUID
    project_id: uuid.UUID
    project_title: str
    role_name: str
    invited: bool = Field(description="Invitation du porteur (la personne invitée l'accepte), sinon candidature")
    applicant: PersonOut
    message: str
    sample_url: str = Field(description="Extrait joint (chemin sur le serveur) ; vide : aucun")
    sample_kind: str = Field(description="image, video ou audio ; vide sans extrait")
    available: bool
    status: ApplicationStatus
    created_at: datetime


class MessageIn(BaseModel):
    text: str = Field(default="", max_length=2000)
    media_id: str = Field(default="", max_length=36, description="Photo jointe (média envoyé avant)")


class MessageOut(BaseModel):
    id: uuid.UUID
    author: PersonOut
    text: str
    media_url: str = Field(description="Photo jointe (chemin sur le serveur) ; vide : aucune")
    is_system: bool = Field(description="Message de l'app (« @nora a rejoint l'équipe »)")
    is_mine: bool
    created_at: datetime


class ProjectTeam(BaseModel):
    """Un projet vu par la messagerie : sa conversation d'équipe, ouverte au porteur et aux membres."""

    project_id: uuid.UUID
    title: str
    kind: str
    city: str
    shoot_start: str
    shoot_end: str
    cover_url: str
    member_ids: list[uuid.UUID] = Field(description="Le porteur d'abord, puis les membres")


class LegacyTeamMessage(BaseModel):
    """Un message de l'ancienne discussion d'équipe, repris dans la messagerie."""

    id: uuid.UUID
    author_id: uuid.UUID
    text: str = Field(description="Message de l'app : gardé en français, traduit à la lecture par `system_text`")
    media_id: uuid.UUID | None
    is_system: bool
    created_at: datetime


class ProjectScope(StrEnum):
    OPEN = "open"
    MINE = "mine"


class InviteIn(BaseModel):
    handle: str = Field(min_length=1, max_length=31)
    message: str = Field(default="", max_length=500)


class ProVisibility(StrEnum):
    NOBODY = "nobody"
    ACCEPTED = "accepted"
    EVERYONE = "everyone"


class Rhythm(StrEnum):
    """Quand la personne peut travailler sur un projet."""

    WEEKDAYS = "weekdays"
    WEEKEND = "weekend"
    EVENINGS = "evenings"


class StructureStatus(StrEnum):
    NONE = "none"
    PENDING = "pending"
    VERIFIED = "verified"


class ProProfileIn(BaseModel):
    visibility: ProVisibility = ProVisibility.EVERYONE
    roles: list[str] = Field(default_factory=list, max_length=5, description="Rôles : « Montage », « Voix »…")
    city: str = Field(default="", max_length=60)
    available: bool = Field(default=False, description="Ouvert aux projets")
    available_from: str = Field(
        default="", pattern=r"^(\d{4}-(0[1-9]|1[0-2]))?$", description="Mois de départ (AAAA-MM) ; vide : maintenant"
    )
    rhythms: list[Rhythm] = Field(default_factory=list, max_length=3, description="En semaine, le week-end, le soir")
    terms: list[Compensation] = Field(default_factory=list, max_length=3, description="Rémunéré, bénévole, échange")
    structure_name: str = Field(
        default="", max_length=80, description="Société ou association représentée ; vide : aucune"
    )
    siret: str = Field(default="", max_length=20, description="SIRET de la structure (14 chiffres, espaces permis)")


class ProStatusIn(BaseModel):
    enabled: bool = Field(description="Activer ou désactiver son profil pro (le désactiver n'efface rien)")


class CollaborationOut(BaseModel):
    content_id: uuid.UUID
    title: str
    thumbnail_url: str
    role: str = Field(description="Son rôle sur l'œuvre (« création » pour son auteur)")
    partners: list[PersonOut]


class ProProfileOut(BaseModel):
    handle: str
    display_name: str
    roles: list[str]
    city: str
    availability: str = Field(description="La disponibilité en une phrase : « Disponible dès mars · le week-end »")
    available: bool = Field(default=False, description="Ouvert aux projets (pour soi et pour les autres)")
    available_from: str = Field(default="", description="Mois de départ (AAAA-MM) ; vide : maintenant")
    rhythms: list[str] = Field(default_factory=list, description="weekdays, weekend, evenings")
    terms: list[str] = Field(default_factory=list, description="paid, volunteer, exchange")
    collaborations: list[CollaborationOut] = Field(description="Œuvres publiées où la personne est créditée ou autrice")
    common: list[PersonOut] = Field(description="Collaborateurs en commun avec moi")
    is_me: bool
    visibility: ProVisibility
    locked: bool = Field(description="Face Pro réservée : seul le nom est montré (demander l'accès)")
    access_requested: bool = Field(description="J'ai déjà demandé l'accès")
    projects_count: int = Field(description="Projets en cours (porteur ou membre)")
    partners_count: int = Field(description="Personnes distinctes avec qui il a collaboré")
    pending_access: int = Field(description="Demandes d'accès reçues en attente (pour soi seulement)")
    structure: str = Field(
        description="Structure représentée : vérifiée pour les autres ; la sienne quel que soit l'état"
    )
    structure_status: StructureStatus = Field(description="Pour les autres : verified ou none")
    siret: str = Field(description="SIRET déclaré (pour soi seulement)")
    enabled: bool = Field(description="Profil pro activé ; pour les autres, toujours vrai (sinon : introuvable)")


class TalentOut(BaseModel):
    handle: str
    display_name: str
    avatar_url: str = Field(default="", description="Photo de profil ; vide : les initiales")
    roles: list[str]
    city: str
    availability: str
    locked: bool
    collaborations_count: int
    common_count: int
    thumbnails: list[str] = Field(description="Jusqu'à 3 vignettes de collaborations")
    structure: str = Field(description="Structure vérifiée représentée ; vide sinon")
    cover_url: str = Field(default="", description="Son œuvre la plus forte (la plus d'aura) ; vide : aucune")
    cover_kind: str = Field(default="", description="image ou video ; vide sans œuvre")
    art: str = Field(default="", description="L'art de cette œuvre (salon) ; vide : non précisé")
    palier: int = Field(default=0, description="Son palier d'aura dans cet art (1 à 6) ; 0 : non précisé")
    common_with: str = Field(default="", description="Un collaborateur que nous avons en commun (@handle) ; vide sinon")


class RoleSuggestionOut(BaseModel):
    """Des talents pour un rôle libre d'un de mes projets : ceux qui font ce rôle, d'abord dans la ville du projet."""

    project_id: uuid.UUID
    project_title: str
    role_id: uuid.UUID
    role_name: str
    talents: list[TalentOut]


class AccessRequestOut(BaseModel):
    id: uuid.UUID
    requester: PersonOut
    created_at: datetime


class InboxItemOut(BaseModel):
    project_id: uuid.UUID
    title: str
    cover_url: str
    last_author: str = Field(description="Identifiant de l'auteur du dernier message ; vide sans message")
    last_text: str
    last_at: datetime = Field(description="Date du dernier message, ou du projet s'il n'y en a pas")
    unread: int

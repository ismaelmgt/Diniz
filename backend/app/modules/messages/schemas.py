from datetime import datetime
from enum import StrEnum

from pydantic import BaseModel, Field

from app.modules.messages import rules
from app.modules.projects.schemas import PersonOut
from app.modules.reports.schemas import ReportReason


class WhoCanWrite(StrEnum):
    EVERYONE = "everyone"  # ceux que je ne suis pas arrivent dans Demandes
    FOLLOWING = "following"  # les comptes que je suis ; les autres ne peuvent pas m'écrire
    NOBODY = "nobody"  # personne ne peut commencer une conversation avec moi


class ChatKind(StrEnum):
    DIRECT = "direct"
    GROUP = "group"
    PROJECT = "project"


class WriteMode(StrEnum):
    EVERYONE = "everyone"  # tout le monde écrit (un groupe entre proches)
    CHOSEN = "chosen"  # le créateur et ceux à qui il donne la parole ; les autres peuvent demander
    CREATOR = "creator"  # le créateur seul ; les autres lisent et donnent leur aura


class MemberRole(StrEnum):
    OWNER = "owner"  # le créateur du groupe, qui l'anime
    WRITER = "writer"  # il écrit
    READER = "reader"  # il lit (groupe animé)


class ChatFolder(StrEnum):
    ALL = "all"
    GROUPS = "groups"
    PROJECTS = "projects"
    REQUESTS = "requests"


class ChatMessageKind(StrEnum):
    TEXT = "text"
    MEDIA = "media"
    VOICE = "voice"
    WORK = "work"
    SYSTEM = "system"


class ChatSettingsOut(BaseModel):
    who_can_write: WhoCanWrite
    read_receipts: bool = Field(description="Les autres voient « Vu » sous leurs messages, et moi sous les miens")
    blur_unknown: bool = Field(description="Une photo reçue en demande reste floutée tant que je ne l'ouvre pas")
    blocked_count: int


class ChatSettingsIn(BaseModel):
    who_can_write: WhoCanWrite
    read_receipts: bool
    blur_unknown: bool


class ChatSummaryOut(BaseModel):
    unread: int = Field(description="Conversations avec des messages non lus (hors demandes et sourdine)")
    requests: int = Field(description="Demandes en attente")


class ChatMediaOut(BaseModel):
    id: str
    kind: str = Field(description="image, video ou audio (message vocal)")
    url: str = Field(description="Chemin du fichier, à joindre à l'adresse du serveur ; vide : plus disponible")
    width: int
    height: int
    duration: float = Field(description="Durée en secondes (vidéo, vocal) ; 0 pour une photo")
    poster_url: str = Field(description="Couverture d'une vidéo ; vide sinon")
    dominant_color: str
    blurred: bool = Field(description="À montrer floutée, jusqu'à ce qu'on la touche")
    eco_url: str = Field(default="", description="Version économie (voir MediaOut.eco_url) ; vide : `url`")
    standard_url: str = Field(default="", description="Version standard (voir MediaOut.standard_url) ; vide : `url`")
    stream_url: str = Field(default="", description="Vidéo : flux adaptatif HLS (voir MediaOut.stream_url)")


class ChatWorkOut(BaseModel):
    """Une œuvre partagée dans la conversation."""

    id: str
    available: bool = Field(description="Faux : effacée, retirée, ou réservée aux abonnés de son auteur")
    title: str
    creator: PersonOut
    domain: str = Field(description="Salon ; vide : publication libre")
    media_kind: str = Field(description="image ou video")
    cover_url: str
    duration: float


class ChatReplyOut(BaseModel):
    """Le message auquel celui-ci répond, cité en tête de la bulle."""

    id: str
    author_name: str
    preview: str = Field(description="Son texte, ou « Message vocal · 0:24 », « Photo »…")


class ChatReactionOut(BaseModel):
    emoji: str
    count: int
    mine: bool


class ChatAuraOut(BaseModel):
    """L'aura donnée à un message : elle reste dans le groupe, hors paliers et hors fil."""

    total: int
    mine: int = Field(description="Mes points sur ce message (de −5 à +5) ; 0 : rien donné")


class ChatMessageOut(BaseModel):
    id: str
    conversation_id: str
    kind: ChatMessageKind
    author: list[PersonOut] = Field(description="L'auteur (un élément) ; vide pour un message de l'app")
    is_mine: bool
    text: str
    media: list[ChatMediaOut]
    work: list[ChatWorkOut] = Field(description="L'œuvre partagée (un élément) ; vide sinon")
    reply_to: list[ChatReplyOut] = Field(description="Le message cité (un élément) ; vide sinon")
    reactions: list[ChatReactionOut]
    aura: ChatAuraOut = Field(default_factory=lambda: ChatAuraOut(total=0, mine=0))
    forwarded: bool
    edited: bool
    ephemeral: bool = Field(description="S'efface de lui-même (messages éphémères)")
    editable: bool = Field(description="Le mien, envoyé il y a moins de 15 minutes, avec du texte")
    deletable: bool = Field(description="Le mien, et je peux encore le supprimer pour tout le monde")
    delete_until: datetime = Field(
        description="Jusqu'à quand le supprimer sans trace (72 h) ; dans une demande pas encore acceptée, à tout moment"
    )
    created_at: datetime


class ChatReadOut(BaseModel):
    """Jusqu'où un autre membre a lu (« Vu ») : seulement si nous partageons tous deux les accusés de lecture."""

    handle: str
    name: str
    read_at: datetime


class ChatMemberOut(BaseModel):
    person: PersonOut
    nickname: str = Field(description="Son surnom dans la conversation ; vide : son nom")
    is_me: bool
    pending: bool = Field(description="N'a pas encore accepté la conversation")
    role: MemberRole = Field(default=MemberRole.WRITER, description="Dans un groupe : qui l'anime, qui écrit, qui lit")


class ChatProjectOut(BaseModel):
    id: str
    title: str
    kind: str
    city: str
    shoot_start: str
    shoot_end: str
    cover_url: str


class ChatConversationOut(BaseModel):
    id: str
    kind: ChatKind
    title: str = Field(description="Le nom à afficher : l'autre personne (ou son surnom), le groupe, le projet")
    subtitle: str = Field(description="@identifiant à deux, « 5 membres » en groupe ou en projet")
    avatars: list[PersonOut] = Field(description="À deux : l'autre ; en groupe : les premiers membres")
    project: list[ChatProjectOut] = Field(description="Le projet (un élément) d'une conversation d'équipe ; vide sinon")
    members: list[ChatMemberOut]
    is_request: bool = Field(description="Une demande que je n'ai pas encore acceptée (dossier Demandes)")
    awaiting: bool = Field(description="J'ai écrit, l'autre n'a pas encore accepté : il ne verra mon « Vu » qu'après")
    last_text: str = Field(description="Le dernier message, résumé (« Toi : … », « Lina a envoyé 3 photos »)")
    last_at: datetime
    unread: int
    muted: bool
    theme: str
    ephemeral_seconds: int
    reads: list[ChatReadOut]
    can_write: bool
    cannot_write: str = Field(description="Pourquoi je ne peux plus écrire ; vide si je peux")
    blocked_by_me: bool
    restricted: bool = Field(default=False, description="À deux : j'ai restreint cette personne")
    pinned: bool = Field(default=False, description="Épinglée en haut de ma boîte")
    write_mode: WriteMode = Field(default=WriteMode.EVERYONE, description="Groupe : qui écrit")
    is_owner: bool = Field(default=False, description="Groupe : je l'ai créé, je l'anime")
    member_count: int = Field(default=0, description="Membres en tout ; `members` n'en décrit que 100 au plus")
    my_write_request: str = Field(
        default="", description="Groupe animé : ma demande pour écrire, pending ou refused ; vide : aucune"
    )
    write_requests: int = Field(default=0, description="Groupe animé que j'anime : demandes pour écrire en attente")
    invite_link: str = Field(default="", description="Groupe que j'anime : le code de son lien d'invitation ; vide")
    description: str = Field(default="", description="Groupe : quelques mots sur lui")
    photo_url: str = Field(default="", description="Groupe : sa photo ; vide : les avatars des membres")


class ChatInviteOut(BaseModel):
    """Ce qu'on voit d'un groupe avant de le rejoindre par son lien."""

    title: str
    description: str
    photo_url: str
    owner: PersonOut
    member_count: int
    write_mode: WriteMode
    conversation_id: str = Field(description="Si j'en suis déjà membre ; vide sinon")


class ChatWriteRequestOut(BaseModel):
    person: PersonOut
    sentence: str
    created_at: datetime


class ChatGroupProfileIn(BaseModel):
    description: str = Field(max_length=300)
    photo_id: str = Field(default="", max_length=36, description="Vide : la photo est retirée")


class ChatWriteModeIn(BaseModel):
    write_mode: WriteMode


class ChatWriterIn(BaseModel):
    can_write: bool


class ChatWriteRequestIn(BaseModel):
    sentence: str = Field(min_length=1, max_length=rules.MAX_WRITE_REASON, description="Une phrase pour le créateur")


class ChatAuraIn(BaseModel):
    points: int = Field(ge=-rules.MESSAGE_AURA, le=rules.MESSAGE_AURA, description="De −5 à +5, sauf 0")


class ChatCreateIn(BaseModel):
    handles: list[str] = Field(
        default_factory=list,
        max_length=rules.MAX_GROUP - 1,
        description="Les personnes invitées ; un groupe animé peut commencer seul, puis inviter par son lien",
    )
    title: str = Field(default="", max_length=80, description="Nom du groupe ; vide : les prénoms des membres")
    write_mode: WriteMode = Field(default=WriteMode.EVERYONE, description="Groupe : qui écrit")
    description: str = Field(default="", max_length=300)
    photo_id: str = Field(default="", max_length=36, description="Une photo envoyée avant (/v1/media)")


class ChatMessageIn(BaseModel):
    text: str = Field(default="", max_length=rules.MAX_TEXT)
    media_ids: list[str] = Field(
        default_factory=list,
        max_length=rules.MAX_MEDIA,
        description="Photos ou vidéos envoyées avant (/v1/media) ; un seul son pour un message vocal",
    )
    content_id: str = Field(default="", max_length=36, description="Une œuvre à partager")
    reply_to: str = Field(default="", max_length=36, description="Le message auquel on répond")


class ChatEditIn(BaseModel):
    text: str = Field(min_length=1, max_length=rules.MAX_TEXT)


class ChatReactionIn(BaseModel):
    emoji: str = Field(min_length=1, max_length=16)


class ChatForwardIn(BaseModel):
    conversation_ids: list[str] = Field(min_length=1, max_length=10)


class ChatMuteIn(BaseModel):
    muted: bool


class ChatPinIn(BaseModel):
    pinned: bool


class ChatThemeIn(BaseModel):
    theme: str = Field(max_length=20, description="« », aube, nuit, sable ou ocean")


class ChatEphemeralIn(BaseModel):
    seconds: int = Field(description="0 (désactivés), 86 400 (24 h) ou 604 800 (7 jours)")


class ChatTitleIn(BaseModel):
    title: str = Field(max_length=80)


class ChatNicknameIn(BaseModel):
    nickname: str = Field(max_length=40, description="Vide : le surnom est retiré")


class ChatMembersIn(BaseModel):
    handles: list[str] = Field(min_length=1, max_length=rules.MAX_GROUP - 1)


class ChatReportIn(BaseModel):
    reason: ReportReason
    details: str = Field(default="", max_length=1000)

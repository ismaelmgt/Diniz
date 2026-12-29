import uuid
from datetime import datetime
from enum import StrEnum

from pydantic import BaseModel, Field

from app.modules.media.schemas import MediaOut
from app.modules.projects.schemas import PersonOut


class VersionIn(BaseModel):
    """Déposer une version : l'envoi déjà fini du fichier, son nom, et la version qu'elle complète."""

    upload_id: uuid.UUID = Field(description="L'envoi par morceaux du fichier, terminé (état « pret »)")
    label: str = Field(min_length=1, max_length=60, description="« Mix », « Couplet 2 »…")
    parent_id: str = Field(default="", max_length=36, description="La version complétée ; vide pour un départ")
    filename: str = Field(default="", max_length=120, description="Le nom du fichier sur l'appareil (« mix_v5.wav »)")


class VersionOut(BaseModel):
    id: uuid.UUID
    number: int = Field(description="Son numéro dans le projet : 1 pour la v1")
    label: str
    author: PersonOut
    media: MediaOut
    sha256: str = Field(description="L'empreinte SHA-256 du fichier, calculée sur l'appareil et vérifiée à l'arrivée")
    filename: str
    parent_id: str = Field(description="La version complétée ; vide pour un départ")
    parent_number: int = Field(description="Le numéro de la version complétée ; 0 pour un départ")
    notes_count: int
    validated: bool = Field(description="C'est la version validée par le porteur : celle qui sortira")
    can_withdraw: bool = Field(
        default=False, description="Je peux la retirer du fil : j'en suis l'auteur, ou je porte le projet"
    )
    created_at: datetime


class VersionsOut(BaseModel):
    """Le fil des versions d'un projet, la plus récente d'abord."""

    versions: list[VersionOut]
    can_validate: bool = Field(description="Je suis le porteur : je peux valider une version")


class ReadyWorkOut(BaseModel):
    """Un de mes projets dont la version validée attend d'être publiée (« Ça t'attend », dans Créer)."""

    project_id: uuid.UUID
    title: str
    cover_url: str
    version: VersionOut = Field(description="La version validée : celle qui sortira")


class ReadyWorksOut(BaseModel):
    works: list[ReadyWorkOut]


class NoteIn(BaseModel):
    at_ms: int = Field(ge=0, le=24 * 3600 * 1000, description="L'instant visé, en millisecondes depuis le début")
    text: str = Field(min_length=1, max_length=500)


class NoteOut(BaseModel):
    id: uuid.UUID
    author: PersonOut
    at_ms: int
    text: str
    mine: bool = Field(description="J'en suis l'auteur")
    can_remove: bool = Field(
        default=False, description="Je peux la retirer : j'en suis l'auteur, ou je porte le projet"
    )
    created_at: datetime


class Rubric(StrEnum):
    """Les rubriques de l'accord de répartition."""

    LYRICS = "lyrics"  # paroles
    MUSIC = "music"  # composition
    MASTER = "master"  # l'enregistrement (master)
    IMAGE = "image"  # l'image (clip, pochette)


class ShareIn(BaseModel):
    rubric: Rubric
    handle: str = Field(min_length=1, max_length=31, description="Une personne de l'équipe (« @nora » ou « nora »)")
    percent: int = Field(ge=1, le=100)


class AccordIn(BaseModel):
    """Les parts, rubrique par rubrique : celles d'une rubrique font 100. Une rubrique sans part n'est pas dans
    l'accord."""

    shares: list[ShareIn] = Field(min_length=1, max_length=40)


class ShareOut(BaseModel):
    person: PersonOut
    percent: int


class RubricOut(BaseModel):
    rubric: Rubric
    shares: list[ShareOut]


class SignerOut(BaseModel):
    person: PersonOut
    signed_at: str = Field(description="Sa signature de la révision en cours (ISO 8601) ; vide s'il n'a pas signé")


class AccordOut(BaseModel):
    revision: int = Field(description="0 : pas encore d'accord")
    rubrics: list[RubricOut]
    signers: list[SignerOut] = Field(description="Chaque personne qui a une part, le porteur d'abord")
    complete: bool = Field(description="Tous ceux qui ont une part ont signé la révision en cours")
    digest: str = Field(description="L'empreinte SHA-256 du texte de la révision en cours ; vide sans accord")
    can_edit: bool = Field(description="Je suis le porteur : je peux changer les parts")
    i_must_sign: bool = Field(description="J'ai une part et je n'ai pas encore signé cette révision")
    updated_at: str = Field(description="Dernier changement des parts (ISO 8601) ; vide sans accord")
    balanced: bool = Field(
        default=True,
        description="Chaque rubrique fait 100 % ; faux après un départ de l'équipe : le porteur complète les parts",
    )


class SignIn(BaseModel):
    """Signer exactement ce que j'ai lu : la révision et son empreinte, telles qu'affichées."""

    revision: int = Field(ge=1)
    digest: str = Field(min_length=64, max_length=64, pattern="^[0-9a-f]{64}$")


class AIPolicyValue(StrEnum):
    """Ce que l'équipe permet aux IA (entraînement et utilisation) sur l'œuvre et toutes ses versions."""

    FORBIDDEN = "forbidden"
    CONDITIONAL = "conditional"
    ALLOWED = "allowed"


class DepositOut(BaseModel):
    version_id: uuid.UUID
    number: int
    label: str
    sha256: str
    state: str = Field(description="« registered » : inscrite au registre ; « pending » : en attente du registre")
    registered_at: str = Field(description="Son inscription au registre (ISO 8601) ; vide avant")
    tree_size: int = Field(description="La taille du journal juste après son inscription ; 0 si inconnue")
    root_hash: str = Field(description="La racine de Merkle du journal juste après son inscription ; vide si inconnue")
    rights_work_id: str = Field(description="Son identifiant dans le registre ; vide avant l'inscription")


class CompareIn(BaseModel):
    upload_id: uuid.UUID = Field(
        description="Le fichier suspect, envoyé en entier ; effacé du serveur après la comparaison"
    )


class CompareHow(StrEnum):
    """Comment le fichier a été reconnu dans le fil des versions."""

    EXACT = "exact"  # le même fichier, à l'octet près
    SOUND = "sound"  # par son son : un extrait, un réencodage, un sample, ralenti, transposé…
    IMAGE = "image"  # par son image : recadrée, filtrée, en collage, en miroir…
    NONE = "none"  # rien de sûr


class CompareOut(BaseModel):
    """Un fichier suspect comparé au fil des versions : la version qu'il reprend, comment, et où."""

    how: CompareHow
    version_number: int = Field(description="La version reprise ; 0 : aucune")
    label: str
    score: int = Field(description="Codes du son alignés, ou points de l'image cohérents ; 0 pour une copie exacte")
    suspect_from: float = Field(description="Début du passage repris, dans le fichier suspect (secondes)")
    suspect_to: float = Field(description="Fin du passage repris, dans le fichier suspect (secondes)")
    version_at: float = Field(description="Où commence ce passage dans la version (secondes)")
    variant: str = Field(
        description="Ce qu'il a fallu défaire : none, tempo (ralenti, accéléré), pitch (transposé), speed (joué plus "
        "vite ou plus lentement), mirror (retourné)"
    )
    registered: bool = Field(description="La version reprise est inscrite au registre")
    registered_at: str = Field(description="Son inscription au registre (ISO 8601) ; vide si inconnue")


class ProjectProtectionOut(BaseModel):
    available: bool = Field(description="Le registre est branché sur ce serveur ; sinon, rien n'est déposé")
    policy: AIPolicyValue
    can_edit: bool = Field(description="Je suis le porteur : je fixe la politique IA")
    deposits: list[DepositOut] = Field(description="Une par version, la plus récente d'abord")


class PolicyIn(BaseModel):
    policy: AIPolicyValue


class VerifyOut(BaseModel):
    """Un fichier comparé au fil des versions, par son empreinte calculée sur l'appareil."""

    sha256: str
    version_number: int = Field(description="La version de ce projet qui a cette empreinte ; 0 : aucune")
    label: str
    registered: bool = Field(description="Cette empreinte est inscrite au registre")
    registered_at: str = Field(description="Son inscription au registre (ISO 8601) ; vide si inconnue")

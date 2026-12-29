import uuid
from datetime import datetime
from typing import Literal

from pydantic import BaseModel, Field

ProtectionState = Literal["registered", "pending", "off"]


class ProtectionOut(BaseModel):
    """Paramètres, Protection des œuvres."""

    available: bool = Field(description="Le registre KHIS Rights est réglé sur ce serveur")
    enabled: bool = Field(description="Chaque publication est protégée dès qu'elle paraît (activé par défaut)")
    registered: int = Field(description="Mes œuvres inscrites au registre")
    pending: int = Field(description="Mes œuvres en attente d'inscription (le registre ne répondait pas)")
    unprotected: int = Field(description="Mes œuvres déjà en ligne, jamais inscrites")


class ProtectionSettingIn(BaseModel):
    enabled: bool


class ProtectedFileOut(BaseModel):
    position: int
    kind: str = Field(description="image, video ou audio")
    sha256: str
    state: Literal["registered", "pending"]


class ProtectedWorkOut(BaseModel):
    """Une œuvre et sa protection : l'empreinte de chacun de ses fichiers, la date de l'inscription."""

    content_id: uuid.UUID
    title: str
    state: ProtectionState = Field(description="registered : tous ses fichiers sont inscrits ; off : rien d'inscrit")
    registered_at: str = Field(description="Date de l'inscription (ISO 8601) ; vide avant")
    tree_size: int = Field(description="Taille du journal du registre juste après l'inscription ; 0 avant")
    root_hash: str = Field(description="Racine du journal à ce moment-là ; vide avant")
    files: list[ProtectedFileOut]


class ProtectedWorksOut(BaseModel):
    works: list[ProtectedWorkOut]


class FileCheckOut(BaseModel):
    """Vérifier un fichier : son empreinte (calculée sur l'appareil) comparée aux œuvres protégées."""

    sha256: str
    registered: bool = Field(description="Cette empreinte est inscrite au registre")
    registered_at: str = Field(description="Date de la première inscription (ISO 8601) ; vide sinon")
    mine: bool = Field(description="C'est une de mes œuvres")
    content_id: str = Field(description="L'œuvre, si elle est visible ; vide sinon")
    title: str = Field(description="Son texte, si elle est visible ; vide sinon")
    creator_handle: str = Field(description="À qui elle appartient, si l'œuvre est visible ; vide sinon")
    creator_name: str = Field(description="Son nom affiché ; vide sinon")


class RegistryRecordOut(BaseModel):
    """Une inscription au registre KHIS Rights (celle d'une licence vendue, par exemple)."""

    rights_work_id: str
    registered_at: datetime
    tree_size: int
    root_hash: str

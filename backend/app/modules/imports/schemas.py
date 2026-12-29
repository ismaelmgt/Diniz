import uuid
from datetime import datetime

from pydantic import BaseModel, Field

from app.modules.content.schemas import Salon
from app.modules.media.schemas import MediaOut


class ImportItemOut(BaseModel):
    """Une publication tirée de l'archive, prête à être publiée sur Diniz."""

    id: uuid.UUID
    media: MediaOut = Field(description="Premier média")
    gallery: list[MediaOut] = Field(description="Tous les médias de la publication (carrousel)")
    caption: str = Field(description="Légende d'origine")
    suggested_title: str = Field(description="Texte proposé : la légende d'origine ; à défaut, la date")
    taken_at: datetime = Field(description="Date de la publication d'origine")


class ImportSummaryOut(BaseModel):
    added: int = Field(description="Médias ajoutés à la liste d'import")
    already_imported: int = Field(description="Déjà importés lors d'un envoi précédent")
    unsupported: int = Field(description="Ignorés : format non accepté (HEIC, etc.) ou fichier illisible")
    postponed: int = Field(
        default=0,
        description="Pas encore importés : l'espace du compte ou celui des 24 h est atteint. Renvoyer l'archive plus "
        "tard les ajoute (les publications déjà importées ne reviennent pas)",
    )
    postponed_reason: str = Field(default="", description="Pourquoi, à afficher tel quel (vide si rien n'est reporté)")
    items: list[ImportItemOut]


class ImportChoice(BaseModel):
    item_id: uuid.UUID
    domain: Salon
    title: str = Field(min_length=1, max_length=2200, description="Texte de la publication")


class ImportPublishIn(BaseModel):
    choices: list[ImportChoice] = Field(min_length=1, max_length=200)


class ImportPublishOut(BaseModel):
    published: int

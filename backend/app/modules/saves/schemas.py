import uuid

from pydantic import BaseModel, Field


class CollectionIn(BaseModel):
    name: str = Field(min_length=1, max_length=60)


class CollectionOut(BaseModel):
    id: uuid.UUID
    name: str
    works_count: int
    cover_urls: list[str] = Field(description="Jusqu'à 4 vignettes, les plus récentes d'abord")


class SavedOverviewOut(BaseModel):
    """L'onglet « Enregistrés » : la collection générale, puis les collections."""

    total: int = Field(description="Œuvres dans « Tous mes enregistrements »")
    cover_urls: list[str] = Field(description="Jusqu'à 4 vignettes de la collection générale")
    collections: list[CollectionOut]


class SaveStateOut(BaseModel):
    """Où se trouve une œuvre dans mes enregistrements (pour le panneau « Enregistrer »)."""

    saved: bool
    collection_ids: list[uuid.UUID]

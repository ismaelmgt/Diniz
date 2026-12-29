from datetime import datetime

from pydantic import BaseModel, Field


class DeletionIn(BaseModel):
    handle: str = Field(max_length=31, description="Identifiant du compte, tapé pour confirmer")


class DeletionOut(BaseModel):
    erased_at: datetime = Field(description="Date d'effacement définitif, sauf reconnexion d'ici là")

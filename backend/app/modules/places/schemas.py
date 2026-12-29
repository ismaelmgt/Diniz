from pydantic import BaseModel, Field


class CityOut(BaseModel):
    name: str = Field(description="Nom de la ville, tel qu'on l'enregistre (« Casablanca »)")
    region: str = Field(description="Région ou état, pour distinguer les homonymes ; vide si inconnue")
    country: str

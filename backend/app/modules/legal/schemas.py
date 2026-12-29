from enum import StrEnum

from pydantic import BaseModel, Field


class LegalPage(StrEnum):
    MENTIONS = "mentions"
    CONDITIONS = "conditions"
    CONFIDENTIALITE = "confidentialite"
    VENTE = "vente"


class LegalTextOut(BaseModel):
    """Un texte légal, tel que l'app l'affiche (Paramètres, Diniz) : son titre et son texte en Markdown."""

    page: LegalPage
    title: str
    language: str = Field(description="La langue du texte ; le français tant qu'il n'est pas traduit")
    markdown: str = Field(description="Titres (##), listes (-), gras (**) ; les [crochets] sont encore à remplir")

from enum import StrEnum

from pydantic import BaseModel, Field

from app.modules.feed.schemas import CreatorOut


class LibrarySort(StrEnum):
    """Les classements d'un salon. À égalité, la plus récente d'abord."""

    AURA = "aura"  # aura nette (+ moins −)
    RECENT = "recent"
    POSITIVE = "positive"  # le plus d'aura positive
    NEGATIVE = "negative"  # le plus d'aura négative
    VOTES = "votes"  # les plus notées, + et − ensemble
    DISPUTED = "disputed"  # les plus disputées : beaucoup de + et beaucoup de −
    RISING = "rising"  # en hausse : la plus forte progression de l'aura positive sur 24 h
    THREADS = "threads"  # les œuvres des fils de l'infini, à l'aura nette


class SalonCoverOut(BaseModel):
    """L'image d'un salon : la première photo de ses œuvres les mieux placées en aura."""

    domain: str = Field(description="Identifiant du salon (cinema, musique…)")
    cover_url: str = Field(description="Chemin de l'image, à joindre à l'adresse du serveur ; vide : aucune photo")


class TalentOut(BaseModel):
    """Nouveau talent : ses pairs le reconnaissent nettement plus que le public."""

    creator: CreatorOut
    palier: int = Field(ge=1, le=12)
    peers: str = Field(description="Niveau d'aura auprès des pairs : Aucune, Naissante, Moyenne, Élevée")
    public: str = Field(description="Niveau d'aura auprès du public")
    domain: str = Field(default="", description="Salon où ce talent est reconnu (cinema, musique…)")

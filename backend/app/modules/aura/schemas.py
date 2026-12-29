import uuid
from datetime import datetime

from pydantic import BaseModel, Field

from app.shared.domains import ArtDomain


class GiftIn(BaseModel):
    points: int = Field(
        description="Points donnés : positif ou négatif, jamais 0 ; au plus 5 par œuvre en tout, dans un seul sens",
        ge=-5,
        le=5,
    )
    watched_ratio: float = Field(
        ge=0, le=1, description="Part de l'œuvre vue (le don compte pleinement à partir de 70 %)"
    )


class AuraSummary(BaseModel):
    """Aura affichée d'une œuvre : + et − séparés, jamais un solde net (ARCHITECTURE section 4)."""

    content_id: uuid.UUID
    plus: int
    minus: int
    contested: bool
    has_today: bool = Field(description="Faux quand l'œuvre n'avait aucune aura positive il y a 24 h")
    today_percent: float = Field(description="Hausse de l'aura positive sur 24 h, en % (0 quand has_today est faux)")


class SetAuraIn(BaseModel):
    """Régler mon don sur une œuvre : −5 à +5 ; 0 le reprend. On passe d'un sens à l'autre en repassant par 0."""

    points: int = Field(description="Mon don voulu sur cette œuvre, signé ; 0 pour le reprendre", ge=-5, le=5)
    watched_ratio: float = Field(
        ge=0, le=1, description="Part de l'œuvre vue (le don compte pleinement à partir de 70 %)"
    )


class MyGiftOut(BaseModel):
    """Mon don sur une œuvre : au plus `cap` points, dans un seul sens ; je peux le reprendre à tout moment."""

    points: int = Field(description="Mon don sur cette œuvre, signé (0 si aucun)")
    cap: int = Field(
        description="Points au plus d'un même membre sur cette œuvre : 5 ; en battle, 5 moins ce qu'il a mis ailleurs"
    )
    own: bool = Field(default=False, description="Mon œuvre : je ne peux pas lui donner d'aura (le bouton est éteint)")


class GiftOut(BaseModel):
    content: AuraSummary
    mine: MyGiftOut


class DomainAuraOut(BaseModel):
    """Aura d'un créateur dans un domaine (carte du profil)."""

    domain: ArtDomain
    score: int = Field(description="Aura reçue, érodée dans le temps (un don compte moitié moins après 13 semaines)")
    palier: int = Field(ge=1, le=12)
    peers: str = Field(description="Reconnaissance par les pairs : Aucune, Naissante, Moyenne ou Élevée")
    public: str = Field(description="Reconnaissance par le public : Aucune, Naissante, Moyenne ou Élevée")
    has_trend: bool = Field(description="Faux tant qu'il n'y a pas d'historique d'une semaine")
    trend_percent: float = Field(description="Évolution sur 7 jours, en % (0 quand has_trend est faux)")


class TalentAura(BaseModel):
    """Créateur que ses pairs reconnaissent nettement plus que le public."""

    account_id: uuid.UUID
    palier: int
    peers: str
    public: str


class CreatorAuraOut(BaseModel):
    account_id: uuid.UUID
    domains: list[DomainAuraOut]


class GiftRecord(BaseModel):
    """Un don du registre, pour les statistiques de son auteur et de son destinataire."""

    giver_id: uuid.UUID
    creator_id: uuid.UUID
    content_id: uuid.UUID
    points: float = Field(description="Points donnés, signés, avant pondération")
    aura: float = Field(description="Aura réellement comptée (points pondérés), signée")
    given_at: datetime


class DonorLine(BaseModel):
    """Ce qu'une personne a donné à une œuvre : les dons sont publics."""

    handle: str
    display_name: str
    avatar_url: str = Field(default="", description="Photo de profil ; vide : les initiales")
    points: float = Field(description="Points donnés (somme), signés")


class WorkDonorsOut(BaseModel):
    gave: list[DonorLine] = Field(description="Ont donné de l'aura, du plus généreux au moins généreux")
    took: list[DonorLine] = Field(description="Ont retiré de l'aura (dons négatifs)")
    my_points: float = Field(description="Mon don sur cette œuvre (0 si aucun)")


class WithdrawOut(BaseModel):
    withdrawn: float = Field(description="Points repris sur l'œuvre ; je peux ensuite redonner")

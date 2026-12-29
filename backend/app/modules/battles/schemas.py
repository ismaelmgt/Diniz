from datetime import datetime
from enum import StrEnum

from pydantic import BaseModel, Field

from app.modules.aura.schemas import AuraSummary
from app.modules.content.schemas import ContentOut
from app.shared.domains import ArtDomain


class BattleScope(StrEnum):
    ACTIVE = "active"
    RESULTS = "results"
    INVITATIONS = "invitations"
    MINE = "mine"


class BattleCountOut(BaseModel):
    """Combien de battles d'une portée (le Salon n'en montre que les premières, puis « Toutes les battles · N »)."""

    count: int


class ChallengeIn(BaseModel):
    domain: ArtDomain
    theme: str = Field(min_length=2, max_length=80)
    duration_hours: int = Field(description="24, 48 ou 72 heures")
    invitees: list[str] = Field(min_length=1, max_length=9, description="Identifiants des créateurs défiés (1 à 9)")


class RespondIn(BaseModel):
    accept: bool


class EntryIn(BaseModel):
    title: str = Field(min_length=1, max_length=2200, description="Texte de la publication")
    media_id: str


class PersonOut(BaseModel):
    handle: str
    display_name: str
    avatar_url: str = Field(default="", description="Photo de profil ; vide : les initiales")


class BattleEntryOut(BaseModel):
    content: ContentOut
    aura: AuraSummary
    position: int = Field(description="Rang d'affichage pour ce spectateur (ordre tournant), à partir de 1")
    revealed: bool = Field(description="Auteur et score révélés (battle clôturée)")
    author: PersonOut = Field(description="Anonyme tant que la battle n'est pas clôturée")
    share_percent: float = Field(description="Part de l'aura reçue pendant la battle, 0 avant la clôture")
    rank: int = Field(description="Classement final, 0 avant la clôture")
    stake: float = Field(
        description="Enjeu d'aura gagné ou perdu, en points affichés (comme `points`) ; 0 avant la clôture"
    )
    points: int = Field(default=0, description="Aura reçue pendant le vote (affichée), 0 avant la clôture")
    mine: bool = Field(default=False, description="Ma propre participation (je la reconnais, les autres non)")
    live_percent: float = Field(
        default=0.0,
        description="Pendant le vote, sa part de l'aura reçue jusqu'ici, montrée seulement à qui a déjà donné son aura "
        "à ce duel (la tendance) ; 0 sinon",
    )


class BattleResultOut(BaseModel):
    """Résultat d'un créateur dans une battle clôturée."""

    battle_id: str
    theme: str
    domain: ArtDomain
    rank: int
    entries_count: int
    ended_at: datetime


class BattleOut(BaseModel):
    id: str
    domain: ArtDomain
    theme: str
    status: str = Field(description="pending, active, closed ou cancelled")
    started: bool
    ends_at: datetime = Field(description="Fin de la battle ; date de création tant qu'elle n'a pas démarré")
    challenger: PersonOut
    participants_count: int = Field(description="Créateurs ayant accepté")
    entries_count: int
    my_role: str = Field(description="none, invited (réponse attendue) ou participant")
    my_entry_sent: bool
    entries: list[BattleEntryOut]
    # Version D (vides pour une battle d'avant) :
    kind: str = Field(default="", description="play, challenge, revenge, belle, final ; vide : battle d'avant la D")
    phase: str = Field(
        default="",
        description="waiting (adversaire en recherche), invited, creating, voting, closed, cancelled ; vide : d'avant",
    )
    vote_starts_at: datetime = Field(
        description="Fin de la création, début du vote ; pour un duel pas encore commencé (ou une battle d'avant) : "
        "sa date de création"
    )
    round: int = Field(default=0, description="1, 2 (revanche), 3 (la belle)")
    score: list[int] = Field(
        default_factory=list, description="Score de la série pour un participant : [moi, l'adversaire] ; vide sinon"
    )
    opponent: list[PersonOut] = Field(
        default_factory=list, description="L'adversaire (un élément) pour un participant ; vide sinon ou en recherche"
    )
    rematch: str = Field(default="", description="Ce que je peux lancer après la fin : revenge, belle ; vide : rien")
    withdrawn_by: str = Field(default="", description="Duel annulé par un désistement : qui s'est retiré (identifiant)")
    my_flair: bool = Field(default=False, description="Spectateur : j'avais soutenu l'œuvre gagnante (+1 flair)")
    featured: bool = Field(default=False, description="Le duel à la une du jour")


class PlayIn(BaseModel):
    domain: ArtDomain


class DuelIn(BaseModel):
    domain: ArtDomain
    opponent: str = Field(min_length=1, max_length=40, description="Identifiant du créateur défié")
    theme: str = Field(default="", max_length=80, description="Le thème choisi par qui défie ; vide : le thème du jour")


class ThemeOut(BaseModel):
    domain: ArtDomain
    theme: str = Field(description="Le thème du jour ; un jour sans thème, « Thème libre » (traduit)")
    free: bool = Field(default=False, description="Vrai un jour à thème libre : personne n'avait proposé de thème")
    ends_at: datetime = Field(description="Quand le thème change (minuit UTC)")


class ThemesOut(BaseModel):
    today: ThemeOut
    candidates: list[str] = Field(description="Les thèmes proposés pour demain par le salon, les plus soutenus d'abord")
    keys: list[str] = Field(description="Les mêmes, tels qu'on les envoie pour voter (dans le même ordre)")
    my_vote: str = Field(default="", description="Mon vote (clé) ; vide : pas encore voté")
    my_proposal: str = Field(default="", description="Le thème que j'ai proposé pour demain ; vide : aucun")


class ThemeVoteIn(BaseModel):
    domain: ArtDomain
    theme: str = Field(min_length=1, max_length=80, description="La clé d'un des thèmes proposés")


class ThemeProposalIn(BaseModel):
    domain: ArtDomain
    theme: str = Field(min_length=1, max_length=80, description="Le thème proposé pour demain")


class SeasonRowOut(BaseModel):
    rank: int
    person: PersonOut
    wins: int
    losses: int


class SeasonOut(BaseModel):
    domain: ArtDomain
    key: str
    name: str = Field(description="« Saison d'automne », traduit")
    starts_at: datetime
    ends_at: datetime
    finalists: int = Field(description="Combien jouent la finale (8)")
    ranking: list[SeasonRowOut] = Field(description="Les premiers de la saison")
    me: list[SeasonRowOut] = Field(default_factory=list, description="Ma place (un élément) ; vide si je n'ai pas joué")
    flair: int = Field(default=0, description="Mon flair : les duels où j'avais soutenu l'œuvre gagnante")
    final: list[BattleOut] = Field(default_factory=list, description="Les duels de la finale de la saison passée")


class BattleHomeOut(BaseModel):
    theme: ThemeOut
    featured: list[BattleOut] = Field(
        default_factory=list, description="Le duel à la une, le plus suivi en ce moment (un élément) ; vide : aucun"
    )
    mine: list[BattleOut] = Field(description="Mes duels : en recherche, à accepter, à créer, au vote, finis récemment")
    to_vote: int = Field(description="Duels en cours de vote auxquels je n'ai pas encore donné d'aura")
    season: list[SeasonRowOut] = Field(
        default_factory=list, description="Ma place dans la saison du salon (un élément) ; vide si je n'ai pas joué"
    )
    season_name: str


class JudgedOut(BaseModel):
    """« Tes jugements » : les duels où j'ai donné de l'aura pendant le vote."""

    right: int = Field(description="Duels clos où j'avais soutenu l'œuvre gagnante (j'ai vu juste)")
    streak: int = Field(default=0, description="Mes « vu juste » d'affilée, en partant du résultat le plus récent")
    total: int = Field(description="Duels clos que j'ai jugés (ces 30 derniers jours)")
    results: list[BattleOut] = Field(description="Les duels clos que j'ai jugés, les plus récents d'abord")
    ongoing: list[BattleOut] = Field(description="Les duels au vote que j'ai déjà jugés")

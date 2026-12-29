from datetime import datetime
from enum import StrEnum

from pydantic import BaseModel, Field


class NotificationKind(StrEnum):
    AURA_RECEIVED = "aura_received"
    AURA_NEGATIVE = "aura_negative"
    CHALLENGE = "challenge"
    DUEL_STARTED = "duel_started"  # un adversaire est trouvé : le duel commence (« Jouer »), acteur = l'adversaire
    DUEL_WITHDRAWN = "duel_withdrawn"  # l'adversaire s'est désisté, acteur = lui ; rank 1 : je gagne par forfait
    BATTLE_RESULT = "battle_result"
    CALL_PODIUM = "call_podium"
    NEW_CALL = "new_call"
    FOLLOW_REQUEST = "follow_request"
    FOLLOW_ACCEPTED = "follow_accepted"  # au demandeur : le compte privé a accepté sa demande, acteur = ce compte
    NEW_WORK = "new_work"
    PRO_ACCESS_REQUEST = "pro_access_request"
    PRO_ACCESS_OPENED = "pro_access_opened"
    # Projets et atelier : toujours envoyées, sans réglage. `title` : le titre du projet ; `ref_id` : le projet.
    PROJECT_APPLICATION = "project_application"  # au porteur : acteur = qui candidate
    PROJECT_INVITATION = "project_invitation"  # à l'invité : acteur = le porteur
    PROJECT_JOINED = "project_joined"  # au porteur : l'invité a accepté, acteur = lui
    PROJECT_WELCOME = "project_welcome"  # à qui a candidaté : le porteur l'a accepté, acteur = le porteur
    ATELIER_VERSION = "atelier_version"  # à l'équipe : une version déposée, acteur = qui l'a déposée
    ACCORD_TO_SIGN = "accord_to_sign"  # à chaque personne qui a une part : une révision à signer, acteur = le porteur
    # Modération (DSA, art. 16 et 17) : toujours envoyées, sans réglage. `ref_id` : la décision, à lire en entier
    # par GET /v1/moderation/notices/{ref_id}.
    MODERATION_DECISION = "moderation_decision"  # à l'auteur : décision motivée sur son œuvre ou son compte
    REPORT_OUTCOME = "report_outcome"  # au signaleur : la suite donnée à son signalement
    APPEAL_OUTCOME = "appeal_outcome"  # à l'auteur : l'issue de son recours (DSA, art. 20), ref_id = la décision
    # Sécurité : toujours envoyée, sans réglage. `title` : l'appareil (« iPhone, iOS 27 ») ; `ref_id` : « recovery »
    # quand la connexion vient d'un code de secours (le mot de passe a changé).
    NEW_LOGIN = "new_login"


class NotificationOut(BaseModel):
    """Une ligne d'activité. Les champs sans objet pour ce type sont vides (chaîne vide, 0)."""

    id: str
    kind: NotificationKind
    actor_handle: str = Field(description="Compte le plus récent à l'origine ; vide s'il n'y en a pas")
    actor_name: str
    actor_avatar_url: str = Field(default="", description="Photo du compte à l'origine ; vide : les initiales")
    others_count: int = Field(description="Autres comptes regroupés dans la même ligne (« et 2 autres »)")
    content_id: str
    title: str = Field(description="Titre de l'œuvre ou thème de la battle ou de l'appel")
    ref_id: str = Field(description="Battle ou appel concerné")
    points: float = Field(description="Aura reçue (somme des points pondérés regroupés)")
    rank: int = Field(description="Place obtenue (résultat de battle, podium d'appel)")
    created_at: datetime
    unread: bool


class NotificationStatusOut(BaseModel):
    has_unread: bool = Field(description="Affiche un simple point sur la cloche, jamais de chiffre")


class NotificationSettingsIO(BaseModel):
    """Types de notifications activés. L'aura négative, les nouveaux appels et les nouvelles œuvres sont
    désactivés par défaut. Il n'existe aucune notification sur les abonnés gagnés (le nombre reste privé)."""

    aura_received: bool
    aura_negative: bool
    challenge: bool
    results: bool = Field(description="Résultats de battle et podiums d'appel")
    new_call: bool = Field(description="Nouvel appel à œuvres dans un salon où je publie")
    follow_request: bool
    new_work: bool = Field(description="Nouvelle œuvre d'un créateur que je suis")
    weekly_mail: bool = Field(
        default=False, description="Le résumé de la semaine par mail, le dimanche (adresse vérifiée)"
    )

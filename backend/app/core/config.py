from functools import lru_cache

from pydantic import SecretStr, field_validator
from pydantic_settings import BaseSettings, SettingsConfigDict

from app.shared.domains import ArtDomain


class Settings(BaseSettings):
    """Configuration lue dans l'environnement (préfixe DINIZ_)."""

    model_config = SettingsConfigDict(env_prefix="DINIZ_", env_file=".env", extra="ignore")

    environment: str = "development"
    database_url: str = "postgresql+asyncpg://diniz:diniz@localhost:5432/diniz"
    api_version: str = "0.1.0"
    # Salons ouverts, dans l'ordre d'affichage (identifiants de domaines). Vide = tous.
    # Exemple de lancement sur deux domaines : DINIZ_OPEN_DOMAINS='["cinema","musique"]'
    open_domains: list[str] = []
    # Tant que la vérification d'identité (une personne = un compte) n'existe pas, un compte non vérifié
    # pèse 0 dans l'aura. En développement, DINIZ_ACCOUNTS_VERIFIED_BY_DEFAULT=true permet de tester.
    accounts_verified_by_default: bool = False
    # Structures (sociétés, associations) : vérifiées à la main à partir du SIRET avant d'afficher leur nom.
    # En développement, DINIZ_STRUCTURES_VERIFIED_BY_DEFAULT=true permet de tester le badge.
    structures_verified_by_default: bool = False
    # Médias : stockage local en développement (un stockage objet type S3 prendra le relais).
    media_dir: str = "./media"
    media_url_path: str = "/media"
    # Le journal d'accès JSON de Caddy (le trafic public), lu par le Moniteur de l'équipe (monitoring/audience.py).
    caddy_access_log: str = "/var/log/caddy/diniz-public.log"
    max_image_mb: int = 20
    max_video_mb: int = 300
    # Sons : les exports de studio (WAV, AIFF, FLAC) sont lourds ; une publication en utilise des passages.
    max_audio_mb: int = 300
    # L'espace d'un compte : tous ses fichiers gardés (œuvres, brouillons, versions d'atelier, pièces jointes), et ce
    # qu'il peut envoyer en 24 h. Au-delà, l'envoi est refusé avec un message clair ; rien ne se perd.
    quota_total_gb: float = 20
    quota_daily_gb: float = 2
    # Registre d'empreintes (optionnel, non fourni) : les versions de l'atelier y inscrivent leur empreinte.
    # L'organisation et sa clé dans backend/.env (DINIZ_RIGHTS_ORGANIZATION_ID, DINIZ_RIGHTS_API_KEY). Vides : pas de
    # dépôt, et l'app ne montre pas « Protéger ».
    rights_url: str = ""
    rights_organization_id: str = ""
    rights_api_key: SecretStr = SecretStr("")
    # Bibliothèque libre : les morceaux restent chez Openverse et Internet Archive (rien n'est stocké ici, sauf le
    # passage posé sur une photo publiée).
    openverse_url: str = "https://api.openverse.org"
    archive_url: str = "https://archive.org"
    music_timeout_s: float = 8.0
    # Le catalogue Epidemic Sound (de vrais morceaux, droits réglés par Epidemic), essayé le 28 nov. 2026. Sa clé dans
    # backend/.env (DINIZ_EPIDEMIC_API_KEY). Vide : pas de catalogue. La clé gratuite ne sert qu'aux essais : en
    # production, le catalogue reste fermé tant que `epidemic_licensed` est faux (contrat payant signé).
    epidemic_url: str = "https://api.epidemicsound.com"
    epidemic_api_key: SecretStr = SecretStr("")
    epidemic_licensed: bool = False
    # La clé d'application Openverse (inscription gratuite) : sans elle, 20 recherches par minute et 200 par jour.
    # À mettre dans `.env` (DINIZ_OPENVERSE_CLIENT_ID, DINIZ_OPENVERSE_CLIENT_SECRET), jamais dans le code.
    openverse_client_id: str = ""
    openverse_client_secret: str = ""
    # Service de sens (`sens/`, SigLIP 2) sur la même machine : il lit les images et le texte des
    # œuvres ouvertes aux battles pour n'opposer dans l'arène que des œuvres de même thème. Vide : l'arène apparie
    # par le niveau seul, comme avant.
    sens_url: str = ""
    sens_timeout_s: float = 20.0
    # Cosinus minimal entre les sens de deux œuvres pour qu'elles se rencontrent. Réglé le 29 nov. 2026 sur 50 paires
    # jugées à l'œil (docs/battles-paires) : sous 0,65, 3 « même thème » sur 18 ; au-dessus, 23 sur 32 (38 sur 50
    # bien classées). Monter plus haut perd de bonnes paires sans en écarter davantage de mauvaises.
    arena_meaning_min: float = 0.65
    # Poids d'un don négatif attendu dans la note du modèle (1 : −3 compte autant que +3).
    # Parts fixées hors du modèle : exploration au hasard (ARCHITECTURE section 1) et nouveaux créateurs.
    feed_exploration_share: float = 0.30
    feed_new_creators_share: float = 0.10
    # Candidats lus par rafraîchissement et longueur d'historique envoyée au modèle.
    feed_candidates: int = 500
    feed_history: int = 256
    # Fraîcheur des fils classés : la note d'une œuvre est divisée par deux tous les N heures.
    feed_half_life_h: float = 96.0
    # Fil Récent (le même pour tous) : une œuvre avance de N heures par cran d'aura publique, log(1 + plus + moins).
    feed_recent_boost_h: float = 6.0
    # Journal des œuvres servies (jeu d'entraînement du modèle) : gardé N jours, puis effacé.
    feed_journal_days: int = 180
    # Examen automatique des médias, avant toute mise en ligne, par Sightengine (choix du 2026-11-22 :
    # des détecteurs éprouvés). Clés du compte dans backend/.env (DINIZ_SIGHTENGINE_USER, DINIZ_SIGHTENGINE_SECRET).
    # Vides : rien n'est examiné (développement). Renseignées : rien ne part sans examen ; s'il ne répond pas, la
    # publication attend.
    sightengine_user: str = ""
    sightengine_secret: SecretStr = SecretStr("")
    screening_timeout_s: float = 30.0
    # Envois par seconde vers Sightengine, selon l'offre : 1 pour Free et Starter, 10 pour Pro.
    screening_rate: float = 1.0
    # Limites de l'offre Sightengine (gratuite : 500 opérations par jour, 2 000 par mois). L'app de modération prévient
    # à 80 % ; au-delà, l'examen ne répond plus et les publications attendent.
    screening_daily_limit: int = 500
    screening_monthly_limit: int = 2000
    # Seuils (0 à 1, voir screening/rules.py). Au-dessus : floutée derrière un avertissement, ou pas mise en ligne.
    screening_blur_nudity: float = 0.6
    screening_blur_sexual: float = 0.5
    screening_refuse_sexual: float = 0.85
    screening_blur_violence: float = 0.6  # sang, blessures, corps : quel qu'en soit le genre (photo, film, dessin)
    screening_refuse_violence: float = 0.9  # blessures graves, organes, corps, en photo réelle
    # Une œuvre d'art reconnue (sculpture, tableau connu) au-dessus de ce seuil : sa nudité est floutée, pas refusée.
    screening_art: float = 0.5
    # Un texte public (publication, nom, bio, thème…) est refusé au-dessus de ce seuil (sexuel, discriminatoire,
    # insultant, violent) ; « toxique » seul, les grossièretés, reste permis.
    screening_refuse_text: float = 0.85
    # Second lecteur des textes, pour les langues que Sightengine ne lit pas (l'arabe…) : le modèle de modération
    # d'OpenAI, gratuit (choix du 2026-11-22). Clé vide : Sightengine seul.
    openai_api_key: SecretStr = SecretStr("")
    openai_moderation_model: str = "omni-moderation-latest"
    # Une vidéo : une image toutes les N secondes au moins, au plus tant d'images, réparties sur toute sa durée.
    screening_video_every_s: float = 2.0
    screening_video_frames: int = 30
    # Audit de la base : œuvres déjà publiées réexaminées à chaque tour (quand un détecteur change, ou jamais vues).
    screening_audit_batch: int = 10
    # Points de contact (DSA, art. 11 et 12), publiés par GET /v1/moderation/contact. Vides tant qu'ils ne sont pas
    # choisis : à remplir avant l'ouverture (une adresse lue par une personne, pas un robot).
    contact_email: str = ""  # pour les utilisateurs
    authorities_contact_email: str = ""  # pour les autorités des États membres, la Commission et le Comité
    contact_languages: list[str] = ["fr", "en"]

    # Appels audio : le relais TURN de secours (coturn sur la machine du serveur, `use-auth-secret`), son nom d'hôte
    # public et le secret partagé avec coturn, dans backend/.env. Vides : aucun serveur ICE n'est donné, l'appel ne
    # passe qu'en réseau local. Jamais de STUN public d'un tiers.
    turn_host: str = ""
    turn_secret: SecretStr = SecretStr("")
    # 3478 d'ordinaire ; un autre si ce port est déjà pris sur la machine du serveur.
    turn_port: int = 3478
    # Les directs : le serveur LiveKit (sur la machine du serveur) et ses clés, dans backend/.env. Vides : les directs
    # sont fermés.
    livekit_url: str = ""
    livekit_api_key: str = ""
    livekit_api_secret: SecretStr = SecretStr("")
    # Les e-mails (codes de vérification, mot de passe oublié), par un serveur SMTP : Brevo en production ; n'importe
    # quel serveur SMTP convient. Un second envoyeur, sur un autre domaine, prend le relais si le premier échoue. Rien
    # de réglé : en développement, le code s'écrit dans le journal du serveur ; ailleurs, l'envoi est fermé.
    smtp_host: str = ""
    smtp_port: int = 465
    smtp_user: str = ""
    smtp_password: SecretStr = SecretStr("")
    mail_from: str = ""
    backup_smtp_host: str = ""
    backup_smtp_port: int = 465
    backup_smtp_user: str = ""
    backup_smtp_password: SecretStr = SecretStr("")
    backup_mail_from: str = ""
    # L'inscription exige une adresse e-mail vérifiée (choix du 28 nov. 2026 : freiner les faux comptes). Une version
    # de l'app qui ne la demande pas ne peut plus créer de compte.
    signup_requires_email: bool = True
    # Notifications Apple (APNs) : le chemin de la clé .p8 et son identifiant, dans backend/.env. Vides : rien ne part.
    apns_key_path: str = ""
    apns_key_id: str = ""
    apns_team_id: str = "TEAMID0000"
    apns_bundle_id: str = "app.diniz.ios"

    # Achats (module store) : Collab payant et licences d'œuvres, vérifiés ici, jamais crus sur parole.
    # L'identifiant de l'app sur l'App Store et sur Google Play.
    store_bundle_id: str = "app.diniz.ios"
    google_play_package: str = "app.diniz.android"
    # Transactions du bac à sable d'Apple (« Sandbox ») et achats de test de Google. Vide : acceptés hors production
    # seulement. À mettre à vrai en production pendant l'examen de l'app par Apple (ses testeurs paient en Sandbox).
    store_accept_sandbox: bool | None = None
    # Essais locaux : les transactions signées par Xcode (fichier .storekit, `environment = Xcode`), qui ne remontent
    # pas jusqu'à Apple Root CA G3. Faux par défaut ; jamais pris en compte en production.
    store_accept_xcode: bool = False
    # Google Play : le chemin du fichier JSON du compte de service (API Google Play Developer), dans backend/.env.
    # Vide : les achats sur Android sont refusés (« Les achats sur Android ouvrent bientôt. »).
    google_play_key_path: str = ""
    google_play_timeout_s: float = 10.0
    # Garde-fous contre les fausses manipulations (24 nov. 2026) : rien d'irréversible en
    # masse. Au-delà, l'effacement attend le lendemain (les comptes restent cachés) et l'équipe est refusée.
    # Comptes effacés pour de bon (fin des 30 jours) par jour UTC, toutes causes confondues.
    erasures_per_day: int = 5
    # Par membre de l'équipe et par 24 h glissantes : suspensions de compte, et œuvres ou sons retirés.
    moderation_suspensions_per_day: int = 5
    moderation_removals_per_day: int = 20
    # Collab ouvert à tous, sans abonnement : DINIZ est entièrement gratuit (décision du
    # 27 nov. 2026). Vrai par défaut, partout : aucun serveur ne montre de page
    # d'abonnement. Le code d'achat reste en sommeil ; il ne se réveille qu'en mettant ce réglage à faux.
    collab_free_for_all: bool = True
    # La vente de licences, mise en attente le 24 nov. 2026 : tant que c'est
    # faux, on ne met rien en vente et on n'achète rien ; ce qui existe déjà reste lisible.
    licences_open: bool = False

    @property
    def store_sandbox_accepted(self) -> bool:
        """Le bac à sable d'Apple et les achats de test de Google : le réglage s'il est donné, sinon hors production."""
        if self.store_accept_sandbox is not None:
            return self.store_accept_sandbox
        return self.environment != "production"

    @property
    def store_xcode_accepted(self) -> bool:
        """Les transactions signées par Xcode : jamais en production."""
        return self.store_accept_xcode and self.environment != "production"

    @property
    def epidemic_enabled(self) -> bool:
        """Le catalogue Epidemic Sound : sa clé est là, et hors production, ou avec un contrat signé."""
        has_key = bool(self.epidemic_api_key.get_secret_value())
        return has_key and (self.environment != "production" or self.epidemic_licensed)

    @property
    def screening_enabled(self) -> bool:
        """Vrai quand les clés de Sightengine sont là : toute œuvre attend alors son examen avant de paraître."""
        return bool(self.sightengine_user and self.sightengine_secret.get_secret_value())

    @field_validator("open_domains")
    @classmethod
    def _known_domains(cls, value: list[str]) -> list[str]:
        known = {d.value for d in ArtDomain}
        unknown = [d for d in value if d not in known]
        if unknown:
            raise ValueError(f"Domaines inconnus : {unknown}")
        return value


@lru_cache
def get_settings() -> Settings:
    return Settings()

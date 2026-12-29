package app.diniz.core.domain

/** Une œuvre telle qu'affichée dans les fils. */
data class Work(
    val id: String,
    /** Domaine de l'œuvre ; null : publication libre. */
    val domain: ArtDomain?,
    /** Texte de la publication (2 200 caractères au plus) : il tient lieu de titre. */
    val title: String,
    val creatorHandle: String,
    val creatorName: String,
    val media: WorkMedia,
    /** Photo de profil de l'auteur ; null : ses initiales. */
    val creatorAvatarUrl: String? = null,
    val aura: WorkAura,
    /** Bandeau de battle quand l'œuvre y participe. */
    val battle: BattleTag? = null,
    /** Palier du créateur dans le domaine de l'œuvre (0 si anonyme ou inconnu). */
    val creatorPalier: Int = 0,
    /** Le lecteur connecté suit ce créateur. */
    val isFollowing: Boolean = false,
    /** Demande d'abonnement en attente (profil privé), le temps de la session. */
    val isRequested: Boolean = false,
    /** Tous les médias du carrousel, le premier compris. */
    val gallery: List<WorkMedia> = listOf(media),
    val credits: List<WorkCredit> = emptyList(),
    /** « instagram » pour une œuvre importée, vide sinon ; date d'origine « AAAA-MM-JJ » si connue. */
    val importedFrom: String = "",
    val originalDate: String = "",
    val publishedAt: java.time.Instant? = null,
    /** Son joué en boucle sur la publication (photos, carrousel) ; null : aucun. */
    val soundUrl: String? = null,
    /** Description de l'image pour les lecteurs d'écran ; vide si non renseignée. */
    val altText: String = "",
    /** Morceau publié seul : l'habillage que l'app dessine ; [media] est sa photo, [soundUrl] son son. */
    val habillage: Habillage? = null,
    /** Elle fait partie d'un fil de l'infini (continuée par son auteur, ou suite) : le signe ∞ ouvre ce fil. */
    val continued: Boolean = false,
    /** Les morceaux de la bibliothèque libre qu'elle utilise, en crédits prêts à afficher. */
    val musicCredits: List<String> = emptyList(),
    /** Le cachet du son à quelqu'un qu'elle porte (le sien, ou repris ; le premier s'il y en a plusieurs) ; `null` : aucun. */
    val soundStamp: SoundStamp? = null,
    /** Tous les sons qu'elle porte, dans l'ordre où ils sont posés : chacun garde le nom de son auteur. */
    val soundStamps: List<SoundStamp> = listOfNotNull(soundStamp),
    /** Dans un fil : pourquoi elle est là (exploration, nouveau créateur, tu suis…), dit par le serveur ; `null` ailleurs. */
    val feedWhy: String? = null,
    /** Sensible mais permise : montrée floutée derrière un avertissement (« nudite », « violence », « sensible »). */
    val warning: String? = null,
    /** La forme « Un texte » : la (première) page, que l'app dessine en vrai texte ; [media] n'en est que la couverture. */
    val page: TextPage? = null,
    /** Toutes ses pages, dans l'ordre (un texte en plusieurs pages se lit comme un carrousel) ; vide : pas un texte. */
    val pages: List<TextPage> = listOfNotNull(page),
    /** Un remix : l'œuvre d'origine et son artiste (« Remix de @artiste », un crédit qui ne se retire pas) ; `null` sinon. */
    val remixOf: RemixOrigin? = null,
    /** Les autres peuvent la remixer (toujours avec le nom de son artiste dessus). */
    val remixOpen: Boolean = false,
    /** Pour toi : quelqu'un que je suis l'a relayée, ou lui a donné de l'aura ; `null` sinon (et hors de Pour toi). */
    val sharedBy: WorkSharedBy? = null,
    /** Les stories qui racontent sa naissance (« 5 stories · voir la naissance ») ; 0 : aucune. */
    val genesisFragments: Int = 0,
)

/** L'œuvre d'origine d'un remix, telle que son crédit l'affiche : « Remix de @artiste · titre ». */
data class RemixOrigin(
    val contentId: String,
    /** L'artiste d'origine ; vide si son compte n'est plus là. */
    val handle: String,
    val name: String,
    val title: String,
)

/** Un remix sous l'œuvre d'origine (« Remixée par ») : son titre, sa vignette, son auteur. */
data class RemixLine(
    val id: String,
    val title: String,
    val thumbnailUrl: String?,
    val handle: String,
    val name: String,
    val createdAt: java.time.Instant?,
)

/** Pour toi : pourquoi une personne que je suis me montre cette œuvre (« a relayé », « a donné de l'aura »). */
data class WorkSharedBy(val kind: Kind, val person: Person) {
    enum class Kind { RELAY, AURA }
}

/** Une personne créditée sur une œuvre (« au son », « à l'image »…). */
data class WorkCredit(val handle: String, val displayName: String, val role: String)

/** Aura d'une œuvre : + et − affichés séparément, jamais un solde net. */
data class WorkAura(
    val plus: Int,
    val minus: Int,
    val contested: Boolean,
    /** Hausse de l'aura positive sur 24 h, en % ; `null` sans point de comparaison. */
    val todayPercent: Double? = null,
)

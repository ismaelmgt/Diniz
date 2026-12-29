package app.diniz.core.domain

interface FeedRepository {
    suspend fun recentWorks(limit: Int): List<Work>
    /** Pour toi : les œuvres auxquelles je donnerais de l'aura, avec l'exploration et les nouveaux créateurs. */
    suspend fun forYouWorks(limit: Int): List<Work>
    /** Abonnements : les artistes que je suis, ce que je n'ai pas encore vu d'abord. */
    suspend fun followingWorks(limit: Int): List<Work>
    /** « Pas pour moi » : l'œuvre quitte mes fils ; elle reste sur le profil de son auteur. */
    suspend fun hide(workId: String)
    suspend fun unhide(workId: String)
}

/** Le relais : faire passer l'œuvre d'un autre dans le « Pour toi » de mes abonnés, « relayé par » moi. */
interface RelayRepository {
    /** Ce que j'ai relayé, le plus récent d'abord. */
    suspend fun relayedIds(): List<String>
    suspend fun relay(workId: String)
    suspend fun unrelay(workId: String)
}

interface AuraRepository {
    suspend fun mine(workId: String): MyWorkAura
    /** Règle mon don sur une œuvre à [points] (−5 à +5 ; 0 le reprend). */
    suspend fun setMine(workId: String, points: Int, watchedRatio: Double): AuraGiftResult
    suspend fun creatorAura(accountId: String): List<DomainAura>
}

interface AccountRepository {
    /** Compte connecté, ou `null` si aucun jeton n'est enregistré. */
    suspend fun currentAccount(): Account?
    /**
     * Le compte, connecté sur cet appareil, et ses codes de secours (montrés une seule fois).
     * [email] vide : sans adresse ; sinon [emailCode] est le code reçu dessus ([sendSignupEmailCode]).
     */
    suspend fun signUp(handle: String, displayName: String, password: String, email: String, emailCode: String): SignedUp

    /** Inscription : un code à 6 chiffres part sur l'adresse, vérifié à la création du compte. */
    suspend fun sendSignupEmailCode(email: String)

    /** Ajouter ou changer l'adresse du compte : un code part sur la nouvelle adresse. */
    suspend fun sendEmailChangeCode(email: String)
    suspend fun confirmEmail(code: String)

    /** Mot de passe oublié : un code part sur l'adresse vérifiée du compte, s'il en a une. */
    suspend fun sendRecoveryEmailCode(handle: String)
    suspend fun recoverByEmail(handle: String, code: String, newPassword: String): Account

    suspend fun checkHandle(handle: String): HandleCheck

    /** Connexion sur cet appareil avec l'identifiant et le mot de passe. */
    suspend fun logIn(handle: String, password: String): Account

    /** Déconnexion de cet appareil (jeton révoqué côté serveur et effacé). */
    suspend fun logOut()

    /** Nouveau mot de passe ; [current] vide si le compte n'en a pas encore. Les autres appareils sont déconnectés. */
    suspend fun changePassword(current: String, new: String)

    suspend fun setChallengePolicy(policy: ChallengePolicy)

    /** Photo, nom, présentation, pronoms et liens de mon profil. */
    suspend fun updateProfile(draft: ProfileDraft)

    /** Mes œuvres épinglées en tête de l'atelier, dans l'ordre (3 au plus). */
    suspend fun setPinned(workIds: List<String>)

    /** Ce que j'épingle en tête de l'onglet Infinite du profil (mes fils), dans l'ordre (3 au plus). */
    suspend fun setTabPins(tab: ProfilePinTab, workIds: List<String>)

    /** Mot de passe oublié : un code de secours (une fois) et le nouveau mot de passe ; connecte cet appareil. */
    suspend fun recover(handle: String, code: String, newPassword: String): Account

    /** De nouveaux codes de secours, montrés une seule fois ; les anciens ne valent plus. */
    suspend fun newRecoveryCodes(): List<String>

    /** Mes appareils connectés, le plus récemment utilisé d'abord. */
    suspend fun sessions(): List<DeviceSession>

    /** Déconnecter un de mes appareils. */
    suspend fun endSession(id: String)
}

/** Une personne et ce qu'elle a donné à une œuvre (les dons sont publics). */
data class WorkDonor(val handle: String, val displayName: String, val points: Double, val avatarUrl: String? = null)

/** Qui a donné et qui a retiré de l'aura à une œuvre, et mon propre don. */
data class WorkDonors(
    val gave: List<WorkDonor>,
    val took: List<WorkDonor>,
    val myPoints: Double,
)

/** Crédit à enregistrer : identifiant DINIZ et rôle. */
data class CreditDraft(val handle: String, val role: String)

interface WorkRepository {
    /** Envoie les médias (1 à 10, un carrousel) puis publie l'œuvre. */
    /** `domain` null : publication libre. */
    suspend fun publish(domain: ArtDomain?, title: String, media: List<MediaUpload>, credits: List<CreditDraft> = emptyList())
    /** Donne un domaine à l'œuvre ou le lui retire (null). */
    suspend fun setSalon(workId: String, domain: ArtDomain?)
    /** [altText] : la nouvelle description de l'image ; null : inchangée. */
    suspend fun update(workId: String, text: String, credits: List<CreditDraft>, altText: String? = null): List<WorkCredit>
    /** Refusé pendant une battle en cours. */
    suspend fun delete(workId: String)
    suspend fun donors(workId: String): WorkDonors
    /** Les remix publiés de mon œuvre (« Remixée par »), le plus récent d'abord. */
    suspend fun remixes(workId: String): List<RemixLine>
    /** Ouvre mon œuvre au remix, ou la ferme ; les remix déjà publiés restent. */
    suspend fun setRemixOpen(workId: String, open: Boolean)
}

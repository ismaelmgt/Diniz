package app.diniz.core.domain

/**
 * Compte de l'utilisateur connecté. [hasPassword] est faux pour un compte créé avant les mots de passe :
 * il faut en définir un pour pouvoir se reconnecter.
 */
data class Account(
    val id: String,
    val handle: String,
    val displayName: String,
    val verified: Boolean,
    val hasPassword: Boolean = true,
    /** Profil privé : la vitrine est réservée aux abonnés acceptés. */
    val isPrivate: Boolean = false,
    val challengePolicy: ChallengePolicy = ChallengePolicy.EVERYONE,
    /** Photo de profil ; null : les initiales. */
    val avatarUrl: String? = null,
    /** Présentation, 150 signes au plus. */
    val bio: String = "",
    /** Pronoms, facultatifs. */
    val pronouns: String = "",
    /** Liens (https), 3 au plus. */
    val links: List<String> = emptyList(),
    /** Œuvres épinglées en tête de l'atelier, dans l'ordre (3 au plus). */
    val pinned: List<String> = emptyList(),
    /** Fils épinglés en tête de l'onglet Infinite (leur œuvre de départ), dans l'ordre (3 au plus). */
    val pinnedThreads: List<String> = emptyList(),
    /** Codes de secours encore utilisables (mot de passe oublié) ; 0 : à créer. */
    val recoveryCodesLeft: Int = 0,
    /** L'adresse vérifiée du compte (privée) ; vide : à ajouter. */
    val email: String = "",
)

/** L'onglet du profil qui a ses épingles, en plus de l'atelier : Infinite (un fil, par son œuvre de départ). */
enum class ProfilePinTab(val value: String) { INFINITE("infinite") }

/** Un compte tout juste créé, et ses codes de secours : montrés une seule fois, à garder. */
data class SignedUp(val account: Account, val recoveryCodes: List<String>)

/** Un appareil connecté à mon compte. */
data class DeviceSession(
    val id: String,
    /** Le nom envoyé par l'app (« Pixel 8, Android 15 ») ; vide pour une ancienne connexion. */
    val device: String,
    val createdAt: java.time.Instant,
    val lastUsedAt: java.time.Instant,
    /** L'appareil qui regarde la liste. */
    val isCurrent: Boolean,
)

/** Ce que je personnalise sur mon profil ; l'identifiant, lui, ne change pas. */
data class ProfileDraft(
    val displayName: String,
    val bio: String,
    val pronouns: String,
    val links: List<String>,
    /** Nouvelle photo ; null : inchangée. */
    val photo: MediaUpload? = null,
    /** Retirer la photo : les initiales reviennent. */
    val removesPhoto: Boolean = false,
) {
    companion object {
        const val BIO_LIMIT = 150
        const val LINKS_LIMIT = 3

        fun of(account: Account) = ProfileDraft(account.displayName, account.bio, account.pronouns, account.links)
    }
}

/** Qui peut me défier en battle. « Proches » : mes abonnés. */
enum class ChallengePolicy(val label: String) { EVERYONE(tr("Tout le monde")), CLOSE(tr("Mes proches")), NOBODY(tr("Personne")) }

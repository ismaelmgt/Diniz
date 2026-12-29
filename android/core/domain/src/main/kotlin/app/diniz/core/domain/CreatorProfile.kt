package app.diniz.core.domain

import java.time.Instant

/** Une ligne du palmarès : podium d'un appel à œuvres ou résultat de battle. */
data class PalmaresItem(
    val kind: Kind,
    val eventId: String,
    val theme: String,
    val domain: ArtDomain,
    val rank: Int,
    val entriesCount: Int,
    val endedAt: Instant,
) {
    enum class Kind { CALL, BATTLE }
}

/** Profil public, vitrine d'un créateur : aura par domaine, œuvres, palmarès. */
data class CreatorProfile(
    val handle: String,
    val displayName: String,
    val isFollowing: Boolean = false,
    val isMe: Boolean = false,
    val isPrivate: Boolean = false,
    /** Vitrine masquée : profil privé, et je n'en suis pas un abonné accepté. */
    val isLocked: Boolean = false,
    /** Ma demande d'abonnement attend la réponse du créateur. */
    val isRequested: Boolean = false,
    /** J'ai bloqué ce compte : vitrine masquée, « Débloquer » proposé. */
    val isBlocked: Boolean = false,
    val auras: List<DomainAura>,
    val works: List<Work>,
    val palmares: List<PalmaresItem>,
    /** Photo de profil ; null : les initiales. */
    val avatarUrl: String? = null,
    val bio: String = "",
    val pronouns: String = "",
    val links: List<String> = emptyList(),
    /** Œuvres épinglées (elles ouvrent l'atelier). */
    val pinned: List<String> = emptyList(),
    /** Fils épinglés en tête de l'onglet Infinite (leur œuvre de départ), dans l'ordre. */
    val pinnedThreads: List<String> = emptyList(),
) {
    val followStatus: FollowStatus
        get() = when {
            isFollowing -> FollowStatus.FOLLOWING
            isRequested -> FollowStatus.REQUESTED
            else -> FollowStatus.NONE
        }
}

interface CreatorRepository {
    suspend fun profile(handle: String): CreatorProfile
    /** Les comptes qui correspondent à ce qu'on tape (un nom, un @identifiant). */
    suspend fun search(query: String): List<Person>
}

class LoadCreatorProfile(private val repository: CreatorRepository) {
    suspend operator fun invoke(handle: String): CreatorProfile = repository.profile(handle)
}

/** Suggestions de comptes pendant la saisie d'un nom ou d'un @identifiant ; rien si le serveur ne répond pas. */
class SearchCreators(private val repository: CreatorRepository) {
    suspend operator fun invoke(query: String): List<Person> = runCatching { repository.search(query) }.getOrDefault(emptyList())
}

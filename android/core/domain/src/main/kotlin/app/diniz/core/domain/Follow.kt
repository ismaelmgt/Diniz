package app.diniz.core.domain

import java.time.Instant

/** Où j'en suis avec un créateur : rien, demande en attente (profil privé) ou abonné. */
enum class FollowStatus { NONE, REQUESTED, FOLLOWING }

/** Une demande d'abonnement reçue sur mon profil privé. */
data class FollowRequest(val handle: String, val displayName: String, val requestedAt: Instant, val avatarUrl: String? = null)

/** Un compte que j'ai bloqué. */
data class BlockedAccount(val handle: String, val displayName: String, val blockedAt: Instant)

/** Abonnements. Suivre un créateur fait de l'abonné un « proche » (son vote de battle pèse ×0,1, côté serveur). */
/**
 * Un artiste que je suis (mon profil, visible par moi seul). [isFollowing] faux : désabonné depuis la liste, il y reste
 * le temps de se raviser ; [isRequested] : réabonné à un profil privé, la demande attend.
 */
data class FollowedAccount(
    val handle: String,
    val displayName: String,
    val avatarUrl: String?,
    val since: Instant,
    val isFollowing: Boolean = true,
    val isRequested: Boolean = false,
)

/** Un de mes abonnés (mon profil, visible par moi seul). */
data class Follower(val handle: String, val displayName: String, val avatarUrl: String?, val since: Instant)

/** Un artiste que j'ai masqué de mes fils (Paramètres → Artistes masqués). */
data class MutedAccount(val handle: String, val displayName: String, val mutedAt: java.time.Instant)

interface FollowRepository {
    /** Sur un profil privé, c'est une demande. */
    suspend fun follow(handle: String): FollowStatus
    /** Se désabonner, ou retirer sa demande. */
    suspend fun unfollow(handle: String): FollowStatus
    suspend fun followRequests(): List<FollowRequest>
    suspend fun answerRequest(handle: String, accept: Boolean)
    /** Repasser en public accepte les demandes en attente (côté serveur). */
    suspend fun setPrivate(isPrivate: Boolean)
    /** Bloquer défait aussi les abonnements dans les deux sens. */
    suspend fun block(handle: String)
    suspend fun unblock(handle: String)
    suspend fun blocked(): List<BlockedAccount>
    /** Masquer un artiste de mes fils : ses œuvres n'y paraissent plus ; il n'en sait rien, son profil reste ouvert. */
    suspend fun mute(handle: String)
    suspend fun unmute(handle: String)
    suspend fun muted(): List<MutedAccount>
    /** Les artistes que je suis, le plus récent d'abord. */
    suspend fun following(): List<FollowedAccount>
    /** Mes abonnés, le plus récent d'abord. */
    suspend fun followers(): List<Follower>
    /** Retirer quelqu'un de mes abonnés : il n'en est pas prévenu. */
    suspend fun removeFollower(handle: String)
}

class FollowCreator(private val repository: FollowRepository) {
    suspend operator fun invoke(handle: String): FollowStatus = repository.follow(handle)
}

class UnfollowCreator(private val repository: FollowRepository) {
    suspend operator fun invoke(handle: String): FollowStatus = repository.unfollow(handle)
}

class LoadFollowRequests(private val repository: FollowRepository) {
    suspend operator fun invoke(): List<FollowRequest> = repository.followRequests()
}

class AnswerFollowRequest(private val repository: FollowRepository) {
    suspend operator fun invoke(handle: String, accept: Boolean) = repository.answerRequest(handle, accept)
}

class SetProfilePrivacy(private val repository: FollowRepository) {
    suspend operator fun invoke(isPrivate: Boolean) = repository.setPrivate(isPrivate)
}


class BlockCreator(private val repository: FollowRepository) {
    suspend operator fun invoke(handle: String) = repository.block(handle)
    suspend fun unblock(handle: String) = repository.unblock(handle)
}

/** Masquer un artiste de mes fils, ou le revoir. */
class MuteCreator(private val repository: FollowRepository) {
    suspend operator fun invoke(handle: String) = repository.mute(handle)
    suspend fun unmute(handle: String) = repository.unmute(handle)
    /** Les artistes que j'ai masqués, le plus récent d'abord. */
    suspend fun muted(): List<MutedAccount> = repository.muted()
}

class LoadBlocked(private val repository: FollowRepository) {
    suspend operator fun invoke(): List<BlockedAccount> = repository.blocked()
}

/** Les artistes que je suis (mon profil) : les lister, se désabonner, se raviser. */
class ManageFollowing(private val repository: FollowRepository) {
    suspend operator fun invoke(): List<FollowedAccount> = repository.following()
    suspend fun follow(handle: String): FollowStatus = repository.follow(handle)
    suspend fun unfollow(handle: String): FollowStatus = repository.unfollow(handle)
}

/** Mes abonnés (mon profil) : les lister, en retirer un. */
class ManageFollowers(private val repository: FollowRepository) {
    suspend operator fun invoke(): List<Follower> = repository.followers()
    suspend fun remove(handle: String) = repository.removeFollower(handle)
}

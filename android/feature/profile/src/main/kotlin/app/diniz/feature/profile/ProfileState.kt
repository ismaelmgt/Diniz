package app.diniz.feature.profile

import app.diniz.core.domain.CreditDraft
import app.diniz.core.domain.Account
import app.diniz.core.domain.ArtDomain
import app.diniz.core.domain.DomainAura
import app.diniz.core.domain.BlockedAccount
import app.diniz.core.domain.MutedAccount
import app.diniz.core.domain.ChallengePolicy
import app.diniz.core.domain.FollowRequest
import app.diniz.core.domain.FollowedAccount
import app.diniz.core.domain.Follower
import app.diniz.core.domain.LoadState
import app.diniz.core.domain.MediaUpload

data class ProfileState(
    val account: Account? = null,
    val auras: List<DomainAura> = emptyList(),
    val loadState: LoadState = LoadState.IDLE,
    val isPublishFormVisible: Boolean = false,
    val isSettingsVisible: Boolean = false,
    /** Demandes d'abonnement reçues (profil privé), en bandeau sur le Profil. */
    val followRequests: List<FollowRequest> = emptyList(),
    val isRequestsVisible: Boolean = false,
    /** Les artistes que je suis (mon profil, visible par moi seul) ; la liste s'ouvre depuis leur nombre. */
    val following: List<FollowedAccount> = emptyList(),
    val isFollowingVisible: Boolean = false,
    /** Mes abonnés (visibles par moi seul) : `null` tant qu'ils ne sont pas lus ; leur liste s'ouvre depuis leur nombre. */
    val followers: List<Follower>? = null,
    val isFollowersVisible: Boolean = false,
    val privacyMessage: String? = null,
    /** Comptes bloqués (Paramètres → Bloqués). */
    val blocked: List<BlockedAccount> = emptyList(),
    /** Artistes masqués de mes fils (Paramètres → Artistes masqués). */
    val muted: List<MutedAccount> = emptyList(),
    /** Œuvre dont j'ouvre les statistiques depuis mon atelier. */
    val statsWorkId: String? = null,
    val isPasswordFormVisible: Boolean = false,
    /** Déconnexion faite : la racine revient au parcours d'accueil. */
    val isSignedOut: Boolean = false,
    /** Nombre de publications de la session : recharge la vitrine après une publication. */
    val publishedCount: Int = 0,
    val openDomains: List<ArtDomain> = emptyList(),
    val isSending: Boolean = false,
    val message: String? = null,
    /** Modification du profil en cours, et son message (refus du serveur…). */
    val isSavingProfile: Boolean = false,
    val profileMessage: String? = null,
    /** Une épingle d'Infinite refusée (trois au plus, serveur injoignable…). */
    val pinMessage: String? = null,
)

sealed interface ProfileIntent {
    data object OpenFollowing : ProfileIntent
    data object DismissFollowing : ProfileIntent
    data object OpenFollowers : ProfileIntent
    data object DismissFollowers : ProfileIntent
    /** Retirer quelqu'un de mes abonnés : tout de suite, sans confirmation (il n'en est pas prévenu). */
    data class RemoveFollower(val handle: String) : ProfileIntent
    /** Se désabonner depuis la liste, ou se raviser. */
    data class ToggleFollowing(val handle: String) : ProfileIntent
    data object Load : ProfileIntent
    data object LogOut : ProfileIntent
    data object OpenSettings : ProfileIntent
    data object LoadBlocked : ProfileIntent
    data class Unblock(val handle: String) : ProfileIntent
    data object LoadMuted : ProfileIntent
    data class Unmute(val handle: String) : ProfileIntent
    data class SetChallengePolicy(val policy: ChallengePolicy) : ProfileIntent
    data class OpenWorkStats(val workId: String) : ProfileIntent
    data object DismissWorkStats : ProfileIntent
    data object Imported : ProfileIntent
    data class SetPrivate(val isPrivate: Boolean) : ProfileIntent
    data object OpenRequests : ProfileIntent
    data object DismissRequests : ProfileIntent
    data class AnswerRequest(val handle: String, val accept: Boolean) : ProfileIntent
    data object DismissSettings : ProfileIntent
    data object OpenPasswordForm : ProfileIntent
    data object DismissPasswordForm : ProfileIntent
    data class ChangePassword(val current: String, val new: String) : ProfileIntent
    /** Le « + » du profil : publier une œuvre. */
    data object OpenPublishForm : ProfileIntent
    data object DismissPublishForm : ProfileIntent
    data class Publish(val domain: ArtDomain?, val title: String, val media: List<MediaUpload>, val credits: List<CreditDraft>) : ProfileIntent
}

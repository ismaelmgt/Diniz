package app.diniz.feature.profile

import app.diniz.core.designsystem.theme.DinizPreferences
import app.diniz.core.domain.tr
import app.diniz.core.domain.ManageMyProfile
import app.diniz.core.domain.ProfileDraft
import app.diniz.core.domain.ProfilePinTab
import app.diniz.core.domain.CreditDraft
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.diniz.core.domain.ArtDomain
import app.diniz.core.domain.DinizFailure
import app.diniz.core.domain.LoadCreatorAura
import app.diniz.core.domain.LoadCurrentAccount
import app.diniz.core.domain.LoadOpenDomains
import app.diniz.core.domain.LoadState
import app.diniz.core.domain.MediaUpload
import app.diniz.core.domain.PublishWork
import app.diniz.core.domain.LogOut
import app.diniz.core.domain.ChangePassword
import app.diniz.core.domain.AnswerFollowRequest
import app.diniz.core.domain.LoadFollowRequests
import app.diniz.core.domain.SetProfilePrivacy
import app.diniz.core.domain.BlockCreator
import app.diniz.core.domain.ChallengePolicy
import app.diniz.core.domain.LoadBlocked
import app.diniz.core.domain.MuteCreator
import app.diniz.core.domain.ManageFollowers
import app.diniz.core.domain.ManageFollowing
import app.diniz.core.domain.FollowedAccount
import app.diniz.core.domain.FollowStatus
import app.diniz.core.designsystem.component.PublishedWorks
import app.diniz.core.designsystem.component.WorkChanges
import app.diniz.core.domain.SetChallengePolicy
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
class ProfileViewModel @Inject constructor(
    private val loadCurrentAccount: LoadCurrentAccount,
    private val logOut: LogOut,
    private val changePassword: ChangePassword,
    private val loadFollowRequests: LoadFollowRequests,
    private val answerFollowRequest: AnswerFollowRequest,
    private val setProfilePrivacy: SetProfilePrivacy,
    private val loadBlocked: LoadBlocked,
    private val blockCreator: BlockCreator,
    private val muteCreator: MuteCreator,
    private val manageFollowing: ManageFollowing,
    private val manageFollowers: ManageFollowers,
    private val setChallengePolicy: SetChallengePolicy,
    private val loadOpenDomains: LoadOpenDomains,
    private val publishWork: PublishWork,
    private val loadCreatorAura: LoadCreatorAura,
    private val manageProfile: ManageMyProfile,
) : ViewModel() {
    private val _state = MutableStateFlow(ProfileState())
    val state: StateFlow<ProfileState> = _state.asStateFlow()

    init {
        // Une publication vient d'aboutir : mon atelier la montre.
        viewModelScope.launch {
            PublishedWorks.events.collect {
                if (_state.value.account == null) return@collect
                // La vitrine se recharge sur ce compteur ; le profil (compteurs, aura) se relit aussi.
                _state.update { it.copy(publishedCount = it.publishedCount + 1) }
                load()
            }
        }
    }

    /** Enregistre ma photo, mon nom, ma présentation, mes pronoms et mes liens ; [onDone] si c'est fait. */
    fun saveProfile(draft: ProfileDraft, onDone: () -> Unit) {
        if (_state.value.isSavingProfile) return
        _state.update { it.copy(isSavingProfile = true, profileMessage = null) }
        viewModelScope.launch {
            try {
                manageProfile.update(draft)
                val account = runCatching { loadCurrentAccount() }.getOrNull()
                _state.update { it.copy(account = account ?: it.account, publishedCount = it.publishedCount + 1) }
                onDone()
            } catch (failure: DinizFailure.Rejected) {
                _state.update { it.copy(profileMessage = failure.reason) }
            } catch (error: Exception) {
                _state.update { it.copy(profileMessage = tr("Ton profil n'a pas pu être enregistré. Réessaie dans un instant.")) }
            } finally {
                _state.update { it.copy(isSavingProfile = false) }
            }
        }
    }

    fun clearProfileMessage() = _state.update { it.copy(profileMessage = null) }

    /** Épingle l'œuvre en tête de mon atelier (3 au plus), ou la désépingle. */
    fun togglePin(workId: String) {
        val account = _state.value.account ?: return
        val pinned = if (workId in account.pinned) {
            account.pinned - workId
        } else if (account.pinned.size >= 3) {
            _state.update { it.copy(message = tr("3 œuvres épinglées au plus : désépingles-en une d'abord.")) }
            return
        } else {
            account.pinned + workId
        }
        viewModelScope.launch {
            try {
                manageProfile.pin(pinned)
                // Le nombre de publications sert de clé : la vitrine se recharge, dans le nouvel ordre.
                _state.update { it.copy(account = account.copy(pinned = pinned), publishedCount = it.publishedCount + 1) }
            } catch (failure: DinizFailure.Rejected) {
                _state.update { it.copy(message = failure.reason) }
            } catch (error: Exception) {
                _state.update { it.copy(message = tr("L'œuvre n'a pas pu être épinglée. Réessaie dans un instant.")) }
            }
        }
    }

    /** Épingle un fil (par son œuvre de départ) en tête de mon onglet Infinite (3 au plus), ou le désépingle. */
    fun togglePin(workId: String, tab: ProfilePinTab) {
        val account = _state.value.account ?: return
        val current = account.pinnedThreads
        val pinned = if (workId in current) {
            current - workId
        } else if (current.size >= 3) {
            _state.update { it.copy(pinMessage = tr("3 épingles au plus : désépingles-en une d'abord.")) }
            return
        } else {
            current + workId
        }
        viewModelScope.launch {
            try {
                manageProfile.pin(pinned, tab)
                _state.update { it.copy(account = account.copy(pinnedThreads = pinned), pinMessage = null) }
            } catch (failure: DinizFailure.Rejected) {
                _state.update { it.copy(pinMessage = failure.reason) }
            } catch (error: Exception) {
                _state.update { it.copy(pinMessage = tr("L'épingle n'a pas pu être posée. Réessaie dans un instant.")) }
            }
        }
    }

    fun onIntent(intent: ProfileIntent) {
        when (intent) {
            ProfileIntent.Load -> load()
            ProfileIntent.LogOut -> signOut()
            is ProfileIntent.SetPrivate -> updatePrivacy(intent.isPrivate)
            ProfileIntent.OpenRequests -> _state.update { it.copy(isRequestsVisible = true) }
            ProfileIntent.DismissRequests -> _state.update { it.copy(isRequestsVisible = false) }
            ProfileIntent.OpenFollowing -> {
                _state.update { it.copy(isFollowingVisible = true) }
                refreshFollowing()
            }
            // Ceux dont je me suis désabonné quittent la liste en la refermant.
            ProfileIntent.DismissFollowing -> _state.update { s ->
                s.copy(isFollowingVisible = false, following = s.following.filter { it.isFollowing || it.isRequested })
            }
            is ProfileIntent.ToggleFollowing -> toggleFollowing(intent.handle)
            ProfileIntent.OpenFollowers -> {
                _state.update { it.copy(isFollowersVisible = true) }
                refreshFollowers()
            }
            ProfileIntent.DismissFollowers -> _state.update { it.copy(isFollowersVisible = false) }
            is ProfileIntent.RemoveFollower -> removeFollower(intent.handle)
            is ProfileIntent.AnswerRequest -> answer(intent.handle, intent.accept)
            is ProfileIntent.OpenWorkStats -> _state.update { it.copy(statsWorkId = intent.workId) }
            ProfileIntent.DismissWorkStats -> _state.update { it.copy(statsWorkId = null) }
            // Œuvres importées : l'atelier se recharge (même mécanisme qu'après une publication).
            ProfileIntent.Imported -> _state.update { it.copy(publishedCount = it.publishedCount + 1) }
            ProfileIntent.LoadBlocked -> viewModelScope.launch {
                runCatching { loadBlocked() }.onSuccess { list -> _state.update { it.copy(blocked = list) } }
            }
            is ProfileIntent.Unblock -> unblock(intent.handle)
            ProfileIntent.LoadMuted -> viewModelScope.launch {
                runCatching { muteCreator.muted() }.onSuccess { list -> _state.update { it.copy(muted = list) } }
            }
            is ProfileIntent.Unmute -> unmute(intent.handle)
            is ProfileIntent.SetChallengePolicy -> updateChallengePolicy(intent.policy)
            ProfileIntent.OpenSettings -> _state.update { it.copy(isSettingsVisible = true) }
            ProfileIntent.DismissSettings -> _state.update { it.copy(isSettingsVisible = false) }
            ProfileIntent.OpenPasswordForm -> _state.update { it.copy(isPasswordFormVisible = true, message = null) }
            ProfileIntent.DismissPasswordForm -> _state.update { it.copy(isPasswordFormVisible = false, message = null) }
            is ProfileIntent.ChangePassword -> updatePassword(intent.current, intent.new)
            ProfileIntent.OpenPublishForm -> {
                _state.update { it.copy(isPublishFormVisible = true, message = null) }
                refreshDomains()
            }
            ProfileIntent.DismissPublishForm -> _state.update { it.copy(isPublishFormVisible = false) }
            is ProfileIntent.Publish -> publish(intent.domain, intent.title, intent.media, intent.credits)
        }
    }

    private fun load() {
        _state.update { it.copy(loadState = LoadState.LOADING) }
        viewModelScope.launch {
            runCatching {
                val account = loadCurrentAccount()
                val auras = account?.let { runCatching { loadCreatorAura(it.id) }.getOrNull() }.orEmpty()
                account to auras
            }.onSuccess { (account, auras) ->
                _state.update { it.copy(account = account, auras = auras, loadState = LoadState.LOADED) }
                refreshRequests()
                refreshFollowing()
            }.onFailure { _state.update { it.copy(loadState = LoadState.FAILED) } }
        }
    }

    /** Les artistes que je suis, relus ; ceux dont je viens de me désabonner restent, le temps de se raviser. */
    private fun refreshFollowing() {
        viewModelScope.launch {
            val fresh = runCatching { manageFollowing() }.getOrNull() ?: return@launch
            _state.update { s ->
                val undone = s.following.filter { !it.isFollowing && !it.isRequested && fresh.none { f -> f.handle == it.handle } }
                s.copy(following = fresh + undone)
            }
        }
    }

    /** Mes abonnés, relus (le nombre affiché suit la liste). */
    private fun refreshFollowers() {
        viewModelScope.launch {
            runCatching { manageFollowers() }.onSuccess { fresh -> _state.update { it.copy(followers = fresh) } }
        }
    }

    /** Retirer un abonné : il quitte la liste et le compteur tout de suite ; il revient si le serveur refuse. */
    private fun removeFollower(handle: String) {
        val before = _state.value.followers ?: return
        _state.update { s -> s.copy(followers = s.followers?.filter { it.handle != handle }) }
        viewModelScope.launch {
            runCatching { manageFollowers.remove(handle) }.onFailure { _state.update { it.copy(followers = before) } }
        }
    }

    /** Se désabonner depuis la liste (il y reste), ou se réabonner : bascule tout de suite, revient si le serveur refuse. */
    private fun toggleFollowing(handle: String) {
        val before = _state.value.following.firstOrNull { it.handle == handle } ?: return
        val wasFollowing = before.isFollowing || before.isRequested
        fun set(change: (FollowedAccount) -> FollowedAccount) =
            _state.update { s -> s.copy(following = s.following.map { if (it.handle == handle) change(it) else it }) }
        set { it.copy(isFollowing = !wasFollowing, isRequested = false) }
        viewModelScope.launch {
            runCatching { if (wasFollowing) manageFollowing.unfollow(handle) else manageFollowing.follow(handle) }
                .onSuccess { status ->
                    set { it.copy(isFollowing = status == FollowStatus.FOLLOWING, isRequested = status == FollowStatus.REQUESTED) }
                }
                .onFailure { set { before } }
        }
    }

    private fun unblock(handle: String) {
        val before = _state.value.blocked
        _state.update { it.copy(blocked = before.filterNot { b -> b.handle == handle }) }
        viewModelScope.launch {
            runCatching { blockCreator.unblock(handle) }.onFailure { _state.update { it.copy(blocked = before) } }
        }
    }

    /** Revoir un artiste masqué : il quitte la liste tout de suite, et y revient si le serveur refuse. */
    private fun unmute(handle: String) {
        val before = _state.value.muted
        _state.update { it.copy(muted = before.filterNot { m -> m.handle == handle }) }
        viewModelScope.launch {
            runCatching { muteCreator.unmute(handle) }
                .onSuccess { WorkChanges.changed("") }
                .onFailure { _state.update { it.copy(muted = before) } }
        }
    }

    /** Qui peut me défier : bascule optimiste, revient si le serveur refuse. */
    private fun updateChallengePolicy(policy: ChallengePolicy) {
        val was = _state.value.account?.challengePolicy ?: return
        if (was == policy) return
        _state.update { it.copy(account = it.account?.copy(challengePolicy = policy), privacyMessage = null) }
        viewModelScope.launch {
            runCatching { setChallengePolicy(policy) }.onFailure {
                _state.update {
                    it.copy(
                        account = it.account?.copy(challengePolicy = was),
                        privacyMessage = tr("Le réglage n'a pas pu être enregistré. Réessaie dans un instant."),
                    )
                }
            }
        }
    }

    private fun refreshRequests() {
        if (_state.value.account?.isPrivate != true) {
            _state.update { it.copy(followRequests = emptyList()) }
            return
        }
        viewModelScope.launch {
            val requests = runCatching { loadFollowRequests() }.getOrDefault(emptyList())
            _state.update { it.copy(followRequests = requests) }
        }
    }

    /** Profil privé ou public : bascule optimiste. Repasser en public accepte les demandes (côté serveur). */
    private fun updatePrivacy(isPrivate: Boolean) {
        val was = _state.value.account?.isPrivate ?: return
        if (was == isPrivate) return
        _state.update { it.copy(account = it.account?.copy(isPrivate = isPrivate), privacyMessage = null) }
        viewModelScope.launch {
            try {
                setProfilePrivacy(isPrivate)
                refreshRequests()
            } catch (_: DinizFailure) {
                _state.update {
                    it.copy(
                        account = it.account?.copy(isPrivate = was),
                        privacyMessage = tr("Le réglage n'a pas pu être enregistré. Réessaie dans un instant."),
                    )
                }
            }
        }
    }

    /** Accepter ou refuser : la demande quitte la liste tout de suite, revient si le serveur refuse. */
    private fun answer(handle: String, accept: Boolean) {
        val before = _state.value.followRequests
        val after = before.filterNot { it.handle == handle }
        _state.update { it.copy(followRequests = after, isRequestsVisible = after.isNotEmpty() && it.isRequestsVisible) }
        viewModelScope.launch {
            runCatching { answerFollowRequest(handle, accept) }
                .onFailure { _state.update { it.copy(followRequests = before) } }
        }
    }

    private fun signOut() = sending {
        // Même sans réseau, le jeton local est effacé : on ressort de l'app.
        runCatching { logOut() }
        // La phrase d'aide sur l'aura reviendra à la connexion suivante.
        DinizPreferences.updateAuraHintDismissed(false)
        _state.update { ProfileState(isSignedOut = true) }
    }

    private fun updatePassword(current: String, new: String) = sending {
        try {
            changePassword(current, new)
            val account = runCatching { loadCurrentAccount() }.getOrNull() ?: _state.value.account
            _state.update { it.copy(account = account, isPasswordFormVisible = false, message = null) }
        } catch (failure: DinizFailure.Rejected) {
            _state.update { it.copy(message = failure.reason) }
        } catch (_: DinizFailure.NotSignedIn) {
            _state.update { it.copy(message = tr("Ta session a expiré. Reconnecte-toi.")) }
        } catch (_: DinizFailure) {
            _state.update { it.copy(message = tr("Le serveur est injoignable. Réessaie dans un instant.")) }
        }
    }

    private fun publish(domain: ArtDomain?, title: String, media: List<MediaUpload>, credits: List<CreditDraft>) = sending {
        try {
            publishWork(domain, title, media, credits)
            _state.update { it.copy(isPublishFormVisible = false, publishedCount = it.publishedCount + 1) }
        } catch (_: DinizFailure.NotSignedIn) {
            _state.update { it.copy(message = tr("Crée ton compte pour publier.")) }
        } catch (failure: DinizFailure.Rejected) {
            _state.update { it.copy(message = failure.reason) }
        } catch (_: DinizFailure) {
            _state.update { it.copy(message = tr("Publication impossible pour l'instant.")) }
        }
    }

    private fun refreshDomains() {
        viewModelScope.launch {
            val domains = runCatching { loadOpenDomains() }.getOrDefault(emptyList())
            _state.update { it.copy(openDomains = domains) }
        }
    }

    private fun sending(block: suspend () -> Unit) {
        if (_state.value.isSending) return
        _state.update { it.copy(isSending = true) }
        viewModelScope.launch {
            try {
                block()
            } finally {
                _state.update { it.copy(isSending = false) }
            }
        }
    }
}

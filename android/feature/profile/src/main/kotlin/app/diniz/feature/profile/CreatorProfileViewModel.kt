package app.diniz.feature.profile

import app.diniz.core.designsystem.component.WorkChanges
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.diniz.core.domain.CreatorProfile
import app.diniz.core.domain.DinizFailure
import app.diniz.core.domain.WorkAura
import app.diniz.core.domain.AuraGiftSession
import app.diniz.core.domain.GiveAura
import app.diniz.core.domain.LoadMyWorkAura
import app.diniz.core.domain.BlockCreator
import app.diniz.core.domain.FollowCreator
import app.diniz.core.domain.FollowStatus
import app.diniz.core.domain.LoadCreatorProfile
import app.diniz.core.domain.UnfollowCreator
import app.diniz.core.domain.LoadState
import app.diniz.core.domain.RecordWorkView
import app.diniz.core.domain.ViewSurface
import app.diniz.core.domain.Work
import app.diniz.core.domain.WorkViewTracker
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CreatorProfileState(
    val profile: CreatorProfile? = null,
    val loadState: LoadState = LoadState.IDLE,
    /** Œuvre ouverte en plein écran depuis la grille. */
    val viewerWorkId: String? = null,
    val watched: Map<String, Double> = emptyMap(),
)

sealed interface CreatorProfileIntent {
    data class Load(val handle: String) : CreatorProfileIntent
    data class View(val workId: String) : CreatorProfileIntent
    data class Shown(val workId: String?) : CreatorProfileIntent
    data object CloseViewer : CreatorProfileIntent
    data class Progress(val workId: String, val ratio: Double) : CreatorProfileIntent
    data object ToggleFollow : CreatorProfileIntent
    data object Block : CreatorProfileIntent
    data object Unblock : CreatorProfileIntent
}

/** Vitrine d'un créateur (profil public, et bas de mon propre profil). */
@HiltViewModel
class CreatorProfileViewModel @Inject constructor(
    private val loadCreatorProfile: LoadCreatorProfile,
    loadMyWorkAura: LoadMyWorkAura,
    giveAura: GiveAura,
    private val recordWorkView: RecordWorkView,
    private val followCreator: FollowCreator,
    private val unfollowCreator: UnfollowCreator,
    private val blockCreator: BlockCreator,
) : ViewModel() {
    private val _state = MutableStateFlow(CreatorProfileState())
    val state: StateFlow<CreatorProfileState> = _state.asStateFlow()

    /** Don d'aura par geste, annulable quelques secondes (bouton Aura des pages d'œuvre). */
    val gifts = AuraGiftSession(giveAura, loadMyWorkAura, viewModelScope) { id, aura -> applyAura(id, aura) }

    init {
        // Œuvre modifiée ou supprimée depuis sa fiche : la vitrine se recharge.
        viewModelScope.launch { WorkChanges.events.collect { _state.value.profile?.handle?.let(::load) } }
    }
    private val tracker = WorkViewTracker(ViewSurface.PROFILE)

    fun onIntent(intent: CreatorProfileIntent) {
        when (intent) {
            is CreatorProfileIntent.Load -> load(intent.handle)
            is CreatorProfileIntent.View -> _state.update { it.copy(viewerWorkId = intent.workId) }
            is CreatorProfileIntent.Shown -> {
                val s = _state.value
                val position = s.profile?.works?.indexOfFirst { it.id == intent.workId }?.coerceAtLeast(0) ?: 0
                tracker.show(intent.workId, position) { s.watched[it] ?: 0.0 }?.let { viewModelScope.launch { recordWorkView(it) } }
            }
            CreatorProfileIntent.CloseViewer -> _state.update { it.copy(viewerWorkId = null) }
            is CreatorProfileIntent.Progress -> _state.update {
                it.copy(watched = it.watched + (intent.workId to maxOf(it.watched[intent.workId] ?: 0.0, intent.ratio)))
            }
            CreatorProfileIntent.ToggleFollow -> toggleFollow()
            CreatorProfileIntent.Block -> setBlocked(true)
            CreatorProfileIntent.Unblock -> setBlocked(false)
        }
    }

    /** Bloquer ou débloquer, puis recharger : la vitrine se masque ou revient. */
    private fun setBlocked(blocked: Boolean) {
        val handle = _state.value.profile?.handle ?: return
        viewModelScope.launch {
            runCatching { if (blocked) blockCreator(handle) else blockCreator.unblock(handle) }
            load(handle)
        }
    }

    private fun load(handle: String) {
        _state.update { it.copy(loadState = LoadState.LOADING) }
        viewModelScope.launch {
            runCatching { loadCreatorProfile(handle) }
                .onSuccess { profile -> _state.update { it.copy(profile = profile, loadState = LoadState.LOADED) } }
                .onFailure { _state.update { it.copy(loadState = LoadState.FAILED) } }
        }
    }


    /** Aura mise à jour après un don accepté par le serveur. */
    private fun applyAura(workId: String, aura: WorkAura) {
        _state.update { s ->
            s.copy(profile = s.profile?.let { p -> p.copy(works = p.works.map { if (it.id == workId) it.copy(aura = aura) else it }) })
        }
    }


    /** Abonnement depuis le profil : bascule optimiste, revert si le serveur refuse. Profil privé : une demande. */
    private fun toggleFollow() {
        val profile = _state.value.profile ?: return
        val was = profile.followStatus
        apply(if (was == FollowStatus.NONE) FollowStatus.FOLLOWING else FollowStatus.NONE)
        viewModelScope.launch {
            val now = runCatching {
                if (was == FollowStatus.NONE) followCreator(profile.handle) else unfollowCreator(profile.handle)
            }.getOrDefault(was)
            apply(now)
        }
    }

    private fun apply(status: FollowStatus) = _state.update {
        it.copy(
            profile = it.profile?.copy(
                isFollowing = status == FollowStatus.FOLLOWING,
                isRequested = status == FollowStatus.REQUESTED,
            ),
        )
    }

}

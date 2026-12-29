package app.diniz.feature.feed

import app.diniz.core.designsystem.component.PublishedWorks
import app.diniz.core.designsystem.component.WorkChanges
import app.diniz.core.designsystem.theme.DinizPreferences
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.diniz.core.domain.AuraGiftSession
import app.diniz.core.domain.DinizFailure
import app.diniz.core.domain.WorkAura
import app.diniz.core.domain.FlushWorkViews
import app.diniz.core.domain.RecordWorkView
import app.diniz.core.domain.ViewSurface
import app.diniz.core.domain.WorkViewTracker
import app.diniz.core.domain.GiveAura
import app.diniz.core.domain.LoadMyWorkAura
import app.diniz.core.domain.FollowCreator
import app.diniz.core.domain.FollowStatus
import app.diniz.core.domain.LoadCurrentAccount
import app.diniz.core.domain.LoadFeedWorks
import app.diniz.core.domain.FeedMode
import app.diniz.core.domain.UnfollowCreator
import app.diniz.core.domain.LoadState
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch


@HiltViewModel
class FeedViewModel @Inject constructor(
    private val loadFeed: LoadFeedWorks,
    loadMyWorkAura: LoadMyWorkAura,
    giveAura: GiveAura,
    private val recordWorkView: RecordWorkView,
    private val flushWorkViews: FlushWorkViews,
    private val loadCurrentAccount: LoadCurrentAccount,
    private val followCreator: FollowCreator,
    private val unfollowCreator: UnfollowCreator,
) : ViewModel() {
    // Le fil choisi la dernière fois : on le retrouve en revenant dans l'app.
    private val _state = MutableStateFlow(
        FeedState(mode = FeedMode.entries.firstOrNull { it.name == DinizPreferences.feedMode } ?: FeedMode.POUR_TOI),
    )
    val state: StateFlow<FeedState> = _state.asStateFlow()

    init {
        // Œuvre modifiée ou supprimée depuis sa fiche : le fil se recharge.
        viewModelScope.launch { WorkChanges.events.collect { load() } }
        viewModelScope.launch { PublishedWorks.events.collect { load() } }
    }

    /** Don d'aura par geste, annulable quelques secondes (bouton Aura des pages d'œuvre). */
    val gifts = AuraGiftSession(giveAura, loadMyWorkAura, viewModelScope) { id, aura -> applyAura(id, aura) }
    private var tracker = WorkViewTracker(surfaceOf(_state.value.mode))

    fun onIntent(intent: FeedIntent) {
        when (intent) {
            is FeedIntent.SelectMode -> {
                if (intent.mode == _state.value.mode) return
                // L'œuvre affichée est enregistrée avec le fil qu'on quitte, puis le nouveau fil se charge.
                track(null)
                tracker = WorkViewTracker(surfaceOf(intent.mode))
                DinizPreferences.updateFeedMode(intent.mode.name)
                _state.update { it.copy(mode = intent.mode, works = emptyList(), currentWorkId = null, loadState = LoadState.IDLE) }
                load()
            }
            FeedIntent.Load -> load()
            FeedIntent.BackToTop -> {
                _state.update { it.copy(currentWorkId = it.works.firstOrNull()?.id) }
                load()
            }
            is FeedIntent.Show -> {
                _state.update { it.copy(currentWorkId = intent.workId) }
                track(intent.workId)
            }
            FeedIntent.Resume -> track(_state.value.currentWorkId)
            FeedIntent.Leave -> tracker.show(null, 0) { _state.value.watched[it] ?: 0.0 }?.let { view ->
                viewModelScope.launch { recordWorkView(view) }
            }
            FeedIntent.Pause -> {
                val view = tracker.show(null, 0) { _state.value.watched[it] ?: 0.0 }
                viewModelScope.launch {
                    view?.let { recordWorkView(it) }
                    flushWorkViews()
                }
            }
            is FeedIntent.Progress -> _state.update {
                it.copy(watched = it.watched + (intent.workId to maxOf(it.watched[intent.workId] ?: 0.0, intent.ratio)))
            }
            is FeedIntent.ToggleFollow -> toggleFollow(intent.workId)
        }
    }

    /** Où l'œuvre a été vue, pour le journal des visionnages. */
    private fun surfaceOf(mode: FeedMode) = when (mode) {
        FeedMode.POUR_TOI -> ViewSurface.FEED_FOR_YOU
        FeedMode.ABONNEMENTS -> ViewSurface.FEED_FOLLOWING
        FeedMode.RECENT -> ViewSurface.FEED_RECENT
    }

    /** Journal des visionnages (futur entraînement de la recommandation) : l'œuvre qui quitte l'écran est enregistrée. */
    private fun track(workId: String?) {
        val s = _state.value
        val position = s.works.indexOfFirst { it.id == workId }.coerceAtLeast(0)
        tracker.show(workId, position) { s.watched[it] ?: 0.0 }?.let { viewModelScope.launch { recordWorkView(it) } }
    }

    private fun load() {
        if (_state.value.loadState == LoadState.LOADING) return
        _state.update { it.copy(loadState = LoadState.LOADING) }
        val mode = _state.value.mode
        viewModelScope.launch {
            runCatching { loadFeed(mode) }
                .onSuccess { works ->
                    _state.update { current ->
                        if (current.mode != mode) return@update current // on a changé de fil entre-temps
                        val keep = current.currentWorkId?.takeIf { id -> works.any { it.id == id } }
                        current.copy(works = works, currentWorkId = keep ?: works.firstOrNull()?.id, loadState = LoadState.LOADED)
                    }
                }
                .onFailure { _state.update { if (it.mode == mode) it.copy(loadState = LoadState.FAILED) else it } }
            _state.update { it.copy(myHandle = runCatching { loadCurrentAccount()?.handle }.getOrNull()) }
        }
    }

    /** Abonnement : bascule optimiste, revert si le serveur refuse. Un profil privé répond par une demande. */
    private fun toggleFollow(workId: String) {
        val work = _state.value.works.firstOrNull { it.id == workId } ?: return
        val was = when {
            work.isFollowing -> FollowStatus.FOLLOWING
            work.isRequested -> FollowStatus.REQUESTED
            else -> FollowStatus.NONE
        }
        setStatus(work.creatorHandle, if (was == FollowStatus.NONE) FollowStatus.FOLLOWING else FollowStatus.NONE)
        viewModelScope.launch {
            val now = runCatching {
                if (was == FollowStatus.NONE) followCreator(work.creatorHandle) else unfollowCreator(work.creatorHandle)
            }.getOrDefault(was)
            setStatus(work.creatorHandle, now)
        }
    }

    /** Même créateur sur plusieurs œuvres du fil : on garde l'état cohérent partout. */
    private fun setStatus(handle: String, status: FollowStatus) {
        _state.update { s ->
            s.copy(
                works = s.works.map {
                    if (it.creatorHandle == handle) {
                        it.copy(isFollowing = status == FollowStatus.FOLLOWING, isRequested = status == FollowStatus.REQUESTED)
                    } else {
                        it
                    }
                },
            )
        }
    }

    /** Aura mise à jour après un don accepté par le serveur. */
    private fun applyAura(workId: String, aura: WorkAura) {
        _state.update { s -> s.copy(works = s.works.map { if (it.id == workId) it.copy(aura = aura) else it }) }
    }

}

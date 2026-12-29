package app.diniz.feature.profile

import androidx.lifecycle.ViewModel
import app.diniz.core.domain.tr
import androidx.lifecycle.viewModelScope
import app.diniz.core.domain.ActivityItem
import app.diniz.core.domain.DinizFailure
import app.diniz.core.domain.LoadActivity
import app.diniz.core.domain.LoadState
import app.diniz.core.domain.ManageNotificationSettings
import app.diniz.core.domain.ModerationNotice
import app.diniz.core.domain.NotificationSettings
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class NotificationsState(
    val items: List<ActivityItem> = emptyList(),
    /** Un simple point sur la cloche, jamais de chiffre. */
    val hasUnread: Boolean = false,
    val loadState: LoadState = LoadState.IDLE,
    val settings: NotificationSettings? = null,
    val message: String? = null,
)

/** Activité (cloche du Profil) et choix des notifications (Paramètres). */
@HiltViewModel
class NotificationsViewModel @Inject constructor(
    private val loadActivity: LoadActivity,
    private val manageSettings: ManageNotificationSettings,
) : ViewModel() {
    private val _state = MutableStateFlow(NotificationsState())
    val state: StateFlow<NotificationsState> = _state.asStateFlow()

    fun refreshStatus() = viewModelScope.launch {
        runCatching { loadActivity.hasUnread() }.onSuccess { unread -> _state.update { it.copy(hasUnread = unread) } }
    }

    /** Ouvre l'activité : elle est lue en même temps (le point disparaît). */
    fun open() = viewModelScope.launch {
        _state.update { it.copy(loadState = LoadState.LOADING) }
        runCatching { loadActivity() }
            .onSuccess { items ->
                _state.update { it.copy(items = items, loadState = LoadState.LOADED, hasUnread = false) }
                if (items.any { it.isUnread }) runCatching { loadActivity.markRead() }
            }
            .onFailure { _state.update { it.copy(loadState = LoadState.FAILED) } }
    }

    /** Effacer une ligne (glissée vers la droite), sans confirmation ; elle revient à sa place si le serveur refuse. */
    fun remove(item: ActivityItem) {
        val before = _state.value.items
        if (before.none { it.id == item.id }) return
        _state.update { s -> s.copy(items = s.items.filterNot { it.id == item.id }) }
        viewModelScope.launch {
            runCatching { loadActivity.remove(item.id) }.onFailure { error ->
                if (error is kotlinx.coroutines.CancellationException) throw error
                _state.update { s -> if (s.items.any { it.id == item.id }) s else s.copy(items = before) }
            }
        }
    }

    /** Une décision de modération qui me concerne ; null si elle ne se charge pas. */
    suspend fun moderationNotice(id: String): ModerationNotice? = runCatching { loadActivity.moderationNotice(id) }.getOrNull()

    /** Contester une décision ; rend la raison d'un refus, ou null si le recours est parti. */
    suspend fun appeal(decisionId: String, statement: String): String? = try {
        loadActivity.appeal(decisionId, statement)
        null
    } catch (failure: DinizFailure.Rejected) {
        failure.reason
    } catch (error: Exception) {
        if (error is kotlinx.coroutines.CancellationException) throw error
        tr("Le recours n'a pas pu être envoyé. Réessaie dans un instant.")
    }

    fun loadSettings() = viewModelScope.launch {
        runCatching { manageSettings.load() }.onSuccess { s -> _state.update { it.copy(settings = s) } }
    }

    /** Bascule optimiste ; revient en arrière si le serveur refuse. */
    fun update(change: (NotificationSettings) -> NotificationSettings) {
        val previous = _state.value.settings ?: return
        val next = change(previous)
        _state.update { it.copy(settings = next, message = null) }
        viewModelScope.launch {
            runCatching { manageSettings.save(next) }
                .onSuccess { s -> _state.update { it.copy(settings = s) } }
                .onFailure {
                    _state.update { it.copy(settings = previous, message = tr("Le réglage n'a pas pu être enregistré. Réessaie dans un instant.")) }
                }
        }
    }
}

package app.diniz.feature.echo

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.diniz.core.designsystem.echo.EchoChainState
import app.diniz.core.designsystem.theme.DinizPreferences
import app.diniz.core.domain.EchoRepository
import app.diniz.core.domain.FeedMode
import app.diniz.core.domain.LoadState
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * L'onglet Infinite : la galerie des piles, en trois fils comme Général ; une pile ouvre les mères en plein écran, de
 * bas en haut comme dans le fil.
 */
@HiltViewModel
class EchoViewModel @Inject constructor(
    private val repository: EchoRepository,
) : ViewModel() {
    // Le fil choisi la dernière fois : on le retrouve en revenant dans l'app.
    private val _state = MutableStateFlow(
        EchoState(mode = FeedMode.entries.firstOrNull { it.name == DinizPreferences.echoMode } ?: FeedMode.POUR_TOI),
    )
    val state: StateFlow<EchoState> = _state.asStateFlow()

    /**
     * La chaîne parcourue dans chaque mère, gardée tant que l'onglet vit (comme l'iPhone) : on peut entrer dans une
     * suite, refermer, changer d'onglet, puis revenir où l'on en était.
     */
    val chains = mutableMapOf<String, EchoChainState>()

    fun onIntent(intent: EchoIntent) {
        when (intent) {
            EchoIntent.Load -> load()
            is EchoIntent.SelectMode -> {
                _state.update { it.copy(mode = intent.mode) }
                DinizPreferences.updateEchoMode(intent.mode.name)
            }
            is EchoIntent.Open -> _state.update { it.copy(openedId = intent.workId) }
            EchoIntent.Close -> _state.update { it.copy(openedId = null) }
        }
    }

    private fun load() {
        if (_state.value.loadState == LoadState.LOADING) return
        _state.update { it.copy(loadState = LoadState.LOADING) }
        viewModelScope.launch {
            val gallery = async { runCatching { repository.gallery() } }
            runCatching { repository.mothers() }
                .onSuccess { mothers ->
                    val piles = gallery.await().getOrNull()
                    _state.update { it.copy(mothers = mothers, gallery = piles ?: it.gallery, loadState = LoadState.LOADED) }
                }
                .onFailure { _state.update { it.copy(loadState = LoadState.FAILED) } }
        }
    }
}

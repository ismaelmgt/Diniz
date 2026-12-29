package app.diniz.feature.profile

import androidx.lifecycle.ViewModel
import app.diniz.core.domain.tr
import androidx.lifecycle.viewModelScope
import app.diniz.core.domain.Donor
import app.diniz.core.domain.ExportMyStats
import app.diniz.core.domain.LoadMyDonors
import app.diniz.core.domain.LoadMyStats
import app.diniz.core.domain.LoadMyWorkStats
import app.diniz.core.domain.LoadState
import app.diniz.core.domain.MyStats
import app.diniz.core.domain.StatsPeriod
import app.diniz.core.domain.WorkStats
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class StatsState(
    val period: StatsPeriod = StatsPeriod.MONTH,
    val stats: MyStats? = null,
    val loadState: LoadState = LoadState.IDLE,
    val donors: List<Donor> = emptyList(),
    val donorsByRecent: Boolean = false,
    val works: List<WorkStats> = emptyList(),
    val work: WorkStats? = null,
    val isExporting: Boolean = false,
    /** Fichier prêt à partager. */
    val exportPath: String? = null,
    val message: String? = null,
) {
    val sortedDonors: List<Donor> get() = if (donorsByRecent) donors.sortedByDescending { it.lastGivenAt } else donors
}

/** Mes statistiques : vue d'ensemble, donateurs, œuvres, export CSV. Visibles par moi seul. */
@HiltViewModel
class StatsViewModel @Inject constructor(
    private val loadMyStats: LoadMyStats,
    private val loadMyDonors: LoadMyDonors,
    private val loadMyWorkStats: LoadMyWorkStats,
    private val exportMyStats: ExportMyStats,
) : ViewModel() {
    private val _state = MutableStateFlow(StatsState())
    val state: StateFlow<StatsState> = _state.asStateFlow()

    fun load() {
        _state.update { it.copy(loadState = LoadState.LOADING) }
        viewModelScope.launch {
            runCatching { loadMyStats(_state.value.period) }
                .onSuccess { s -> _state.update { it.copy(stats = s, loadState = LoadState.LOADED) } }
                .onFailure { _state.update { it.copy(loadState = LoadState.FAILED) } }
        }
    }

    fun select(period: StatsPeriod) {
        if (period == _state.value.period) return
        _state.update { it.copy(period = period, exportPath = null) }
        load()
    }

    fun loadDonors() = viewModelScope.launch {
        val donors = runCatching { loadMyDonors(_state.value.period) }.getOrDefault(emptyList())
        _state.update { it.copy(donors = donors) }
    }

    fun sortDonorsByRecent(recent: Boolean) = _state.update { it.copy(donorsByRecent = recent) }

    fun loadWorks() = viewModelScope.launch {
        val works = runCatching { loadMyWorkStats(StatsPeriod.ALL) }.getOrDefault(emptyList())
        _state.update { it.copy(works = works) }
    }

    /** Métriques d'une œuvre, depuis sa création. */
    fun open(workId: String) {
        _state.update { s -> s.copy(work = s.works.firstOrNull { it.id == workId } ?: s.work?.takeIf { it.id == workId }) }
        viewModelScope.launch {
            runCatching { loadMyWorkStats(workId, StatsPeriod.ALL) }.onSuccess { w -> _state.update { it.copy(work = w) } }
        }
    }

    fun export() {
        if (_state.value.isExporting) return
        _state.update { it.copy(isExporting = true, message = null) }
        viewModelScope.launch {
            runCatching { exportMyStats(_state.value.period) }
                .onSuccess { path -> _state.update { it.copy(exportPath = path, isExporting = false) } }
                .onFailure {
                    _state.update { it.copy(isExporting = false, message = tr("L'export n'a pas pu être préparé. Réessaie dans un instant.")) }
                }
        }
    }
}

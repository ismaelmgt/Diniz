package app.diniz.feature.profile

import android.content.Context
import app.diniz.core.domain.tr
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.diniz.core.domain.DeleteMyAccount
import app.diniz.core.domain.DinizFailure
import app.diniz.core.domain.DownloadMyArchive
import app.diniz.core.domain.LegalPage
import app.diniz.core.domain.LegalText
import app.diniz.core.domain.LoadLegalText
import app.diniz.core.domain.LoadMyReports
import app.diniz.core.domain.Report
import app.diniz.core.domain.ReportKind
import app.diniz.core.domain.ReportReason
import app.diniz.core.domain.SendReport
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SupportState(
    val reports: List<Report> = emptyList(),
    val archivePath: String? = null,
    val isPreparingArchive: Boolean = false,
    val isDeleting: Boolean = false,
    val isDeleted: Boolean = false,
    val message: String? = null,
    /** Taille du cache local (vidéos et images déjà vues), en octets. */
    val cacheBytes: Long = 0,
    val isSending: Boolean = false,
    val isSent: Boolean = false,
    val reportMessage: String? = null,
)

/** Aide et signalement, Mes données, Supprimer le compte, cache. */
@HiltViewModel
class SupportViewModel @Inject constructor(
    private val sendReport: SendReport,
    private val loadMyReports: LoadMyReports,
    private val downloadMyArchive: DownloadMyArchive,
    private val deleteMyAccount: DeleteMyAccount,
    private val loadLegalText: LoadLegalText,
    @ApplicationContext private val context: Context,
) : ViewModel() {
    private val _state = MutableStateFlow(SupportState())
    val state: StateFlow<SupportState> = _state.asStateFlow()

    /** Un texte légal lu sur le serveur ; `null` s'il est injoignable. */
    suspend fun legalText(page: LegalPage): LegalText? = try {
        loadLegalText(page)
    } catch (_: DinizFailure) {
        null
    }

    fun loadReports() = viewModelScope.launch {
        runCatching { loadMyReports() }.onSuccess { list -> _state.update { it.copy(reports = list) } }
    }

    fun report(kind: ReportKind, target: String, reason: ReportReason, details: String) = viewModelScope.launch {
        _state.update { it.copy(isSending = true, reportMessage = null) }
        try {
            sendReport(kind, target, reason, details.trim())
            _state.update { it.copy(isSending = false, isSent = true) }
        } catch (failure: DinizFailure.Rejected) {
            _state.update { it.copy(isSending = false, reportMessage = failure.reason) }
        } catch (error: Exception) {
            _state.update { it.copy(isSending = false, reportMessage = tr("Le signalement n'est pas parti. Réessaie dans un instant.")) }
        }
    }

    fun resetReport() = _state.update { it.copy(isSent = false, reportMessage = null, isSending = false) }

    fun prepareArchive() = viewModelScope.launch {
        _state.update { it.copy(isPreparingArchive = true, message = null) }
        runCatching { downloadMyArchive() }
            .onSuccess { path -> _state.update { it.copy(isPreparingArchive = false, archivePath = path) } }
            .onFailure {
                _state.update {
                    it.copy(isPreparingArchive = false, message = tr("L'archive n'a pas pu être préparée. Réessaie dans un instant."))
                }
            }
    }

    fun deleteAccount(handle: String) = viewModelScope.launch {
        _state.update { it.copy(isDeleting = true, message = null) }
        try {
            deleteMyAccount(handle)
            _state.update { it.copy(isDeleting = false, isDeleted = true) }
        } catch (failure: DinizFailure.Rejected) {
            _state.update { it.copy(isDeleting = false, message = failure.reason) }
        } catch (error: Exception) {
            _state.update { it.copy(isDeleting = false, message = tr("La suppression n'a pas pu être demandée. Réessaie dans un instant.")) }
        }
    }

    fun measureCache() = viewModelScope.launch {
        val size = withContext(Dispatchers.IO) { context.cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() } }
        _state.update { it.copy(cacheBytes = size) }
    }

    fun clearCache() = viewModelScope.launch {
        withContext(Dispatchers.IO) { context.cacheDir.listFiles()?.forEach(File::deleteRecursively) }
        _state.update { it.copy(archivePath = null) }
        measureCache()
    }
}

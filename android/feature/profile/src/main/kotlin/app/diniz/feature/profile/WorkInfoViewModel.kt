package app.diniz.feature.profile

import app.diniz.core.designsystem.label.label
import app.diniz.core.domain.tr
import app.diniz.core.domain.LoadOpenDomains
import app.diniz.core.domain.ArtDomain
import android.media.MediaMetadataRetriever
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.diniz.core.designsystem.component.WorkChanges
import app.diniz.core.domain.HideFromFeed
import app.diniz.core.domain.MuteCreator
import app.diniz.core.domain.CreditDraft
import app.diniz.core.domain.DinizFailure
import app.diniz.core.domain.LoadCurrentAccount
import app.diniz.core.domain.LoadMyWorkStats
import app.diniz.core.domain.ManageWork
import app.diniz.core.domain.MediaKind
import app.diniz.core.domain.StatsPeriod
import app.diniz.core.domain.Work
import app.diniz.core.domain.WorkCredit
import app.diniz.core.domain.WorkDonors
import app.diniz.core.domain.WorkStats
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class WorkInfoState(
    val text: String = "",
    /** La description de l'image (vide si aucune). */
    val altText: String = "",
    val credits: List<WorkCredit> = emptyList(),
    val isMine: Boolean = false,
    val donors: WorkDonors? = null,
    val stats: WorkStats? = null,
    val duration: String? = null,
    val message: String? = null,
    val isWorking: Boolean = false,
    /** Supprimée : la fiche se ferme. */
    val isDeleted: Boolean = false,
    /** Modification enregistrée : le panneau d'édition se ferme. */
    val savedCount: Int = 0,
    /** Domaine de l'œuvre ; null : publication libre. */
    val salon: ArtDomain? = null,
    /** Domaines ouverts, proposés pour changer celui de l'œuvre. */
    val openDomains: List<ArtDomain> = emptyList(),
    /**
     * Écarté de mes fils (l'œuvre, ou l'artiste) : le panneau se ferme aussitôt, sans confirmation. On revient sur un
     * artiste masqué depuis Paramètres → Artistes masqués.
     */
    val isSetAside: Boolean = false,
    /** Mes œuvres : les remix publiés (« Remixée par »), le plus récent d'abord. */
    val remixes: List<app.diniz.core.domain.RemixLine> = emptyList(),
    /** « Les autres peuvent la remixer » (toujours avec le nom de son artiste dessus). */
    val remixOpen: Boolean = false,
    /** Le brouillon du remix que le studio ouvre, une fois préparé par le serveur ; null sinon. */
    val remixDraft: app.diniz.core.domain.PublicationDraft? = null,
)

/**
 * Panneau « ••• » d'une œuvre : à propos, dons publics ; chez les autres, la remixer, l'artiste (suivre) et ce que
 * j'écarte de mes fils ; pour son créateur, ses chiffres, ses remix, modifier et supprimer.
 */
@HiltViewModel
class WorkInfoViewModel @Inject constructor(
    private val loadCurrentAccount: LoadCurrentAccount,
    private val manageWork: ManageWork,
    private val loadWorkStats: LoadMyWorkStats,
    private val loadOpenDomains: LoadOpenDomains,
    private val hideFromFeed: HideFromFeed,
    private val muteCreator: MuteCreator,
) : ViewModel() {
    private val _state = MutableStateFlow(WorkInfoState())
    val state: StateFlow<WorkInfoState> = _state.asStateFlow()
    private var work: Work? = null
    /**
     * Écarté (ou revu) pendant que le panneau est ouvert : les fils se rechargent à sa fermeture seulement, sinon
     * l'œuvre disparaîtrait du fil sous le panneau avant qu'on ait pu lire le message et son « Annuler ».
     */
    private var changedWhileOpen = false

    fun start(work: Work) {
        // Le même panneau rouvert (le ViewModel survit à sa fermeture) : il repart ouvert, pas déjà « écarté ».
        if (this.work?.id == work.id) {
            _state.update { it.copy(isSetAside = false) }
            return
        }
        this.work = work
        _state.value = WorkInfoState(
            text = work.title, altText = work.altText, credits = work.credits, salon = work.domain, remixOpen = work.remixOpen,
        )
        viewModelScope.launch {
            val mine = runCatching { loadCurrentAccount()?.handle }.getOrNull() == work.creatorHandle && work.creatorHandle.isNotEmpty()
            _state.update { it.copy(isMine = mine) }
            runCatching { manageWork.donors(work.id) }.onSuccess { d -> _state.update { it.copy(donors = d) } }
            if (mine) {
                runCatching { loadWorkStats(work.id, StatsPeriod.ALL) }.onSuccess { s -> _state.update { it.copy(stats = s) } }
                runCatching { loadOpenDomains() }.onSuccess { d -> _state.update { it.copy(openDomains = d) } }
                runCatching { manageWork.remixes(work.id) }.onSuccess { r -> _state.update { it.copy(remixes = r) } }
            }
            if (work.media.kind == MediaKind.VIDEO && work.gallery.size == 1) {
                val duration = withContext(Dispatchers.IO) { durationOf(work.media.url) }
                _state.update { it.copy(duration = duration) }
            }
        }
    }

    /** [altText] null : la description ne change pas (une page de texte n'en a pas). */
    fun save(text: String, altText: String?, credits: List<CreditDraft>) = act(tr("La modification n'a pas abouti. Réessaie dans un instant.")) { work ->
        val saved = manageWork.update(work.id, text, credits, altText)
        _state.update {
            it.copy(text = text, altText = altText ?: it.altText, credits = saved, message = null, savedCount = it.savedCount + 1)
        }
        WorkChanges.changed(work.id)
    }

    /** Donner un domaine à l'œuvre ou le lui retirer (null). Impossible pour une participation à une battle. */
    fun setSalon(domain: ArtDomain?) = act(tr("Le changement n'a pas abouti. Réessaie dans un instant.")) { work ->
        manageWork.setSalon(work.id, domain)
        _state.update {
            it.copy(
                salon = domain,
                message = domain?.let { d -> tr("Domaine : %1\$s.", d.label) } ?: tr("Sans domaine : c'est une publication libre."),
            )
        }
        WorkChanges.changed(work.id)
    }

    fun delete() = act(tr("La suppression n'a pas abouti. Réessaie dans un instant.")) { work ->
        manageWork.delete(work.id)
        _state.update { it.copy(isDeleted = true) }
        WorkChanges.changed(work.id)
    }

    /** « Pas pour moi » : l'œuvre quitte mes fils (elle reste sur le profil de l'artiste). */
    fun hide() = act { work ->
        hideFromFeed(work.id)
        changedWhileOpen = true
        _state.update { it.copy(isSetAside = true) }
    }

    /** Masquer l'artiste de mes fils ; il n'en sait rien et son profil reste ouvert. */
    fun mute() = act { work ->
        if (work.creatorHandle.isEmpty()) return@act
        muteCreator(work.creatorHandle)
        changedWhileOpen = true
        _state.update { it.copy(isSetAside = true) }
    }

    /** Le panneau se ferme : ce que j'ai écarté quitte les fils maintenant. */
    fun panelClosed() {
        val work = work ?: return
        if (!changedWhileOpen) return
        changedWhileOpen = false
        WorkChanges.changed(work.id)
    }

    /** Remixer l'œuvre : le serveur me prépare un brouillon garni de ses médias, que le studio ouvre au montage. */
    fun startRemix(center: app.diniz.core.designsystem.studio.PublicationCenter) = act(tr("Le remix n'a pas pu commencer. Réessaie dans un instant.")) { work ->
        if (_state.value.openDomains.isEmpty()) {
            runCatching { loadOpenDomains() }.onSuccess { d -> _state.update { it.copy(openDomains = d) } }
        }
        val draft = center.startRemix(work.id)
        _state.update { it.copy(remixDraft = draft, message = null) }
    }

    fun closeRemix() = _state.update { it.copy(remixDraft = null) }

    /** « Les autres peuvent la remixer » (mes œuvres) : effet immédiat, l'interrupteur revient si le serveur refuse. */
    fun setRemixOpen(open: Boolean) {
        val work = work ?: return
        val before = _state.value.remixOpen
        _state.update { it.copy(remixOpen = open, message = null) }
        viewModelScope.launch {
            try {
                manageWork.setRemixOpen(work.id, open)
                WorkChanges.changed(work.id)
            } catch (failure: DinizFailure.Rejected) {
                _state.update { it.copy(remixOpen = before, message = failure.reason) }
            } catch (_: DinizFailure) {
                _state.update { it.copy(remixOpen = before, message = tr("Le changement n'a pas abouti. Réessaie dans un instant.")) }
            }
        }
    }

    private fun act(failed: String = tr("L'action n'a pas abouti. Réessaie dans un instant."), block: suspend (Work) -> Unit) {
        val work = work ?: return
        if (_state.value.isWorking) return
        _state.update { it.copy(isWorking = true, message = null) }
        viewModelScope.launch {
            try {
                block(work)
            } catch (failure: DinizFailure.Rejected) {
                _state.update { it.copy(message = failure.reason) }
            } catch (_: DinizFailure) {
                _state.update { it.copy(message = failed) }
            } finally {
                _state.update { it.copy(isWorking = false) }
            }
        }
    }

    private fun durationOf(url: String): String? = runCatching {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(url, emptyMap())
            val ms = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() ?: return null
            val seconds = (ms / 1000).toInt()
            "%d:%02d".format(seconds / 60, seconds % 60)
        } finally {
            retriever.release()
        }
    }.getOrNull()
}

internal fun points(value: Double): String {
    val v = kotlin.math.abs(value)
    return if (v % 1.0 == 0.0) "${v.toInt()}" else "%.1f".format(v)
}

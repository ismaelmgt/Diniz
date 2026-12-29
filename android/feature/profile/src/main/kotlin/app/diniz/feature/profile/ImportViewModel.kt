package app.diniz.feature.profile

import androidx.lifecycle.ViewModel
import app.diniz.core.domain.tr
import androidx.lifecycle.viewModelScope
import app.diniz.core.domain.ArtDomain
import app.diniz.core.domain.DinizFailure
import app.diniz.core.domain.DiscardImportItem
import app.diniz.core.domain.ImportChoice
import app.diniz.core.domain.ImportInstagramArchive
import app.diniz.core.domain.ImportItem
import app.diniz.core.domain.LoadImportItems
import app.diniz.core.domain.LoadOpenDomains
import app.diniz.core.domain.PublishImportItems
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class ImportStep { INTRO, SENDING, REVIEW, DONE }

/** Titre et domaine choisis pour une publication (crayon). */
data class ImportEdit(val title: String, val domain: ArtDomain?)

data class ImportState(
    val step: ImportStep = ImportStep.INTRO,
    val items: List<ImportItem> = emptyList(),
    val selected: Set<String> = emptySet(),
    /** Domaine appliqué à la sélection. */
    val domain: ArtDomain? = null,
    val domains: List<ArtDomain> = emptyList(),
    val edits: Map<String, ImportEdit> = emptyMap(),
    val note: String? = null,
    val message: String? = null,
    val isPublishing: Boolean = false,
    val published: Int = 0,
) {
    fun title(item: ImportItem) = edits[item.id]?.title ?: item.suggestedTitle
    /** Domaine de la publication ; null : publication libre (par défaut). */
    fun domain(item: ImportItem): ArtDomain? {
        val edit = edits[item.id]
        return if (edit != null) edit.domain else domain
    }
}

/** Import des publications Instagram : archive, sélection, domaine et titre, publication. */
@HiltViewModel
class ImportViewModel @Inject constructor(
    private val importArchive: ImportInstagramArchive,
    private val loadItems: LoadImportItems,
    private val publishItems: PublishImportItems,
    private val discardItem: DiscardImportItem,
    private val loadOpenDomains: LoadOpenDomains,
) : ViewModel() {
    private val _state = MutableStateFlow(ImportState())
    val state: StateFlow<ImportState> = _state.asStateFlow()

    /** À l'ouverture : une liste d'import en cours reprend où on l'avait laissée. */
    fun start() = viewModelScope.launch {
        val domains = runCatching { loadOpenDomains() }.getOrDefault(emptyList())
        _state.update { it.copy(domains = domains, message = null) }
        val pending = runCatching { loadItems() }.getOrDefault(emptyList())
        if (pending.isNotEmpty()) show(pending)
    }

    fun send(archiveUri: String) {
        _state.update { it.copy(step = ImportStep.SENDING, message = null) }
        viewModelScope.launch {
            try {
                val summary = importArchive(archiveUri)
                val note = listOfNotNull(
                    tr("%1\$s ignorées (format non accepté)", summary.unsupported).takeIf { summary.unsupported > 0 },
                    tr("%1\$s déjà importées", summary.alreadyImported).takeIf { summary.alreadyImported > 0 },
                    tr("%1\$s à reprendre plus tard", summary.postponed).takeIf { summary.postponed > 0 },
                ).joinToString(" · ").ifEmpty { null }
                _state.update { it.copy(note = note) }
                if (summary.items.isEmpty()) {
                    val reason = summary.postponedReason
                    val message = if (summary.postponed > 0 && reason != null) {
                        reason + " " + tr("Renvoie la même archive plus tard : la suite s'ajoutera.")
                    } else {
                        tr("Aucune nouvelle publication dans cette archive.")
                    }
                    _state.update { it.copy(step = ImportStep.INTRO, message = message) }
                } else {
                    show(summary.items)
                }
            } catch (failure: DinizFailure.Rejected) {
                _state.update { it.copy(step = ImportStep.INTRO, message = failure.reason) }
            } catch (_: DinizFailure) {
                _state.update { it.copy(step = ImportStep.INTRO, message = tr("L'envoi n'a pas abouti. Vérifie ta connexion et réessaie.")) }
            }
        }
    }

    fun toggle(id: String) = _state.update { it.copy(selected = if (id in it.selected) it.selected - id else it.selected + id) }

    fun toggleAll() = _state.update {
        it.copy(selected = if (it.selected.size == it.items.size) emptySet() else it.items.map { i -> i.id }.toSet())
    }

    fun selectDomain(domain: ArtDomain?) = _state.update { it.copy(domain = domain) }

    fun edit(id: String, title: String, domain: ArtDomain?) =
        _state.update { it.copy(edits = it.edits + (id to ImportEdit(title.trim(), domain))) }

    fun publish() {
        val s = _state.value
        if (s.isPublishing) return
        val chosen = s.items.filter { it.id in s.selected }
        val choices = chosen.mapNotNull { item ->
            s.title(item).takeIf { it.isNotBlank() }?.let { ImportChoice(item.id, s.domain(item), it.take(2200)) }
        }
        if (choices.isEmpty() || choices.size != chosen.size) {
            _state.update { it.copy(message = tr("Donne un titre à chaque publication cochée.")) }
            return
        }
        _state.update { it.copy(isPublishing = true, message = null) }
        viewModelScope.launch {
            try {
                val count = publishItems(choices)
                val done = choices.map { it.itemId }.toSet()
                _state.update {
                    it.copy(
                        items = it.items.filterNot { i -> i.id in done }, selected = it.selected - done,
                        step = ImportStep.DONE, published = count, isPublishing = false,
                    )
                }
            } catch (failure: DinizFailure.Rejected) {
                _state.update { it.copy(message = failure.reason, isPublishing = false) }
            } catch (_: DinizFailure) {
                _state.update { it.copy(message = tr("La publication n'a pas abouti. Réessaie dans un instant."), isPublishing = false) }
            }
        }
    }

    /** Écarte les publications non cochées : elles ne reviendront pas à un prochain import. */
    fun discardUnselected() = viewModelScope.launch {
        val s = _state.value
        val gone = s.items.filter { it.id !in s.selected }.filter { runCatching { discardItem(it.id) }.isSuccess }.map { it.id }.toSet()
        _state.update {
            val left = it.items.filterNot { i -> i.id in gone }
            it.copy(items = left, step = if (left.isEmpty()) ImportStep.INTRO else it.step)
        }
    }

    fun continueImport() = _state.update { it.copy(step = if (it.items.isEmpty()) ImportStep.INTRO else ImportStep.REVIEW) }

    private fun show(items: List<ImportItem>) =
        _state.update { it.copy(items = items, selected = items.map { i -> i.id }.toSet(), step = ImportStep.REVIEW) }
}

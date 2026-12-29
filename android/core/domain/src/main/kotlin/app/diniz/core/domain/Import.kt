package app.diniz.core.domain

import java.time.Instant

/** Une publication tirée de l'archive Instagram, en attente : rien n'est publié sans le créateur. */
data class ImportItem(
    val id: String,
    val media: WorkMedia,
    val caption: String,
    /** Première ligne de la légende sans hashtags ; à défaut, la date d'origine. */
    val suggestedTitle: String,
    val takenAt: Instant,
)

data class ImportSummary(
    val added: Int,
    val alreadyImported: Int,
    val unsupported: Int,
    val items: List<ImportItem>,
    /** Pas encore importées : l'espace du compte ou celui des 24 h est atteint. Renvoyer l'archive plus tard les ajoute. */
    val postponed: Int = 0,
    /** Pourquoi, tel que le serveur le dit. */
    val postponedReason: String? = null,
) {
    companion object {
        /** La plus grosse archive que le serveur accepte (20 Go, comme l'espace d'un compte). */
        const val MAX_ARCHIVE_BYTES = 20_000_000_000L
    }
}

/** Ce que le créateur publie : une publication, son domaine et son titre. */
data class ImportChoice(val itemId: String, val domain: ArtDomain?, val title: String)

interface ImportRepository {
    /** [archiveUri] : le .zip choisi dans le sélecteur de fichiers (content://…). */
    suspend fun importInstagram(archiveUri: String): ImportSummary
    suspend fun pending(): List<ImportItem>
    /** Renvoie le nombre d'œuvres publiées. */
    suspend fun publish(choices: List<ImportChoice>): Int
    suspend fun discard(itemId: String)
}

class ImportInstagramArchive(private val repository: ImportRepository) {
    suspend operator fun invoke(archiveUri: String): ImportSummary = repository.importInstagram(archiveUri)
}

class LoadImportItems(private val repository: ImportRepository) {
    suspend operator fun invoke(): List<ImportItem> = repository.pending()
}

class PublishImportItems(private val repository: ImportRepository) {
    suspend operator fun invoke(choices: List<ImportChoice>): Int = repository.publish(choices)
}

class DiscardImportItem(private val repository: ImportRepository) {
    suspend operator fun invoke(itemId: String) = repository.discard(itemId)
}

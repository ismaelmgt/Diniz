package app.diniz.core.domain

/** Une collection d'enregistrements, comme une playlist (« Lumière de nuit »). Privée. */
data class SaveCollection(val id: String, val name: String, val worksCount: Int, val covers: List<String>)

/** L'onglet « Enregistrés » : la collection générale, puis les collections. */
data class SavedOverview(val total: Int, val covers: List<String>, val collections: List<SaveCollection>)

/** Où se trouve une œuvre dans mes enregistrements. */
data class SaveState(val saved: Boolean, val collectionIds: Set<String>)

/** Enregistrements privés : personne d'autre ne les voit, pas même l'auteur. */
interface SaveRepository {
    suspend fun savedIds(): List<String>
    suspend fun savedWorks(): List<Work>
    suspend fun overview(): SavedOverview
    suspend fun state(workId: String): SaveState
    suspend fun save(workId: String)
    suspend fun unsave(workId: String)
    suspend fun createCollection(name: String): SaveCollection
    suspend fun renameCollection(id: String, name: String): SaveCollection
    suspend fun deleteCollection(id: String)
    suspend fun collectionWorks(id: String): List<Work>
    suspend fun add(workId: String, collectionId: String)
    suspend fun remove(workId: String, collectionId: String)
}

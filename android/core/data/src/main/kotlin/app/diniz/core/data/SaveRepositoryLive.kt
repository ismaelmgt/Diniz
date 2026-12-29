package app.diniz.core.data

import app.diniz.core.domain.DinizFailure
import app.diniz.core.domain.tr
import app.diniz.core.domain.SaveCollection
import app.diniz.core.domain.SaveRepository
import app.diniz.core.domain.SaveState
import app.diniz.core.domain.SavedOverview
import app.diniz.core.network.BuildConfig
import app.diniz.core.network.generated.api.EnregistrementsApi
import app.diniz.core.network.generated.model.CollectionIn
import app.diniz.core.network.generated.model.CollectionOut
import javax.inject.Inject
import retrofit2.Response

class SaveRepositoryLive @Inject constructor(private val api: EnregistrementsApi) : SaveRepository {
    override suspend fun savedIds() = mapFailures { api.listSavedIds().value() }

    override suspend fun savedWorks() = mapFailures { api.listSavedWorks().value().map { it.toWork() } }

    override suspend fun overview() = mapFailures {
        val body = api.getSavedOverview().value()
        SavedOverview(body.total, body.coverUrls.mapNotNull { url(it) }, body.collections.map { it.toCollection() })
    }

    override suspend fun state(workId: String) = mapFailures {
        val body = api.getSaveState(workId).value()
        SaveState(body.saved, body.collectionIds.toSet())
    }

    override suspend fun save(workId: String) = mapFailures { api.saveWork(workId).done() }

    override suspend fun unsave(workId: String) = mapFailures { api.unsaveWork(workId).done() }

    override suspend fun createCollection(name: String) =
        mapFailures { api.createCollection(CollectionIn(name)).value(201).toCollection() }

    override suspend fun renameCollection(id: String, name: String) =
        mapFailures { api.renameCollection(id, CollectionIn(name)).value().toCollection() }

    override suspend fun deleteCollection(id: String) = mapFailures { api.deleteCollection(id).done() }

    override suspend fun collectionWorks(id: String) = mapFailures { api.listCollectionWorks(id).value().map { it.toWork() } }

    override suspend fun add(workId: String, collectionId: String) = mapFailures { api.addToCollection(collectionId, workId).done() }

    override suspend fun remove(workId: String, collectionId: String) =
        mapFailures { api.removeFromCollection(collectionId, workId).done() }

    private fun <T> Response<T>.value(success: Int = 200): T = when (code()) {
        success -> body() ?: throw DinizFailure.Unavailable
        401 -> throw DinizFailure.NotSignedIn
        403, 404 -> throw DinizFailure.Rejected(errorMessage() ?: tr("Ça n'a pas abouti."))
        else -> throw DinizFailure.Unavailable
    }

    private fun Response<Unit>.done() {
        if (code() != 204) value(204)
    }

    private fun url(path: String): String? = path.takeIf { it.isNotEmpty() }?.let { BuildConfig.API_BASE_URL.trimEnd('/') + it }

    private fun CollectionOut.toCollection() = SaveCollection(id, name, worksCount, coverUrls.mapNotNull { url(it) })
}

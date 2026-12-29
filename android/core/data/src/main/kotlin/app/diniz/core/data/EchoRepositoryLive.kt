package app.diniz.core.data

import app.diniz.core.domain.ArtDomain
import app.diniz.core.domain.tr
import app.diniz.core.domain.DinizFailure
import app.diniz.core.domain.EchoCard
import app.diniz.core.domain.EchoGalleryItem
import app.diniz.core.domain.EchoRepository
import app.diniz.core.domain.EchoStep
import app.diniz.core.domain.EchoThread
import app.diniz.core.domain.EchoThreadNode
import app.diniz.core.domain.EchoWork
import app.diniz.core.network.generated.api.EchoApi
import app.diniz.core.network.generated.api.MediasApi
import app.diniz.core.network.generated.model.EchoCardOut
import app.diniz.core.network.generated.model.EchoGalleryItemOut
import app.diniz.core.network.generated.model.EchoTreeOut
import app.diniz.core.network.generated.model.EchoWorkOut
import java.time.OffsetDateTime
import javax.inject.Inject
import retrofit2.Response

/** L'infini : les fils, une œuvre avec son portefeuille, et mes échos enregistrés. */
class EchoRepositoryLive @Inject constructor(private val api: EchoApi, private val media: MediasApi) : EchoRepository {
    override suspend fun mothers() = mapFailures { api.listEchoMothers(50).value().map { it.toEcho() } }

    override suspend fun gallery() = mapFailures { api.listEchoGallery(50).value().map { it.toGalleryItem() } }

    override suspend fun work(id: String) = mapFailures { api.getEchoWork(id).value().toEcho() }

    override suspend fun thread(id: String) = mapFailures { api.getEchoTree(id).value().toThread() }

    override suspend fun save(id: String) = mapFailures { api.saveEcho(id).done() }

    override suspend fun unsave(id: String) = mapFailures { api.unsaveEcho(id).done() }

    override suspend fun saved() = mapFailures { api.listMyEchoSaves().value().map { it.toCard() } }

    override suspend fun echoes(handle: String) = mapFailures { api.listCreatorEchoes(handle).value().map { it.toGalleryItem() } }

    private fun <T> Response<T>.value(success: Int = 200): T = when (code()) {
        success -> body() ?: throw DinizFailure.Unavailable
        401 -> throw DinizFailure.NotSignedIn
        403, 404 -> throw DinizFailure.Rejected(errorMessage() ?: tr("Ça n'a pas abouti."))
        else -> throw DinizFailure.Unavailable
    }

    private fun Response<Unit>.done() {
        if (code() != 204) value(204)
    }
}

internal fun EchoCardOut.toCard() = EchoCard(
    id = id, media = media.toWorkMedia(), domain = domain.toSalon(), creatorHandle = creator.handle,
    creatorName = creator.displayName, creatorAvatarUrl = mediaUrl(creator.avatarUrl),
)

internal fun EchoWorkOut.toEcho() = EchoWork(
    work = work.toWork(), mother = mother.firstOrNull()?.toCard(),
    replies = replies.map { it.toCard() }, isSaved = saved,
    path = path.orEmpty().map { EchoStep(it.id, it.label) },
    continueBlock = continueBlock.orEmpty(),
)

internal fun EchoTreeOut.toThread() = EchoThread(
    rootId = rootId,
    nodes = nodes.map { EchoThreadNode(it.card.toCard(), it.parentId, it.depth, it.label) },
)

internal fun EchoGalleryItemOut.toGalleryItem() = EchoGalleryItem(
    card = card.toCard(), title = title, echoes = echoes, arts = arts.map { it.toSalon() },
    under = under.map { it.toWorkMedia() }, aura = aura.toWorkAura(),
    branches = branches ?: 0, depth = depth ?: 0,
    lastAt = lastAt?.takeIf { it.isNotEmpty() }?.let { runCatching { OffsetDateTime.parse(it).toInstant() }.getOrNull() },
    following = following ?: false,
)

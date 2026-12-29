package app.diniz.core.data

import app.diniz.core.domain.DinizFailure
import app.diniz.core.domain.LiveAccess
import app.diniz.core.domain.LiveStream
import app.diniz.core.domain.Person
import app.diniz.core.domain.StreamRepository
import app.diniz.core.domain.tr
import app.diniz.core.network.BuildConfig
import app.diniz.core.network.generated.api.DirectsApi
import app.diniz.core.network.generated.model.ReplayIn
import app.diniz.core.network.generated.model.StreamAccessOut
import app.diniz.core.network.generated.model.StreamIn
import app.diniz.core.network.generated.model.StreamOut
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import retrofit2.Response
import retrofit2.Retrofit

/**
 * Les directs (routes `/v1/streams`, `/v1/me/streams`), comme `StreamRepositoryLive` sur l'iPhone. Rien de LiveKit ici :
 * des appels HTTP seulement ; l'image et le son passent par le module `:feature:live`, lié en debug seulement.
 */
class StreamRepositoryLive @Inject constructor(retrofit: Retrofit, private val http: OkHttpClient) : StreamRepository {
    private val directs = retrofit.create(DirectsApi::class.java)

    override suspend fun live(): List<LiveStream> = mapFailures {
        val response = directs.listStreams()
        when (response.code()) {
            200 -> response.body().orEmpty().map { it.toStream() }
            401 -> throw DinizFailure.NotSignedIn
            else -> throw DinizFailure.Unavailable
        }
    }

    override suspend fun start(genesisId: String?, newTitle: String?, signingKey: String): LiveAccess = mapFailures {
        val response = directs.startStream(StreamIn(genesisId = genesisId.orEmpty(), newTitle = newTitle.orEmpty(), signingKey = signingKey))
        when (response.code()) {
            201 -> response.body()?.toAccess() ?: throw DinizFailure.Unavailable
            else -> throw response.failure()
        }
    }

    override suspend fun join(streamId: String): LiveAccess = mapFailures {
        val response = directs.joinStream(streamId)
        when (response.code()) {
            200 -> response.body()?.toAccess() ?: throw DinizFailure.Unavailable
            else -> throw response.failure()
        }
    }

    override suspend fun end(streamId: String) = mapFailures {
        val response = directs.endStream(streamId)
        when (response.code()) {
            204 -> Unit
            401 -> throw DinizFailure.NotSignedIn
            else -> throw DinizFailure.Unavailable
        }
    }

    override suspend fun replay(streamId: String, mediaId: String) = mapFailures {
        val response = directs.replayStream(streamId, ReplayIn(mediaId = mediaId))
        when (response.code()) {
            201 -> Unit
            else -> throw response.failure()
        }
    }

    /** Le JPEG brut (le client généré ne sait pas envoyer d'octets) : OkHttp directement, avec le même jeton. */
    override suspend fun sendSnapshot(streamId: String, jpeg: ByteArray) = mapFailures {
        val request = Request.Builder()
            .url(BuildConfig.API_BASE_URL.trimEnd('/') + "/v1/me/streams/$streamId/snapshot") // i18n: chemin de l'API
            .put(jpeg.toRequestBody("image/jpeg".toMediaType())) // i18n: type de fichier
            .build()
        val (code, text) = withContext(Dispatchers.IO) { http.newCall(request).execute().use { it.code to (it.body?.string() ?: "") } }
        when (code) {
            204 -> Unit
            401 -> throw DinizFailure.NotSignedIn
            403, 404 -> throw DinizFailure.Rejected(
                runCatching { JSONObject(text).getString("message") }.getOrNull() ?: tr("Envoi refusé."), // i18n: champ de l'API
            )
            else -> throw DinizFailure.Unavailable
        }
    }

    /** 401 : la connexion ; 403, 404, 409, 429 : le refus du serveur, avec son message ; le reste : indisponible. */
    private fun Response<*>.failure(): DinizFailure = when (code()) {
        401 -> DinizFailure.NotSignedIn
        403, 404, 409, 429 -> errorMessage()?.let { DinizFailure.Rejected(it) } ?: DinizFailure.Unavailable
        else -> DinizFailure.Unavailable
    }

    private fun StreamOut.toStream() = LiveStream(
        id = id,
        creator = Person(creator.handle, creator.displayName, mediaUrl(creator.avatarUrl)),
        title = title,
        startedAt = runCatching { Instant.parse(startedAt) }.getOrElse { Instant.now() },
        isMine = isMine,
        snapshotUrl = mediaUrl(snapshotUrl),
        signingKey = signingKey.orEmpty(),
    )

    private fun StreamAccessOut.toAccess() = LiveAccess(stream.toStream(), url, token)
}

/** Le dépôt des directs, à part du reste (`DataModule`) : il ne sert qu'aux écrans des directs et à leurs vignettes. */
@Module
@InstallIn(SingletonComponent::class)
abstract class StreamDataModule {
    @Binds
    abstract fun streams(live: StreamRepositoryLive): StreamRepository
}

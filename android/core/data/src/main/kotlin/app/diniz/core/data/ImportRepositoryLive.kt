package app.diniz.core.data

import android.content.Context
import app.diniz.core.domain.tr
import android.net.Uri
import android.provider.OpenableColumns
import app.diniz.core.domain.DinizFailure
import app.diniz.core.domain.ImportChoice
import app.diniz.core.domain.ImportItem
import app.diniz.core.domain.ImportRepository
import app.diniz.core.domain.ImportSummary
import app.diniz.core.domain.MediaKind
import app.diniz.core.domain.WorkMedia
import app.diniz.core.network.BuildConfig
import app.diniz.core.network.generated.api.ImportApi
import app.diniz.core.network.generated.model.ArtDomain as GeneratedArtDomain
import app.diniz.core.network.generated.model.ImportItemOut
import app.diniz.core.network.generated.model.ImportPublishIn
import app.diniz.core.network.generated.model.ImportSummaryOut
import app.diniz.core.network.generated.model.MediaKind as GeneratedMediaKind
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import okio.source
import org.json.JSONObject
import retrofit2.Response

class ImportRepositoryLive @Inject constructor(
    private val api: ImportApi,
    private val http: OkHttpClient,
    private val json: Json,
    @ApplicationContext private val context: Context,
) : ImportRepository {
    override suspend fun importInstagram(archiveUri: String): ImportSummary = mapFailures {
        val uri = Uri.parse(archiveUri)
        val size = withContext(Dispatchers.IO) {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
            }
        }
        if (size != null && size > ImportSummary.MAX_ARCHIVE_BYTES) {
            throw DinizFailure.Rejected(
                tr("Archive trop lourde (plus de 20 Go). Sur Instagram, n'exporte que tes publications, en qualité moyenne, ou année par année."),
            )
        }
        // Envoi en flux depuis le fichier choisi (l'archive peut peser des centaines de Mo),
        // avec des délais longs : le serveur lit toute l'archive avant de répondre.
        val body = object : RequestBody() {
            override fun contentType() = "application/zip".toMediaType()
            override fun writeTo(sink: BufferedSink) {
                context.contentResolver.openInputStream(uri)?.source()?.use { sink.writeAll(it) }
                    ?: throw DinizFailure.Rejected(tr("Ce fichier n'est plus accessible."))
            }
        }
        val request = Request.Builder()
            .url(BuildConfig.API_BASE_URL.trimEnd('/') + "/v1/me/imports/instagram")
            .post(MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("file", "instagram.zip", body).build())
            .build()
        val slow = http.newBuilder().writeTimeout(15, TimeUnit.MINUTES).readTimeout(15, TimeUnit.MINUTES).build()
        val (code, text) = withContext(Dispatchers.IO) {
            slow.newCall(request).execute().use { it.code to (it.body?.string() ?: "") }
        }
        when (code) {
            200 -> json.decodeFromString(ImportSummaryOut.serializer(), text).let { s ->
                ImportSummary(s.added, s.alreadyImported, s.unsupported, s.items.map { it.toItem() }, s.postponed ?: 0, s.postponedReason?.takeIf { it.isNotEmpty() })
            }
            401 -> throw DinizFailure.NotSignedIn
            422 -> throw DinizFailure.Rejected(runCatching { JSONObject(text).getString("message") }.getOrNull() ?: tr("Archive illisible."))
            else -> throw DinizFailure.Unavailable
        }
    }

    override suspend fun pending(): List<ImportItem> = mapFailures {
        api.listImportItems().value().map { it.toItem() }
    }

    override suspend fun publish(choices: List<ImportChoice>): Int = mapFailures {
        val body = choices.map {
            app.diniz.core.network.generated.model.ImportChoice(
                domain = it.domain.toSalonValue(),
                itemId = it.itemId,
                title = it.title,
            )
        }
        api.publishImportItems(ImportPublishIn(body)).value().published
    }

    override suspend fun discard(itemId: String) = mapFailures {
        val response = api.discardImportItem(itemId)
        when (response.code()) {
            204 -> Unit
            401 -> throw DinizFailure.NotSignedIn
            404 -> throw DinizFailure.Rejected(response.errorMessage() ?: "Introuvable.")
            else -> throw DinizFailure.Unavailable
        }
    }

    private fun <T> Response<T>.value(): T = when (code()) {
        200 -> body() ?: throw DinizFailure.Unavailable
        401 -> throw DinizFailure.NotSignedIn
        403, 404 -> throw DinizFailure.Rejected(errorMessage() ?: tr("Publication impossible."))
        else -> throw DinizFailure.Unavailable
    }

    private fun ImportItemOut.toItem() = ImportItem(
        id = id,
        media = WorkMedia(
            kind = if (media.kind == GeneratedMediaKind.VIDEO) MediaKind.VIDEO else MediaKind.IMAGE,
            url = BuildConfig.API_BASE_URL.trimEnd('/') + media.url,
            dominantColorHex = media.dominantColor,
        ),
        caption = caption,
        suggestedTitle = suggestedTitle,
        takenAt = Instant.parse(takenAt),
    )
}

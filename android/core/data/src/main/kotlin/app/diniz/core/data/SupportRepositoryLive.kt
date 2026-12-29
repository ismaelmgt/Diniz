package app.diniz.core.data

import android.content.Context
import app.diniz.core.domain.tr
import app.diniz.core.domain.DinizFailure
import app.diniz.core.domain.LegalPage
import app.diniz.core.domain.LegalText
import app.diniz.core.domain.Report
import app.diniz.core.domain.ReportKind
import app.diniz.core.domain.ReportReason
import app.diniz.core.domain.SupportRepository
import app.diniz.core.network.BuildConfig
import app.diniz.core.network.generated.api.CompteApi
import app.diniz.core.network.generated.api.LegalApi
import app.diniz.core.network.generated.api.SignalementsApi
import app.diniz.core.network.generated.model.DeletionIn
import app.diniz.core.network.generated.model.ReportIn
import app.diniz.core.network.generated.model.ReportOut
import app.diniz.core.network.generated.model.ReportStatus
import app.diniz.core.network.generated.model.ReportKind as ApiReportKind
import app.diniz.core.network.generated.model.ReportReason as ApiReportReason
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import retrofit2.Response

class SupportRepositoryLive @Inject constructor(
    private val reports: SignalementsApi,
    private val account: CompteApi,
    private val legal: LegalApi,
    /** Client authentifié de l'app : l'archive est un zip, lu en flux vers un fichier. */
    private val http: OkHttpClient,
    @ApplicationContext private val context: Context,
) : SupportRepository {
    override suspend fun report(kind: ReportKind, target: String, reason: ReportReason, details: String): Report =
        mapFailures {
            val body = ReportIn(
                kind = ApiReportKind.entries.first { it.value == kind.value },
                reason = ApiReportReason.entries.first { it.value == reason.value },
                details = details,
                target = target,
            )
            reports.createReport(body).value(201).toReport()
        }

    override suspend fun myReports(): List<Report> = mapFailures { reports.listMyReports().value().map { it.toReport() } }

    override suspend fun downloadArchive(): String = mapFailures {
        val url = BuildConfig.API_BASE_URL.trimEnd('/') + "/v1/me/archive.zip"
        val file = File(File(context.cacheDir, "exports").apply { mkdirs() }, "diniz-archive.zip")
        withContext(Dispatchers.IO) {
            http.newCall(Request.Builder().url(url).build()).execute().use { response ->
                when (response.code) {
                    200 -> response.body?.byteStream()?.use { input -> file.outputStream().use { input.copyTo(it) } }
                        ?: throw DinizFailure.Unavailable
                    401 -> throw DinizFailure.NotSignedIn
                    else -> throw DinizFailure.Unavailable
                }
            }
        }
        file.absolutePath
    }

    override suspend fun requestDeletion(confirmHandle: String): Instant = mapFailures {
        Instant.parse(account.requestAccountDeletion(DeletionIn(handle = confirmHandle)).value().erasedAt)
    }

    override suspend fun legalText(page: LegalPage): LegalText = mapFailures {
        val out = legal.getLegalText(
            app.diniz.core.network.generated.model.LegalPage.entries.first { it.value == page.value },
        ).value()
        LegalText(page, out.title, out.markdown)
    }

    private fun <T> Response<T>.value(success: Int = 200): T = when (code()) {
        success -> body() ?: throw DinizFailure.Unavailable
        401 -> throw DinizFailure.NotSignedIn
        403, 404, 429 -> throw DinizFailure.Rejected(errorMessage() ?: tr("Refusé."))
        else -> throw DinizFailure.Unavailable
    }

    private fun ReportOut.toReport() = Report(
        id = id,
        kind = ReportKind.entries.firstOrNull { it.value == kind.value } ?: ReportKind.PROBLEM,
        targetLabel = targetLabel,
        reason = ReportReason.entries.firstOrNull { it.value == reason.value } ?: ReportReason.OTHER,
        isReviewed = status == ReportStatus.REVIEWED,
        createdAt = Instant.parse(createdAt),
    )
}

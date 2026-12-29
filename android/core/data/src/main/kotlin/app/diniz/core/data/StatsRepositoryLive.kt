package app.diniz.core.data

import android.content.Context
import app.diniz.core.domain.DinizFailure
import app.diniz.core.network.BuildConfig
import app.diniz.core.domain.Donor
import app.diniz.core.domain.MediaKind
import app.diniz.core.domain.MyStats
import app.diniz.core.domain.StatsPeriod
import app.diniz.core.domain.StatsRepository
import app.diniz.core.domain.WorkMedia
import app.diniz.core.domain.WorkStats
import app.diniz.core.network.generated.api.StatistiquesApi
import app.diniz.core.network.generated.model.MediaKind as GeneratedMediaKind
import app.diniz.core.network.generated.model.Period
import app.diniz.core.network.generated.model.WorkStatsOut
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import retrofit2.Response

class StatsRepositoryLive @Inject constructor(
    private val api: StatistiquesApi,
    /** Client authentifié de l'app : l'export est un fichier CSV, pas du JSON. */
    private val http: OkHttpClient,
    @ApplicationContext private val context: Context,
) : StatsRepository {
    override suspend fun overview(period: StatsPeriod): MyStats = mapFailures {
        api.getMyStats(period.toApi()).value().let {
            MyStats(
                followersCount = it.followersCount,
                auraReceived = it.auraReceived,
                auraNegative = it.auraNegative,
                trendPercent = it.trendPct.takeIf { _ -> it.hasTrend },
                donorsCount = it.donorsCount,
                views = it.views,
                completionRate = it.completionRate,
                auraGiven = it.auraGiven,
                creatorsSupported = it.creatorsSupported,
            )
        }
    }

    override suspend fun donors(period: StatsPeriod): List<Donor> = mapFailures {
        api.listMyDonors(period.toApi()).value().map {
            Donor(
                it.giver.handle, it.giver.displayName, it.aura, it.giftsCount, it.isClose, Instant.parse(it.lastGivenAt),
                mediaUrl(it.giver.avatarUrl),
            )
        }
    }

    override suspend fun works(period: StatsPeriod): List<WorkStats> = mapFailures {
        api.listMyWorkStats(period.toApi()).value().map { it.toWorkStats() }
    }

    override suspend fun work(id: String, period: StatsPeriod): WorkStats = mapFailures {
        api.getMyWorkStats(id, period.toApi()).value().toWorkStats()
    }

    override suspend fun exportCsv(period: StatsPeriod): String = mapFailures {
        val url = BuildConfig.API_BASE_URL.trimEnd('/') + "/v1/me/stats/export.csv?period=" + period.toApi().value
        val bytes = withContext(Dispatchers.IO) {
            http.newCall(Request.Builder().url(url).build()).execute().use { response ->
                when (response.code) {
                    200 -> response.body?.bytes() ?: throw DinizFailure.Unavailable
                    401 -> throw DinizFailure.NotSignedIn
                    else -> throw DinizFailure.Unavailable
                }
            }
        }
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        File(dir, "diniz-statistiques.csv").apply { writeBytes(bytes) }.absolutePath
    }

    private fun <T> Response<T>.value(): T = when (code()) {
        200 -> body() ?: throw DinizFailure.Unavailable
        401 -> throw DinizFailure.NotSignedIn
        404 -> throw DinizFailure.Rejected(errorMessage() ?: "Introuvable.")
        else -> throw DinizFailure.Unavailable
    }

    private fun StatsPeriod.toApi() = when (this) {
        StatsPeriod.WEEK -> Period._7D
        StatsPeriod.MONTH -> Period._30D
        StatsPeriod.ALL -> Period.ALL
    }

    private fun WorkStatsOut.toWorkStats() = WorkStats(
        id = content.id,
        title = content.title,
        domain = content.domain.toSalon(),
        media = WorkMedia(
            kind = if (content.media.kind == GeneratedMediaKind.VIDEO) MediaKind.VIDEO else MediaKind.IMAGE,
            url = BuildConfig.API_BASE_URL.trimEnd('/') + content.media.url,
            dominantColorHex = content.media.dominantColor,
        ),
        publishedAt = Instant.parse(content.createdAt),
        auraPositive = auraPositive,
        auraNegative = auraNegative,
        trendTodayPercent = trendTodayPct.takeIf { hasTrend },
        donorsCount = donorsCount,
        views = views,
        completionRate = completionRate,
        fromFeed = sources.feed,
        fromSalon = sources.salon,
        fromProfile = sources.profile,
    )
}

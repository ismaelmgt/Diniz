package app.diniz.core.domain

import java.time.Instant

/** Période des statistiques. */
enum class StatsPeriod(val label: String) { WEEK("7 j"), MONTH("30 j"), ALL(tr("Tout")) }

/** Mes statistiques, visibles par moi seul. L'aura compte les points pondérés, comme sur les œuvres. */
data class MyStats(
    val followersCount: Int,
    val auraReceived: Double,
    val auraNegative: Double,
    /** Nul pour « Tout » : pas de période précédente à comparer. */
    val trendPercent: Double?,
    val donorsCount: Int,
    val views: Int,
    val completionRate: Double,
    val auraGiven: Double,
    val creatorsSupported: Int,
)

/** Ce qu'une personne m'a donné sur la période (les dons sont publics). */
data class Donor(
    val handle: String,
    val displayName: String,
    val aura: Double,
    val giftsCount: Int,
    val isClose: Boolean,
    val lastGivenAt: Instant,
    /** Photo de profil ; null : les initiales. */
    val avatarUrl: String? = null,
)

/** Métriques d'une de mes œuvres, visibles par moi seul. Parts des vues de 0 à 1. */
data class WorkStats(
    val id: String,
    val title: String,
    /** Domaine de l'œuvre ; null : publication libre. */
    val domain: ArtDomain?,
    val media: WorkMedia,
    val publishedAt: Instant,
    val auraPositive: Double,
    val auraNegative: Double,
    /** Nul s'il n'y avait aucune aura avant aujourd'hui. */
    val trendTodayPercent: Double?,
    val donorsCount: Int,
    val views: Int,
    val completionRate: Double,
    val fromFeed: Double,
    val fromSalon: Double,
    val fromProfile: Double,
)

interface StatsRepository {
    suspend fun overview(period: StatsPeriod): MyStats
    suspend fun donors(period: StatsPeriod): List<Donor>
    suspend fun works(period: StatsPeriod): List<WorkStats>
    suspend fun work(id: String, period: StatsPeriod): WorkStats
    /** Fichier CSV (séparateur « ; », pour Excel, Numbers ou Sheets) ; renvoie son chemin. */
    suspend fun exportCsv(period: StatsPeriod): String
}

class LoadMyStats(private val repository: StatsRepository) {
    suspend operator fun invoke(period: StatsPeriod): MyStats = repository.overview(period)
}

class LoadMyDonors(private val repository: StatsRepository) {
    suspend operator fun invoke(period: StatsPeriod): List<Donor> = repository.donors(period)
}

class LoadMyWorkStats(private val repository: StatsRepository) {
    suspend operator fun invoke(period: StatsPeriod): List<WorkStats> = repository.works(period)
    suspend operator fun invoke(workId: String, period: StatsPeriod): WorkStats = repository.work(workId, period)
}

class ExportMyStats(private val repository: StatsRepository) {
    suspend operator fun invoke(period: StatsPeriod): String = repository.exportCsv(period)
}

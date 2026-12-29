package app.diniz.core.domain

import java.time.Duration
import java.time.Instant

/** Où une œuvre a été vue (journal des visionnages, futur entraînement de la recommandation). */
enum class ViewSurface { FEED_RECENT, FEED_FOR_YOU, FEED_FOLLOWING, SALON_LIBRARY, BATTLE, CALL, PROFILE }

/** Une œuvre affichée : surface, rang, temps passé, part regardée. */
data class WorkView(
    val workId: String,
    val surface: ViewSurface,
    val position: Int,
    val dwellMillis: Long,
    val watchedRatio: Double,
    val seenAt: Instant,
)

/** Mesure le temps passé sur l'œuvre à l'écran. À chaque changement d'œuvre, rend le visionnage terminé. */
class WorkViewTracker(private val surface: ViewSurface) {
    private var current: Triple<String, Int, Instant>? = null

    fun show(id: String?, position: Int, now: Instant = Instant.now(), watched: (String) -> Double): WorkView? {
        if (id == current?.first) return null
        val finished = current?.let { (workId, pos, since) ->
            WorkView(
                workId = workId,
                surface = surface,
                position = pos,
                dwellMillis = Duration.between(since, now).toMillis().coerceAtLeast(0),
                watchedRatio = watched(workId).coerceIn(0.0, 1.0),
                seenAt = since,
            )
        }
        current = id?.let { Triple(it, position, now) }
        return finished
    }
}

interface SignalRepository {
    /** Met le visionnage en file ; l'envoi se fait par lots. */
    suspend fun record(view: WorkView)

    /** Envoie ce qui attend (passage en arrière-plan). */
    suspend fun flush()
}

/** Journal des visionnages : il n'influence rien pour l'instant, il prépare l'entraînement de la recommandation. */
class RecordWorkView(private val repository: SignalRepository) {
    suspend operator fun invoke(view: WorkView) = repository.record(view)
}

class FlushWorkViews(private val repository: SignalRepository) {
    suspend operator fun invoke() = repository.flush()
}

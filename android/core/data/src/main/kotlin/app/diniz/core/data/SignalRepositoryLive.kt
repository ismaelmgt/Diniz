package app.diniz.core.data

import app.diniz.core.domain.SignalRepository
import app.diniz.core.domain.WorkView
import app.diniz.core.network.generated.api.SignauxApi
import app.diniz.core.network.generated.model.SignalBatchIn
import app.diniz.core.network.generated.model.Surface
import app.diniz.core.network.generated.model.WorkViewIn
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * File d'attente des visionnages, envoyée par lots de 20 (ou au passage en arrière-plan).
 * Un envoi raté est abandonné : ces données ne doivent jamais gêner l'usage de l'app.
 */
@Singleton
class SignalRepositoryLive @Inject constructor(private val api: SignauxApi) : SignalRepository {
    private val lock = Mutex()
    private val pending = mutableListOf<WorkView>()

    override suspend fun record(view: WorkView) {
        val full = lock.withLock {
            pending += view
            pending.size >= BATCH
        }
        if (full) flush()
    }

    override suspend fun flush() {
        val views = lock.withLock { pending.toList().also { pending.clear() } }
        if (views.isEmpty()) return
        val body = SignalBatchIn(
            views = views.map { v ->
                WorkViewIn(
                    contentId = v.workId,
                    dwellMs = v.dwellMillis.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                    position = v.position,
                    seenAt = v.seenAt.toString(),
                    surface = Surface.entries.first { it.name == v.surface.name },
                    watchedRatio = v.watchedRatio,
                )
            },
        )
        runCatching { api.recordViews(body) }
    }

    private companion object {
        const val BATCH = 20
    }
}

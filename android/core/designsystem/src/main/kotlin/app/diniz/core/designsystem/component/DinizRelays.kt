package app.diniz.core.designsystem.component

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import app.diniz.core.domain.DinizFailure
import app.diniz.core.domain.RelayRepository
import app.diniz.core.domain.tr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Mes relais : l'état « relayée » de chaque œuvre. Fourni une fois par l'app ; le bouton Relais de chaque page
 * d'œuvre s'en sert. Relayer agit au premier toucher, et se reprend de même.
 */
class DinizRelayCenter(private val repository: RelayRepository, private val scope: CoroutineScope) {
    var relayedIds by mutableStateOf(emptySet<String>())
        private set
    var message by mutableStateOf<String?>(null)
        private set

    fun load() = scope.launch { runCatching { repository.relayedIds() }.onSuccess { relayedIds = it.toSet() } }

    fun isRelayed(workId: String) = workId in relayedIds

    /** Relayer, ou ne plus relayer : l'état change tout de suite et revient si le serveur refuse. */
    fun toggle(workId: String) = scope.launch {
        val wasRelayed = workId in relayedIds
        relayedIds = if (wasRelayed) relayedIds - workId else relayedIds + workId
        try {
            if (wasRelayed) repository.unrelay(workId) else repository.relay(workId)
            message = null
        } catch (failure: DinizFailure) {
            relayedIds = if (wasRelayed) relayedIds + workId else relayedIds - workId
            message = (failure as? DinizFailure.Rejected)?.reason ?: tr("Ça n'a pas abouti. Réessaie dans un instant.")
        }
    }

    fun clearMessage() {
        message = null
    }
}

val LocalRelays = staticCompositionLocalOf<DinizRelayCenter?> { null }

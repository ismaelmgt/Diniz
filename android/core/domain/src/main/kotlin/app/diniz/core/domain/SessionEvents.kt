package app.diniz.core.domain

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * La session de ce téléphone n'existe plus côté serveur (compte supprimé ailleurs, base remise à zéro, déconnexion à
 * distance, inactivité) : le réseau le signale, la session de l'app déconnecte et revient à l'accueil.
 */
object SessionEvents {
    private val lost = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Chaque refus du jeton par le serveur ; plusieurs d'un coup se fondent en une seule déconnexion. */
    val sessionLost: SharedFlow<Unit> = lost.asSharedFlow()

    fun signalSessionLost() {
        lost.tryEmit(Unit)
    }
}

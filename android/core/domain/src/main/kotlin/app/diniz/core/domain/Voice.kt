package app.diniz.core.domain

import kotlinx.coroutines.flow.StateFlow

/** Une personne au bout du fil. */
data class VoicePerson(val handle: String, val displayName: String, val avatarUrl: String?)

/** Où en est un appel audio à deux. */
enum class VoicePhase {
    /** J'appelle : « Sonnerie… » chez l'autre. */
    CALLING,

    /** On m'appelle : décrocher ou refuser. */
    RINGING,

    /** Décroché : les deux téléphones se trouvent. */
    CONNECTING,

    /** On se parle. */
    ACTIVE,

    /** Fini : l'écran le dit un instant, puis se ferme. */
    ENDED,
}

/** Pourquoi un appel s'est arrêté. */
enum class VoiceEnd {
    /** L'un ou l'autre a raccroché. */
    ENDED,
    DECLINED,
    MISSED,
    BUSY,
    CANCELED,

    /** La connexion entre les téléphones n'a pas tenu. */
    LOST,

    /** Le serveur a refusé l'appel ([VoiceCall.failure] dit pourquoi), ou il était injoignable. */
    FAILED,
}

/**
 * L'appel en cours (un seul à la fois). [connectedAt] : le moment où l'on a commencé à se parler
 * (horloge du téléphone depuis son démarrage, en ms), pour la durée affichée ; [securityCode] : « 482 913 », le même
 * chez les deux, dès que la clé est convenue.
 */
data class VoiceCall(
    val id: String?,
    val peer: VoicePerson,
    val incoming: Boolean,
    val phase: VoicePhase,
    val connectedAt: Long? = null,
    val muted: Boolean = false,
    val speaker: Boolean = false,
    val securityCode: String? = null,
    val end: VoiceEnd? = null,
    val failure: String? = null,
)

/** Les appels audio, pour les écrans : l'appel en cours et ce qu'on peut y faire. */
interface VoiceCalls {
    val current: StateFlow<VoiceCall?>

    /** Appeler quelqu'un ; sans effet si un appel est déjà en cours. */
    fun call(peer: VoicePerson)

    /** Décrocher l'appel qui sonne. */
    fun answer()

    /** Refuser l'appel qui sonne. */
    fun decline()

    /** Raccrocher (ou annuler un appel qui sonne encore chez l'autre). */
    fun hangUp()

    fun setMuted(muted: Boolean)

    fun setSpeaker(on: Boolean)
}

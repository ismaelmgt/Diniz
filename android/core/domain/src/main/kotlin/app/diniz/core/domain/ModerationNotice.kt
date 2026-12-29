package app.diniz.core.domain

import java.time.Instant

/**
 * Une décision de modération qui me concerne, telle que je peux la lire : en entier si j'en suis l'auteur (la règle,
 * la motivation, le recours possible), seulement la suite donnée si je l'avais signalée. Jamais qui a modéré.
 */
data class ModerationNotice(
    val id: String,
    /** Vrai : la décision touche ce que j'ai publié (ou mon compte) ; faux : je l'avais signalé. */
    val isAuthor: Boolean,
    val target: Target,
    val targetLabel: String,
    val action: Action,
    val rule: String,
    val statement: String,
    /** Durée d'une suspension, en jours. */
    val days: Int?,
    /** Prise par l'examen automatique : une personne examine le recours. */
    val isAutomated: Boolean,
    val createdAt: Instant,
    /** Date limite pour contester ; null s'il n'y a rien à contester. */
    val appealUntil: Instant?,
    val appeal: Appeal?,
) {
    enum class Action { WARN, MASK, REMOVE, SUSPEND, RESTORE, BLUR, DISMISS }

    enum class Target { WORK, ACCOUNT, SOUND, MESSAGE }

    /** Mon recours : ma demande, puis l'issue motivée. */
    data class Appeal(
        val statement: String,
        val createdAt: Instant,
        /** null tant que le recours est en examen. */
        val outcome: Outcome?,
        val response: String,
    ) {
        enum class Outcome { UPHELD, OVERTURNED }
    }

    /** On peut contester tant que le délai court et qu'aucun recours n'a été fait. */
    val canAppeal: Boolean
        get() = isAuthor && appeal == null && appealUntil != null && appealUntil > Instant.now()

    companion object {
        /** Comme le serveur : une phrase au moins. */
        const val MIN_APPEAL_LENGTH = 20
    }
}

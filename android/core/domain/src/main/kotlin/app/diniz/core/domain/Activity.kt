package app.diniz.core.domain

import java.time.Instant

/** Une ligne d'activité. Jamais de relance pour faire revenir, ni d'alerte sur les abonnés gagnés. */
data class ActivityItem(
    val id: String,
    val kind: Kind,
    /** Compte le plus récent à l'origine ; vide s'il n'y en a pas. */
    val actorName: String,
    val othersCount: Int,
    val title: String,
    val points: Double,
    val rank: Int,
    val createdAt: Instant,
    val isUnread: Boolean,
    /** Photo du compte à l'origine ; null : les initiales. */
    val actorAvatarUrl: String? = null,
    /** Identifiant de ce compte, pour ouvrir sa page ; vide s'il n'y en a pas. */
    val actorHandle: String = "",
    /** Ce que la ligne désigne ; pour une connexion, « recovery » si elle vient d'un code de secours. */
    val ref: String = "",
) {
    enum class Kind {
        AURA_RECEIVED, AURA_NEGATIVE, CHALLENGE,
        /** Un duel commence avec moi (titre : son thème). */
        DUEL_STARTED,
        /** L'autre se retire d'un duel ; [rank] 1 : je gagne par forfait. */
        DUEL_WITHDRAWN,
        BATTLE_RESULT, FOLLOW_REQUEST, NEW_WORK,
        /** Une connexion à mon compte depuis un appareil (titre : son nom). */
        NEW_LOGIN,
        /** Une décision de modération touche ce que j'ai publié ou mon compte (titre : l'œuvre ; [ref] : la décision). */
        MODERATION_DECISION,
        /** Ce que j'avais signalé a été examiné (titre : l'œuvre ; [ref] : la décision). */
        REPORT_OUTCOME,
        /** Mon recours a été examiné (titre : l'œuvre ; [ref] : la décision). */
        APPEAL_OUTCOME,
    }
}

/** Types de notifications activés. */
data class NotificationSettings(
    val auraReceived: Boolean,
    val auraNegative: Boolean,
    val challenge: Boolean,
    val results: Boolean,
    val newCall: Boolean,
    val followRequest: Boolean,
    val newWork: Boolean,
    /**
     * Le résumé de la semaine par e-mail, le dimanche (adresse vérifiée). Toujours renvoyé avec le reste : le serveur
     * reprendrait sinon son défaut (éteint), et un réglage touché ici effacerait le choix fait sur l'iPhone.
     */
    val weeklyMail: Boolean,
)

interface NotificationRepository {
    suspend fun activity(): List<ActivityItem>
    suspend fun hasUnread(): Boolean
    suspend fun markRead()
    /** Effacer une ligne de mon activité ; déjà partie, rien ne se passe. */
    suspend fun remove(id: String)
    suspend fun settings(): NotificationSettings
    suspend fun update(settings: NotificationSettings): NotificationSettings
    /** Une décision de modération qui me concerne ([ActivityItem.ref] d'une ligne de modération). */
    suspend fun moderationNotice(id: String): ModerationNotice
    /** Contester une décision ; un refus du serveur (déjà contestée, délai passé…) : [DinizFailure.Rejected]. */
    suspend fun appeal(decisionId: String, statement: String)
}

class LoadActivity(private val repository: NotificationRepository) {
    suspend operator fun invoke(): List<ActivityItem> = repository.activity()
    suspend fun hasUnread(): Boolean = repository.hasUnread()
    suspend fun markRead() = repository.markRead()
    suspend fun remove(id: String) = repository.remove(id)
    suspend fun moderationNotice(id: String): ModerationNotice = repository.moderationNotice(id)
    suspend fun appeal(decisionId: String, statement: String) = repository.appeal(decisionId, statement)
}

class ManageNotificationSettings(private val repository: NotificationRepository) {
    suspend fun load(): NotificationSettings = repository.settings()
    suspend fun save(settings: NotificationSettings): NotificationSettings = repository.update(settings)
}

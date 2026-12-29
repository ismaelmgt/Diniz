package app.diniz.core.data

import app.diniz.core.domain.ActivityItem
import app.diniz.core.domain.DinizFailure
import app.diniz.core.domain.ModerationNotice
import app.diniz.core.domain.NotificationRepository
import app.diniz.core.domain.NotificationSettings
import app.diniz.core.domain.tr
import app.diniz.core.network.generated.api.ModerationApi
import app.diniz.core.network.generated.api.NotificationsApi
import app.diniz.core.network.generated.model.AppealIn
import app.diniz.core.network.generated.model.NoticeRole
import app.diniz.core.network.generated.model.NotificationSettingsIO
import java.time.Instant
import java.time.OffsetDateTime
import javax.inject.Inject
import retrofit2.Response

class NotificationRepositoryLive @Inject constructor(
    private val api: NotificationsApi,
    private val moderation: ModerationApi,
) : NotificationRepository {
    override suspend fun activity(): List<ActivityItem> = mapFailures {
        api.listNotifications().value().mapNotNull {
            // Un type que cette version ne connaît pas encore est ignoré, sans casser toute l'activité.
            val kind = ActivityItem.Kind.entries.firstOrNull { k -> k.name == it.kind.name } ?: return@mapNotNull null
            ActivityItem(
                id = it.id,
                kind = kind,
                actorName = it.actorName,
                othersCount = it.othersCount,
                title = it.title,
                points = it.points,
                rank = it.rank,
                createdAt = Instant.parse(it.createdAt),
                ref = it.refId,
                isUnread = it.unread,
                actorAvatarUrl = mediaUrl(it.actorAvatarUrl),
                actorHandle = it.actorHandle,
            )
        }
    }

    override suspend fun hasUnread(): Boolean = mapFailures { api.getNotificationStatus().value().hasUnread }

    override suspend fun markRead() = mapFailures {
        when (api.markNotificationsRead().code()) {
            204 -> Unit
            401 -> throw DinizFailure.NotSignedIn
            else -> throw DinizFailure.Unavailable
        }
    }

    override suspend fun remove(id: String) = mapFailures {
        when (api.removeNotification(id).code()) {
            204 -> Unit
            401 -> throw DinizFailure.NotSignedIn
            else -> throw DinizFailure.Unavailable
        }
    }

    override suspend fun settings(): NotificationSettings = mapFailures { api.getNotificationSettings().value().toDomain() }

    override suspend fun update(settings: NotificationSettings): NotificationSettings = mapFailures {
        val body = with(settings) {
            NotificationSettingsIO(
                auraNegative = auraNegative, auraReceived = auraReceived,
                challenge = challenge, followRequest = followRequest, newCall = newCall, newWork = newWork, results = results,
                weeklyMail = weeklyMail,
            )
        }
        api.updateNotificationSettings(body).value().toDomain()
    }

    override suspend fun moderationNotice(id: String): ModerationNotice = mapFailures {
        val response = moderation.getModerationNotice(id)
        when (response.code()) {
            200 -> {
                val n = response.body() ?: throw DinizFailure.Unavailable
                ModerationNotice(
                    id = n.decisionId,
                    isAuthor = n.role == NoticeRole.AUTHOR,
                    target = ModerationNotice.Target.entries.firstOrNull { it.name == n.targetKind.name } ?: ModerationNotice.Target.WORK,
                    targetLabel = n.targetLabel,
                    action = ModerationNotice.Action.entries.firstOrNull { it.name == n.action.name } ?: ModerationNotice.Action.WARN,
                    rule = n.rule,
                    statement = n.statement,
                    days = n.days?.takeIf { it > 0 },
                    isAutomated = n.automated,
                    createdAt = instant(n.createdAt) ?: throw DinizFailure.Unavailable,
                    // La date limite ne compte que si l'auteur peut contester maintenant.
                    appealUntil = if (n.contestable == true) instant(n.appealUntil) else null,
                    appeal = n.appeals?.firstOrNull()?.let { a ->
                        ModerationNotice.Appeal(
                            statement = a.statement,
                            createdAt = instant(a.createdAt) ?: throw DinizFailure.Unavailable,
                            outcome = ModerationNotice.Appeal.Outcome.entries.firstOrNull { it.name.equals(a.status, ignoreCase = true) },
                            response = a.response,
                        )
                    },
                )
            }
            404 -> throw DinizFailure.Rejected(response.errorMessage() ?: tr("Impossible de charger cette décision"))
            401 -> throw DinizFailure.NotSignedIn
            else -> throw DinizFailure.Unavailable
        }
    }

    override suspend fun appeal(decisionId: String, statement: String) = mapFailures {
        val response = moderation.appealModerationDecision(decisionId, AppealIn(statement = statement))
        when (response.code()) {
            201 -> Unit
            403, 404 -> throw DinizFailure.Rejected(
                response.errorMessage() ?: tr("Le recours n'a pas pu être envoyé. Réessaie dans un instant."),
            )
            401 -> throw DinizFailure.NotSignedIn
            else -> throw DinizFailure.Unavailable
        }
    }

    private fun instant(text: String): Instant? =
        runCatching { OffsetDateTime.parse(text).toInstant() }.getOrNull() ?: runCatching { Instant.parse(text) }.getOrNull()

    private fun NotificationSettingsIO.toDomain() =
        NotificationSettings(auraReceived, auraNegative, challenge, results, newCall, followRequest, newWork, weeklyMail = weeklyMail ?: false)

    private fun <T> Response<T>.value(): T = when (code()) {
        200 -> body() ?: throw DinizFailure.Unavailable
        401 -> throw DinizFailure.NotSignedIn
        else -> throw DinizFailure.Unavailable
    }
}

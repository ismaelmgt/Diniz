package app.diniz.core.data

import app.diniz.core.domain.BlockedAccount
import app.diniz.core.domain.tr
import app.diniz.core.domain.DinizFailure
import app.diniz.core.domain.FollowRepository
import app.diniz.core.domain.FollowRequest
import app.diniz.core.domain.FollowedAccount
import app.diniz.core.domain.Follower
import app.diniz.core.domain.FollowStatus
import app.diniz.core.domain.MutedAccount
import app.diniz.core.network.generated.api.AbonnementsApi
import app.diniz.core.network.generated.model.FollowOut
import app.diniz.core.network.generated.model.PrivacyIn
import java.time.Instant
import javax.inject.Inject
import retrofit2.Response

class FollowRepositoryLive @Inject constructor(private val api: AbonnementsApi) : FollowRepository {
    override suspend fun follow(handle: String): FollowStatus = mapFailures { api.followCreator(handle).value() }

    override suspend fun unfollow(handle: String): FollowStatus = mapFailures { api.unfollowCreator(handle).value() }

    override suspend fun followRequests(): List<FollowRequest> = mapFailures {
        val response = api.listFollowRequests()
        when (response.code()) {
            200 -> response.body()?.map {
                FollowRequest(it.requester.handle, it.requester.displayName, Instant.parse(it.requestedAt), mediaUrl(it.requester.avatarUrl))
            } ?: throw DinizFailure.Unavailable
            401 -> throw DinizFailure.NotSignedIn
            else -> throw DinizFailure.Unavailable
        }
    }

    override suspend fun answerRequest(handle: String, accept: Boolean) = mapFailures {
        val response = if (accept) api.acceptFollowRequest(handle) else api.declineFollowRequest(handle)
        response.noContent(tr("Demande introuvable."))
    }

    override suspend fun setPrivate(isPrivate: Boolean) = mapFailures {
        api.setPrivacy(PrivacyIn(isPrivate = isPrivate)).noContent(tr("Réglage impossible."))
    }

    override suspend fun block(handle: String) = mapFailures { api.blockCreator(handle).noContent(tr("Ce compte n'existe pas.")) }

    override suspend fun unblock(handle: String) = mapFailures { api.unblockCreator(handle).noContent(tr("Ce compte n'existe pas.")) }

    override suspend fun mute(handle: String) = mapFailures { api.muteCreator(handle).noContent(tr("Ce compte n'existe pas.")) }

    override suspend fun unmute(handle: String) = mapFailures { api.unmuteCreator(handle).noContent(tr("Ce compte n'existe pas.")) }

    override suspend fun muted(): List<MutedAccount> = mapFailures {
        val response = api.listMuted()
        when (response.code()) {
            200 -> response.body()?.map { MutedAccount(it.account.handle, it.account.displayName, Instant.parse(it.mutedAt)) }
                ?: throw DinizFailure.Unavailable
            401 -> throw DinizFailure.NotSignedIn
            else -> throw DinizFailure.Unavailable
        }
    }

    override suspend fun following(): List<FollowedAccount> = mapFailures {
        val response = api.listFollowing()
        when (response.code()) {
            200 -> response.body()?.map {
                FollowedAccount(it.account.handle, it.account.displayName, mediaUrl(it.account.avatarUrl), Instant.parse(it.since))
            } ?: throw DinizFailure.Unavailable
            401 -> throw DinizFailure.NotSignedIn
            else -> throw DinizFailure.Unavailable
        }
    }

    override suspend fun followers(): List<Follower> = mapFailures {
        val response = api.listFollowers()
        when (response.code()) {
            200 -> response.body()?.map {
                Follower(it.account.handle, it.account.displayName, mediaUrl(it.account.avatarUrl), Instant.parse(it.since))
            } ?: throw DinizFailure.Unavailable
            401 -> throw DinizFailure.NotSignedIn
            else -> throw DinizFailure.Unavailable
        }
    }

    override suspend fun removeFollower(handle: String) = mapFailures {
        api.removeFollower(handle).noContent(tr("Ce compte n'existe pas."))
    }

    override suspend fun blocked(): List<BlockedAccount> = mapFailures {
        val response = api.listBlocked()
        when (response.code()) {
            200 -> response.body()?.map { BlockedAccount(it.account.handle, it.account.displayName, Instant.parse(it.blockedAt)) }
                ?: throw DinizFailure.Unavailable
            401 -> throw DinizFailure.NotSignedIn
            else -> throw DinizFailure.Unavailable
        }
    }

    private fun Response<Unit>.noContent(fallback: String) {
        when (code()) {
            204 -> Unit
            401 -> throw DinizFailure.NotSignedIn
            403, 404, 429 -> throw DinizFailure.Rejected(errorMessage() ?: fallback)
            else -> throw DinizFailure.Unavailable
        }
    }

    private fun Response<FollowOut>.value(): FollowStatus = when (code()) {
        200 -> body()?.let {
            when {
                it.following -> FollowStatus.FOLLOWING
                it.requested -> FollowStatus.REQUESTED
                else -> FollowStatus.NONE
            }
        } ?: throw DinizFailure.Unavailable
        401 -> throw DinizFailure.NotSignedIn
        403, 404, 429 -> throw DinizFailure.Rejected(errorMessage() ?: tr("Abonnement impossible."))
        else -> throw DinizFailure.Unavailable
    }
}

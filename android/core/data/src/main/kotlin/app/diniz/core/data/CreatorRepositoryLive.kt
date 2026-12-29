package app.diniz.core.data

import app.diniz.core.domain.CreatorProfile
import app.diniz.core.domain.tr
import app.diniz.core.domain.CreatorRepository
import app.diniz.core.domain.DinizFailure
import app.diniz.core.domain.PalmaresItem
import app.diniz.core.domain.Person
import app.diniz.core.network.generated.api.ProfilsApi
import app.diniz.core.network.generated.model.PalmaresKind
import java.time.Instant
import javax.inject.Inject

class CreatorRepositoryLive @Inject constructor(private val api: ProfilsApi) : CreatorRepository {
    override suspend fun profile(handle: String): CreatorProfile = mapFailures {
        val response = api.getCreatorProfile(handle)
        when (response.code()) {
            200 -> response.body()?.let { p ->
                CreatorProfile(
                    handle = p.creator.handle,
                    displayName = p.creator.displayName,
                    isFollowing = p.isFollowing,
                    isMe = p.isMe,
                    isPrivate = p.isPrivate,
                    isLocked = p.isLocked,
                    isRequested = p.isRequested,
                    isBlocked = p.isBlocked,
                    auras = p.auras.map { it.toDomainAura() },
                    works = p.works.map { it.toWork() },
                    palmares = p.palmares.map {
                        PalmaresItem(
                            kind = if (it.kind == PalmaresKind.BATTLE) PalmaresItem.Kind.BATTLE else PalmaresItem.Kind.CALL,
                            eventId = it.eventId,
                            theme = it.theme,
                            domain = it.domain.toDomain(),
                            rank = it.rank,
                            entriesCount = it.entriesCount,
                            endedAt = Instant.parse(it.endedAt),
                        )
                    },
                    avatarUrl = mediaUrl(p.creator.avatarUrl),
                    bio = p.bio.orEmpty(),
                    pronouns = p.pronouns.orEmpty(),
                    links = p.links.orEmpty(),
                    pinned = p.pinned.orEmpty(),
                    pinnedThreads = p.pinnedThreads.orEmpty(),
                )
            } ?: throw DinizFailure.Unavailable
            404 -> throw DinizFailure.Rejected(response.errorMessage() ?: tr("Ce profil n'existe pas."))
            else -> throw DinizFailure.Unavailable
        }
    }

    override suspend fun search(query: String): List<Person> = mapFailures {
        val response = api.searchCreators(query)
        when (response.code()) {
            200 -> response.body()?.map { Person(it.handle, it.displayName, mediaUrl(it.avatarUrl)) } ?: throw DinizFailure.Unavailable
            401 -> throw DinizFailure.NotSignedIn
            else -> throw DinizFailure.Unavailable
        }
    }
}

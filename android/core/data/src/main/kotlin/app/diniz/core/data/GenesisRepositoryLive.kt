package app.diniz.core.data

import app.diniz.core.domain.DinizFailure
import app.diniz.core.domain.GenesisFragment
import app.diniz.core.domain.GenesisMediaFile
import app.diniz.core.domain.GenesisRailEntry
import app.diniz.core.domain.GenesisRepository
import app.diniz.core.domain.GenesisSummary
import app.diniz.core.domain.LiveStreamEntry
import app.diniz.core.domain.LiveStreamsRepository
import app.diniz.core.domain.MediaUpload
import app.diniz.core.domain.Person
import app.diniz.core.domain.StorySound
import app.diniz.core.domain.StorySoundChoice
import app.diniz.core.domain.WorkGenesis
import app.diniz.core.domain.tr
import app.diniz.core.network.generated.api.DirectsApi
import app.diniz.core.network.generated.api.GenseApi
import app.diniz.core.network.generated.api.MediasApi
import app.diniz.core.network.generated.model.AttachIn
import app.diniz.core.network.generated.model.FragmentIn
import app.diniz.core.network.generated.model.FragmentOut
import app.diniz.core.network.generated.model.GenesisIn
import app.diniz.core.network.generated.model.GenesisOut
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.time.Instant
import retrofit2.Retrofit

/** Les stories (la Genèse) : les mêmes routes que l'iPhone (GenesisRepositoryLive.swift). */
class GenesisRepositoryLive(private val api: GenseApi, private val medias: MediasApi) : GenesisRepository {
    override suspend fun mine(): List<GenesisSummary> = mapFailures {
        val response = api.listMyGeneses()
        when (response.code()) {
            200 -> response.body().orEmpty().map { it.toSummary() }
            401 -> throw DinizFailure.NotSignedIn
            else -> throw DinizFailure.Unavailable
        }
    }

    override suspend fun create(title: String): GenesisSummary = mapFailures {
        val response = api.createGenesis(GenesisIn(title))
        when (response.code()) {
            201 -> response.body()?.toSummary() ?: throw DinizFailure.Unavailable
            401 -> throw DinizFailure.NotSignedIn
            403 -> throw DinizFailure.Rejected(response.errorMessage() ?: tr("Le serveur ne répond pas. Réessaie dans un instant."))
            422 -> throw DinizFailure.Rejected(tr("Donne un nom à ton œuvre en cours."))
            else -> throw DinizFailure.Unavailable
        }
    }

    override suspend fun delete(genesisId: String) = mapFailures {
        val response = api.deleteGenesis(genesisId)
        when (response.code()) {
            204, 404 -> Unit
            401 -> throw DinizFailure.NotSignedIn
            409 -> throw DinizFailure.Rejected(response.errorMessage() ?: tr("Le serveur ne répond pas. Réessaie dans un instant."))
            else -> throw DinizFailure.Unavailable
        }
    }

    override suspend fun addFragment(genesisId: String, file: GenesisMediaFile, note: String, sound: StorySoundChoice?): GenesisFragment {
        val mediaId = uploadMedia(medias, MediaUpload(file.bytes, file.filename, file.mimeType))
        return mapFailures {
            val response = api.addGenesisFragment(genesisId, fragmentIn(mediaId, note, sound))
            when (response.code()) {
                201 -> response.body()?.toFragment() ?: throw DinizFailure.Unavailable
                401 -> throw DinizFailure.NotSignedIn
                403, 404, 409, 429 -> throw DinizFailure.Rejected(response.errorMessage() ?: tr("La story n'est pas partie. Vérifie ta connexion et réessaie."))
                else -> throw DinizFailure.Unavailable
            }
        }
    }

    override suspend fun addSimple(file: GenesisMediaFile, note: String, sound: StorySoundChoice?): GenesisFragment {
        val mediaId = uploadMedia(medias, MediaUpload(file.bytes, file.filename, file.mimeType))
        return mapFailures {
            val response = api.addSimpleStory(fragmentIn(mediaId, note, sound))
            when (response.code()) {
                201 -> response.body()?.toFragment() ?: throw DinizFailure.Unavailable
                401 -> throw DinizFailure.NotSignedIn
                403, 404, 429 -> throw DinizFailure.Rejected(response.errorMessage() ?: tr("La story n'est pas partie. Vérifie ta connexion et réessaie."))
                else -> throw DinizFailure.Unavailable
            }
        }
    }

    override suspend fun deleteFragment(id: String) = mapFailures {
        val response = api.deleteGenesisFragment(id)
        when (response.code()) {
            204, 404 -> Unit
            401 -> throw DinizFailure.NotSignedIn
            409 -> throw DinizFailure.Rejected(response.errorMessage() ?: tr("Le serveur ne répond pas. Réessaie dans un instant."))
            else -> throw DinizFailure.Unavailable
        }
    }

    override suspend fun attach(genesisId: String, workId: String) = mapFailures {
        val response = api.attachGenesis(genesisId, AttachIn(workId))
        when (response.code()) {
            200 -> Unit
            401 -> throw DinizFailure.NotSignedIn
            403, 404, 409 -> throw DinizFailure.Rejected(response.errorMessage() ?: tr("Le serveur ne répond pas. Réessaie dans un instant."))
            else -> throw DinizFailure.Unavailable
        }
    }

    override suspend fun rail(): List<GenesisRailEntry> = mapFailures {
        val response = api.genesisRail()
        when (response.code()) {
            200 -> response.body().orEmpty().map { entry ->
                GenesisRailEntry(
                    creator = Person(entry.creator.handle, entry.creator.displayName, mediaUrl(entry.creator.avatarUrl)),
                    cover = entry.cover.toWorkMedia(),
                    fragments = entry.fragments,
                    unseen = entry.unseen,
                    isMe = entry.isMe,
                    lastAt = instant(entry.lastAt),
                )
            }
            401 -> throw DinizFailure.NotSignedIn
            else -> throw DinizFailure.Unavailable
        }
    }

    override suspend fun fragments(handle: String): List<GenesisFragment> = mapFailures {
        val response = api.creatorGenesisFragments(handle)
        when (response.code()) {
            200 -> response.body().orEmpty().map { it.toFragment() }
            404 -> emptyList()
            401 -> throw DinizFailure.NotSignedIn
            else -> throw DinizFailure.Unavailable
        }
    }

    override suspend fun markSeen(fragmentId: String) {
        runCatching { api.markGenesisFragmentSeen(fragmentId) }
    }

    override suspend fun ofWork(workId: String): WorkGenesis? = mapFailures {
        val response = api.workGenesis(workId)
        when (response.code()) {
            200 -> response.body()?.let { body ->
                WorkGenesis(body.genesisId, body.title, body.fragments.map { it.toFragment() }, instant(body.firstSealedAt))
            } ?: throw DinizFailure.Unavailable
            404 -> null
            else -> throw DinizFailure.Unavailable
        }
    }

    private fun fragmentIn(mediaId: String, note: String, sound: StorySoundChoice?) =
        FragmentIn(mediaId = mediaId, note = note, soundStart = sound?.start, soundTrackId = sound?.trackId ?: "")

    private fun GenesisOut.toSummary() = GenesisSummary(
        id = id, title = title, fragments = fragments, workId = contentId.ifEmpty { null }, lastFragmentAt = instant(lastFragmentAt),
    )

    private fun FragmentOut.toFragment() = GenesisFragment(
        id = id, genesisId = genesisId, genesisTitle = genesisTitle, media = media.toWorkMedia(), note = note,
        createdAt = instant(createdAt) ?: Instant.now(), day = day, index = index, total = total,
        sealedAt = if (`sealed`) instant(sealedAt) else null, seen = seen,
        sound = sound?.takeIf { it.url.isNotEmpty() }?.let { StorySound(it.title, it.artist, it.credit, it.url, it.start) },
    )
}

/** Les directs en cours (GET /v1/streams), pour la rangée de Messages et le liseré rouge des photos de profil. */
class LiveStreamsRepositoryLive(private val api: DirectsApi) : LiveStreamsRepository {
    override suspend fun live(): List<LiveStreamEntry> = mapFailures {
        val response = api.listStreams()
        when (response.code()) {
            200 -> response.body().orEmpty().map { out ->
                LiveStreamEntry(
                    id = out.id,
                    creator = Person(out.creator.handle, out.creator.displayName, mediaUrl(out.creator.avatarUrl)),
                    title = out.title,
                    startedAt = instant(out.startedAt),
                    isMine = out.isMine,
                    snapshotUrl = mediaUrl(out.snapshotUrl),
                )
            }
            401 -> throw DinizFailure.NotSignedIn
            else -> throw DinizFailure.Unavailable
        }
    }
}

/** Une date ISO 8601 du serveur ; `null` si elle est vide ou illisible. */
private fun instant(text: String?): Instant? = text?.takeIf { it.isNotEmpty() }?.let {
    runCatching { Instant.parse(it) }.getOrElse { _ -> runCatching { java.time.OffsetDateTime.parse(it).toInstant() }.getOrNull() }
}

/**
 * Les stories et la liste des directs. Leurs clients réseau sont créés ici, sans être fournis au reste de l'app : le
 * module des directs peut fournir les siens sans doublon.
 */
@Module
@InstallIn(SingletonComponent::class)
object GenesisModule {
    @Provides fun genesisRepository(retrofit: Retrofit, medias: MediasApi): GenesisRepository =
        GenesisRepositoryLive(retrofit.create(GenseApi::class.java), medias)

    @Provides fun liveStreamsRepository(retrofit: Retrofit): LiveStreamsRepository =
        LiveStreamsRepositoryLive(retrofit.create(DirectsApi::class.java))
}

package app.diniz.core.data

import app.diniz.core.domain.Mentions
import app.diniz.core.domain.tr
import app.diniz.core.domain.Mention
import app.diniz.core.domain.DinizSound
import app.diniz.core.domain.ArtDomain
import app.diniz.core.domain.CreditDraft
import app.diniz.core.domain.Crop
import app.diniz.core.domain.DinizFailure
import app.diniz.core.domain.DraftConflict
import app.diniz.core.domain.DraftMediaRef
import app.diniz.core.domain.DraftState
import app.diniz.core.domain.FilterPreset
import app.diniz.core.domain.Habillage
import app.diniz.core.domain.MediaEdit
import app.diniz.core.domain.Montage
import app.diniz.core.domain.LibraryTrack
import app.diniz.core.domain.TextLayer
import app.diniz.core.domain.TextStyle
import app.diniz.core.domain.PublicationAspect
import app.diniz.core.domain.PublicationDraft
import app.diniz.core.domain.PublicationRepository
import app.diniz.core.domain.UploadTicket
import app.diniz.core.network.BuildConfig
import app.diniz.core.network.generated.api.BrouillonsApi
import app.diniz.core.network.generated.api.MediasApi
import app.diniz.core.network.generated.model.CreditIn
import app.diniz.core.network.generated.model.CropRect
import app.diniz.core.network.generated.model.DraftIn
import app.diniz.core.network.generated.model.DraftMediaIn
import app.diniz.core.network.generated.model.DraftOut
import app.diniz.core.network.generated.model.MontageClip
import app.diniz.core.network.generated.model.MontageLayer
import app.diniz.core.network.generated.model.MontageText
import app.diniz.core.network.generated.model.PublishIn
import app.diniz.core.network.generated.model.ScheduleIn
import app.diniz.core.network.generated.model.UploadIn
import app.diniz.core.network.generated.model.UploadOut
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import retrofit2.Response
import app.diniz.core.network.generated.model.MediaEdit as MediaEditOut
import app.diniz.core.network.generated.model.Montage as MontageOut

/** Brouillons gardés sur le serveur, envoi des originaux par morceaux, publication sûre et programmation. */
class PublicationRepositoryLive @Inject constructor(
    private val drafts: BrouillonsApi,
    private val media: MediasApi,
    private val music: app.diniz.core.network.generated.api.MusiqueApi,
    private val sounds: app.diniz.core.network.generated.api.SonsApi,
    private val mentionsApi: app.diniz.core.network.generated.api.MentionsApi,
    private val reports: app.diniz.core.network.generated.api.SignalementsApi,
    private val http: OkHttpClient,
    private val json: Json,
    private val oeuvres: app.diniz.core.network.generated.api.OeuvresApi,
    /** « Ça t'attend » : mes duels qui attendent mon œuvre. */
    private val battles: app.diniz.core.domain.BattleRepository,
    retrofit: retrofit2.Retrofit,
) : PublicationRepository {
    /** La protection des œuvres (KHIS Rights) : créée ici, sans fournisseur de plus dans le module. */
    private val protectionApi by lazy { retrofit.create(app.diniz.core.network.generated.api.ProtectionApi::class.java) }

    override suspend fun filters(): List<FilterPreset> = mapFailures {
        media.listFilters().ok().map { FilterPreset(it.name, it.version, it.adjust, it.mono, it.family.orEmpty()) }
    }

    override suspend fun libraryTracks(query: String, mood: String): List<LibraryTrack> = mapFailures {
        music.listLibraryTracks(query, mood, 40).ok().map {
            LibraryTrack(
                id = it.id.toString(), title = it.title, artist = it.artist, licenseLabel = it.licenseLabel, credit = it.credit,
                duration = it.duration, genre = it.genre, source = it.source, url = it.url,
            )
        }
    }

    override suspend fun libraryMoods(): List<String> = mapFailures { music.listLibraryMoods().ok() }

    override suspend fun sounds(query: String, sort: app.diniz.core.domain.SoundCard.Sort): List<app.diniz.core.domain.SoundCard> = mapFailures {
        val generated = app.diniz.core.network.generated.model.SoundSort.entries.first { it.value == sort.key }
        sounds.listSounds(query, generated, 40).ok().map {
            app.diniz.core.domain.SoundCard(
                id = it.id, name = it.name, authorHandle = it.authorHandle, authorAvatarUrl = absolute(it.authorAvatarUrl),
                url = absolute(it.url), duration = it.duration ?: 0.0, uses = it.uses ?: 0, coverUrl = absolute(it.coverUrl),
                isTrack = it.isTrack ?: false,
            )
        }
    }

    private fun absolute(path: String?): String? = path?.takeIf { it.isNotEmpty() }?.let { BuildConfig.API_BASE_URL.trimEnd('/') + it }

    override suspend fun sound(id: String): DinizSound = mapFailures { sounds.getSound(id).ok().toSound() }

    override suspend fun updateSound(id: String, isOpen: Boolean, name: String): DinizSound = mapFailures {
        sounds.updateSound(id, app.diniz.core.network.generated.model.SoundUpdate(isOpen = isOpen, name = name)).ok().toSound()
    }

    override suspend fun reportSound(id: String, details: String) = mapFailures {
        val body = app.diniz.core.network.generated.model.ReportIn(
            kind = app.diniz.core.network.generated.model.ReportKind.SOUND,
            reason = app.diniz.core.network.generated.model.ReportReason.RIGHTS,
            target = id,
            details = details,
        )
        reports.createReport(body).done()
        Unit
    }

    override suspend fun mentions(): Mentions = mapFailures {
        val out = mentionsApi.listMentions().ok()
        Mentions(
            items = out.items.map {
                Mention(
                    id = it.id, kind = Mention.Kind.entries.firstOrNull { k -> k.key == it.kind.value } ?: Mention.Kind.CREDIT,
                    contentId = it.contentId, title = it.title,
                    thumbnailUrl = it.thumbnailUrl.takeIf { url -> url.isNotEmpty() }?.let { url -> BuildConfig.API_BASE_URL.trimEnd('/') + url },
                    byHandle = it.byHandle, byName = it.byName, detail = it.detail, soundId = it.soundId.orEmpty(),
                    soundOpen = it.soundOpen ?: true, pending = it.pending ?: false, isNew = it.isNew ?: false,
                    createdAt = runCatching { java.time.Instant.parse(it.createdAt) }.getOrNull()
                        ?: runCatching { java.time.OffsetDateTime.parse(it.createdAt).toInstant() }.getOrNull(),
                )
            },
            unseen = out.unseen,
        )
    }

    override suspend fun markMentionsSeen() = mapFailures {
        mentionsApi.markMentionsSeen().done()
        Unit
    }

    override suspend fun detachMention(kind: Mention.Kind, contentId: String) = mapFailures {
        val generated = app.diniz.core.network.generated.model.MentionKind.entries.first { it.value == kind.key }
        mentionsApi.detachMention(app.diniz.core.network.generated.model.MentionDetach(contentId = contentId, kind = generated)).done()
        Unit
    }

    override suspend fun answerCredit(id: String, accept: Boolean) = mapFailures {
        (if (accept) oeuvres.confirmCredit(id) else oeuvres.declineCredit(id)).done()
        Unit
    }

    private fun app.diniz.core.network.generated.model.SoundOut.toSound() = DinizSound(
        id = id, name = name, authorHandle = authorHandle, authorName = authorName,
        authorAvatarUrl = authorAvatarUrl?.takeIf { it.isNotEmpty() }?.let { BuildConfig.API_BASE_URL.trimEnd('/') + it },
        url = url.takeIf { it.isNotEmpty() }?.let { BuildConfig.API_BASE_URL.trimEnd('/') + it },
        duration = duration ?: 0.0, isOpen = isOpen, isMine = isMine, originId = originId,
        uses = uses ?: 0, coverUrl = absolute(coverUrl), isTrack = isTrack ?: false,
        works = works.map {
            it.content.toWork(
                it.creatorName, it.creatorHandle,
                app.diniz.core.network.generated.model.AuraSummary(contentId = it.content.id, contested = false, hasToday = false, minus = 0, plus = 0, todayPercent = 0.0),
            )
        },
    )

    override suspend fun drafts(): List<PublicationDraft> = mapFailures { drafts.listMyDrafts().ok().map { it.toDraft() } }

    override suspend fun draft(id: String): PublicationDraft = mapFailures { drafts.getDraft(id).ok().toDraft() }

    override suspend fun startRemix(contentId: String): PublicationDraft = mapFailures {
        val response = drafts.startRemix(app.diniz.core.network.generated.model.RemixIn(contentId = contentId))
        when (response.code()) {
            201, 200 -> response.body()?.toDraft() ?: throw DinizFailure.Unavailable
            401 -> throw DinizFailure.NotSignedIn
            403, 404 -> throw response.errorMessage()?.let { DinizFailure.Rejected(it) } ?: DinizFailure.Unavailable
            429 -> throw DinizFailure.Rejected(tr("Doucement : réessaie dans quelques minutes."))
            else -> throw DinizFailure.Unavailable
        }
    }

    override suspend fun save(draft: PublicationDraft): PublicationDraft {
        val body = DraftIn(
            altText = draft.altText,
            aspect = DraftIn.Aspect.entries.firstOrNull { it.value == draft.aspect.key } ?: DraftIn.Aspect.ORIGINAL,
            credits = draft.credits.map { CreditIn(handle = it.handle, role = it.role) },
            habillage = draft.habillage?.key ?: "",
            media = draft.media.map { DraftMediaIn(uploadId = it.uploadId, edit = it.edit.toOut()) },
            montage = draft.montage.toOut(),
            replyTo = draft.replyTo,
            projectId = draft.projectId,
            battleId = draft.battleId,
            salon = draft.salon?.name?.lowercase() ?: "",
            soundUploadId = draft.soundUploadId,
            soundTrackId = draft.soundTrackId,
            soundStart = draft.soundStart,
            soundLength = draft.soundLength,
            soundName = draft.soundName,
            soundOpen = draft.soundOpen,
            text = draft.text,
            version = draft.version,
            // Le serveur lit `pages` quand il y en a ; `page` (la première) reste pour les anciennes versions.
            page = draft.page?.toPageIn(),
            pages = draft.pages.map { it.toPageIn() },
            remixOpen = draft.remixOpen,
            battleOpen = draft.battleOpen,
        )
        return try {
            val response = drafts.saveDraft(draft.id, body)
            if (response.code() == 409) throw DraftConflict()
            response.ok().toDraft()
        } catch (conflict: DraftConflict) {
            throw conflict
        } catch (failure: DinizFailure) {
            throw failure
        } catch (_: Exception) {
            throw DinizFailure.Unavailable
        }
    }

    override suspend fun delete(draftId: String) = mapFailures { drafts.deleteDraft(draftId).done() }

    override suspend fun publish(draftId: String, key: String) = mapFailures { drafts.publishDraft(draftId, PublishIn(key)).ok().toDraft() }

    override suspend fun schedule(draftId: String, at: Instant) =
        mapFailures { drafts.scheduleDraft(draftId, ScheduleIn(at.toString())).ok().toDraft() }

    override suspend fun unschedule(draftId: String) = mapFailures { drafts.unscheduleDraft(draftId).ok().toDraft() }

    override suspend fun retry(draftId: String) = mapFailures { drafts.retryDraft(draftId).ok().toDraft() }

    override suspend fun startUpload(mime: String, size: Long, sha256: String) =
        mapFailures { media.startUpload(UploadIn(mime = mime, sha256 = sha256, propertySize = size.toInt())).ok().toTicket() }

    override suspend fun uploadStatus(id: String) = mapFailures { media.getUpload(id).ok().toTicket() }

    /** Un morceau brut (le client généré ne sait pas envoyer d'octets) : OkHttp directement, avec le même jeton. */
    override suspend fun sendChunk(uploadId: String, offset: Long, bytes: ByteArray): UploadTicket = mapFailures {
        val request = Request.Builder()
            .url(BuildConfig.API_BASE_URL.trimEnd('/') + "/v1/uploads/$uploadId/chunk?offset=$offset")
            .put(bytes.toRequestBody("application/octet-stream".toMediaType()))
            .build()
        val (code, text) = withContext(Dispatchers.IO) { http.newCall(request).execute().use { it.code to (it.body?.string() ?: "") } }
        when (code) {
            200 -> json.decodeFromString(UploadOut.serializer(), text).toTicket()
            // Le serveur n'a pas reçu ce qu'on croyait : on lui redemande où reprendre.
            409 -> uploadStatus(uploadId)
            401 -> throw DinizFailure.NotSignedIn
            404, 422, 429 -> throw DinizFailure.Rejected(runCatching { JSONObject(text).getString("message") }.getOrNull() ?: tr("Envoi refusé."))
            else -> throw DinizFailure.Unavailable
        }
    }

    override suspend fun completeUpload(id: String) = mapFailures { media.completeUpload(id).ok().toTicket() }

    override suspend fun protection(): app.diniz.core.domain.WorkProtection = mapFailures {
        val out = protectionApi.getWorkProtection().ok()
        app.diniz.core.domain.WorkProtection(out.available, out.enabled, out.registered, out.pending, out.unprotected)
    }

    override suspend fun protection(contentId: String): app.diniz.core.domain.ProtectedWork = mapFailures {
        val out = protectionApi.getWorkProtectionState(contentId).ok()
        app.diniz.core.domain.ProtectedWork(
            contentId = out.contentId, title = out.title, state = app.diniz.core.domain.ProtectedWork.State.of(out.state.value),
            registeredAt = out.registeredAt.takeIf { it.isNotEmpty() }?.let {
                runCatching { Instant.parse(it) }.getOrNull() ?: runCatching { java.time.OffsetDateTime.parse(it).toInstant() }.getOrNull()
            },
            fingerprints = out.files.map { it.sha256 },
        )
    }

    override suspend fun waitingDuels(): List<app.diniz.core.domain.Battle> =
        battles.battles(app.diniz.core.domain.BattleScope.MINE, null)
            .filter { it.isDuel && it.phase == app.diniz.core.domain.DuelPhase.CREATING && !it.myEntrySent }

    // ─── Correspondances ───

    /** Le contenu attendu ; une réponse vide là où il en faut un est une erreur claire, pas une conversion forcée. */
    private fun <T> Response<T>.ok(): T {
        succeeded()
        return body() ?: throw DinizFailure.Unavailable
    }

    /** Un appel dont seule la réussite compte (204 sans contenu, ou un contenu qu'on ne lit pas). */
    private fun Response<*>.done() = succeeded()

    private fun Response<*>.succeeded() {
        if (isSuccessful) return
        val message = runCatching { JSONObject(errorBody()?.string() ?: "").getString("message") }.getOrNull()
        throw when (code()) {
            401 -> DinizFailure.NotSignedIn
            404, 409, 413, 415, 422 -> DinizFailure.Rejected(message ?: tr("Action refusée."))
            else -> DinizFailure.Unavailable
        }
    }

    private fun MediaEdit.toOut() = MediaEditOut(
        adjust = adjust,
        coverTime = coverTime,
        crop = CropRect(h = crop.h, w = crop.w, x = crop.x, y = crop.y),
        filter = filter,
        filterVersion = filterVersion,
        intensity = intensity,
        mirror = mirror,
        quarterTurns = quarterTurns,
        speed = speed,
        straighten = straighten,
        trimEnd = trimEnd,
        trimStart = trimStart,
        volume = volume,
        fadeIn = fadeIn,
        fadeOut = fadeOut,
        texts = texts.map { it.toOut() },
        corners = corners.takeIf { it.size == 8 },
        neutral = neutral,
    )

    private fun Montage.toOut() = MontageOut(
        clips = clips.map { MontageClip(uploadId = it.uploadId, edit = it.edit.toOut(), photoDuration = it.photoDuration) },
        layers = layers.map {
            MontageLayer(
                end = it.end, start = it.start, uploadId = it.uploadId, edit = it.edit.toOut(), width = it.width, x = it.x, y = it.y,
                rotation = it.rotation,
            )
        },
        soundStart = soundStart,
        soundVolume = soundVolume,
        soundFadeIn = soundFadeIn,
        soundFadeOut = soundFadeOut,
        sounds = sounds.map {
            app.diniz.core.network.generated.model.MontageSound(
                uploadId = it.uploadId, trackId = it.trackId, soundId = it.soundId, fadeIn = it.fadeIn, fadeOut = it.fadeOut, length = it.length,
                offset = it.offset, start = it.start, volume = it.volume, lane = it.lane,
            )
        },
        lanes = lanes.map { app.diniz.core.network.generated.model.SoundLane(ducked = it.ducked, muted = it.muted, volume = it.volume) },
        clipLane = app.diniz.core.network.generated.model.SoundLane(ducked = clipLane.ducked, muted = clipLane.muted, volume = clipLane.volume),
        texts = texts.map {
            MontageText(
                text = it.text, color = it.color, end = it.end, rotation = it.rotation, propertySize = it.size, start = it.start,
                style = MontageText.Style.entries.firstOrNull { s -> s.value == it.style.key }, x = it.x, y = it.y,
                font = MontageText.Font.entries.firstOrNull { f -> f.value == it.font.key },
                align = MontageText.Align.entries.firstOrNull { a -> a.value == it.align.key },
            )
        },
    )

    private fun MontageOut?.toMontage(): Montage = if (this == null) Montage() else Montage(
        clips = clips.orEmpty().map { Montage.Clip(uploadId = it.uploadId, edit = it.edit?.toEdit() ?: MediaEdit(), photoDuration = it.photoDuration ?: Montage.PHOTO_DURATION) },
        layers = layers.orEmpty().map {
            Montage.Layer(
                uploadId = it.uploadId, edit = it.edit?.toEdit() ?: MediaEdit(), start = it.start, end = it.end,
                x = it.x ?: 0.5, y = it.y ?: 0.5, width = it.width ?: 0.4, rotation = it.rotation ?: 0.0,
            )
        },
        texts = texts.orEmpty().map {
            TextLayer(
                text = it.text, style = TextStyle.of(it.style?.value), color = it.color ?: "#FFFFFF", x = it.x ?: 0.5, y = it.y ?: 0.5,
                size = it.propertySize ?: 0.08, rotation = it.rotation ?: 0.0, start = it.start ?: 0.0, end = it.end ?: 0.0,
                font = app.diniz.core.domain.TextFont.of(it.font?.value), align = app.diniz.core.domain.TextAlign.of(it.align?.value),
            )
        },
        soundStart = soundStart ?: 0.0,
        soundVolume = soundVolume ?: 100,
        soundFadeIn = soundFadeIn ?: 0.0,
        soundFadeOut = soundFadeOut ?: 0.0,
        sounds = sounds.orEmpty().map {
            Montage.Sound(
                uploadId = it.uploadId.orEmpty(), trackId = it.trackId.orEmpty(), soundId = it.soundId.orEmpty(), start = it.start ?: 0.0, offset = it.offset ?: 0.0, length = it.length ?: 0.0,
                volume = it.volume ?: 100, fadeIn = it.fadeIn ?: 0.0, fadeOut = it.fadeOut ?: 0.0, lane = it.lane ?: 0,
            )
        },
        lanes = lanes.orEmpty().map { Montage.SoundLane(volume = it.volume ?: 100, muted = it.muted ?: false, ducked = it.ducked ?: false) },
        clipLane = clipLane?.let { Montage.SoundLane(volume = it.volume ?: 100, muted = it.muted ?: false, ducked = it.ducked ?: false) } ?: Montage.SoundLane(),
    )

    private fun MediaEditOut.toEdit() = MediaEdit(
        filter = filter ?: "",
        filterVersion = filterVersion ?: 1,
        intensity = intensity ?: 100,
        adjust = adjust ?: emptyMap(),
        crop = crop?.let { Crop(it.x, it.y, it.w, it.h) } ?: Crop(),
        quarterTurns = quarterTurns ?: 0,
        straighten = straighten ?: 0.0,
        mirror = mirror ?: false,
        trimStart = trimStart ?: 0.0,
        trimEnd = trimEnd ?: 0.0,
        speed = speed ?: 1.0,
        volume = volume ?: 100,
        fadeIn = fadeIn ?: 0.0,
        fadeOut = fadeOut ?: 0.0,
        coverTime = coverTime ?: 0.0,
        texts = texts.orEmpty().map { it.toLayer() },
        corners = corners.orEmpty().takeIf { it.size == 8 }.orEmpty(),
        neutral = neutral ?: false,
    )

    private fun DraftOut.toDraft() = PublicationDraft(
        id = id,
        state = DraftState.of(state.value),
        version = version,
        text = text,
        salon = salon.toSalon(),
        altText = altText,
        aspect = PublicationAspect.of(aspect),
        media = media.map {
            DraftMediaRef(
                uploadId = it.uploadId, edit = it.edit.toEdit(), ready = it.ready,
                url = it.url.takeIf { url -> url.isNotEmpty() }?.let { url -> BuildConfig.API_BASE_URL.trimEnd('/') + url }, kind = it.kind,
            )
        },
        soundUploadId = soundUploadId,
        soundTrackId = soundTrackId.orEmpty(),
        soundStart = soundStart ?: 0.0,
        soundLength = soundLength ?: 60.0,
        soundName = soundName.orEmpty(),
        soundOpen = soundOpen ?: true,
        habillage = Habillage.of(habillage),
        credits = credits.map { CreditDraft(it.handle, it.role) },
        scheduledAt = scheduledAt.takeIf { it.isNotEmpty() }?.let { runCatching { Instant.parse(it) }.getOrNull() ?: runCatching { java.time.OffsetDateTime.parse(it).toInstant() }.getOrNull() },
        failure = failure,
        contentId = contentId,
        updatedAt = runCatching { java.time.OffsetDateTime.parse(updatedAt).toInstant() }.getOrNull() ?: Instant.now(),
        replyTo = replyTo,
        battleId = battleId.orEmpty(),
        projectId = projectId.orEmpty(),
        montage = montage.toMontage(),
        pages = pages.orEmpty().map { it.toTextPage() }.ifEmpty { listOfNotNull(page?.toTextPage()) },
        remixOpen = remixOpen ?: true,
        battleOpen = battleOpen ?: true,
        remixOf = remixOf?.toOrigin(),
        soundFileUrls = soundFiles.orEmpty()
            .filter { it.url.isNotEmpty() }
            .distinctBy { it.uploadId }
            .associate { it.uploadId to (if (it.url.startsWith("http")) it.url else BuildConfig.API_BASE_URL.trimEnd('/') + it.url) },
    )

    private fun UploadOut.toTicket() =
        UploadTicket(id, state.value, received.toLong(), propertySize.toLong(), chunkSize, mediaId, failure)
}

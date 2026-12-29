package app.diniz.core.data

import app.diniz.core.domain.TextLayer
import app.diniz.core.domain.TextStyle
import app.diniz.core.network.generated.model.TextLayer as GeneratedTextLayer
import app.diniz.core.network.generated.model.MediaOut
import app.diniz.core.domain.WorkCredit
import app.diniz.core.domain.Habillage
import app.diniz.core.domain.Account
import app.diniz.core.domain.ChallengePolicy
import app.diniz.core.domain.ArtDomain
import app.diniz.core.domain.MyWorkAura
import app.diniz.core.domain.BattleTag
import app.diniz.core.domain.DinizFailure
import app.diniz.core.domain.MediaKind
import app.diniz.core.domain.Work
import app.diniz.core.domain.WorkMedia
import app.diniz.core.network.BuildConfig
import app.diniz.core.network.generated.model.MediaKind as GeneratedMediaKind
import app.diniz.core.domain.WorkAura
import app.diniz.core.domain.WorkSharedBy
import app.diniz.core.network.generated.model.AccountOut
import app.diniz.core.network.generated.model.MeOut
import app.diniz.core.network.generated.model.AuraSummary
import app.diniz.core.network.generated.model.MyGiftOut
import app.diniz.core.network.generated.model.ContentOut
import app.diniz.core.network.generated.model.DomainAuraOut
import app.diniz.core.domain.DomainAura
import app.diniz.core.network.generated.model.ErrorOut
import app.diniz.core.network.generated.model.FeedItem
import java.time.Instant
import kotlinx.serialization.json.Json
import retrofit2.Response

internal fun FeedItem.toWork() = content.toWork(
    creatorName = creator.displayName,
    creatorHandle = creator.handle,
    creatorAvatarUrl = mediaUrl(creator.avatarUrl),
    aura = aura,
    battle = battle.firstOrNull()?.let { BattleTag(it.battleId, it.theme, it.entriesCount, Instant.parse(it.endsAt)) },
    palier = palier,
    isFollowing = isFollowing,
).copy(
    feedWhy = why?.takeIf { it.isNotEmpty() },
    sharedBy = relayedBy?.let { WorkSharedBy(WorkSharedBy.Kind.RELAY, it.toPerson()) }
        ?: auraBy?.let { WorkSharedBy(WorkSharedBy.Kind.AURA, it.toPerson()) },
    genesisFragments = genesisFragments ?: 0,
)

private fun app.diniz.core.network.generated.model.CreatorOut.toPerson() =
    app.diniz.core.domain.Person(handle = handle, displayName = displayName, avatarUrl = mediaUrl(avatarUrl))

/** L'œuvre d'origine d'un remix. */
internal fun app.diniz.core.network.generated.model.RemixOfOut.toOrigin() =
    app.diniz.core.domain.RemixOrigin(contentId = contentId, handle = handle, name = displayName, title = title)

internal fun ContentOut.toWork(
    creatorName: String,
    creatorHandle: String,
    aura: AuraSummary,
    battle: BattleTag? = null,
    palier: Int = 0,
    isFollowing: Boolean = false,
    creatorAvatarUrl: String? = null,
) = Work(
    id = id,
    domain = domain.toSalon(),
    title = title,
    creatorHandle = creatorHandle,
    creatorName = creatorName,
    creatorAvatarUrl = creatorAvatarUrl,
    media = media.toWorkMedia(),
    aura = aura.toWorkAura(),
    battle = battle,
    creatorPalier = palier,
    isFollowing = isFollowing,
    gallery = gallery.map { it.toWorkMedia() }.ifEmpty { listOf(media.toWorkMedia()) },
    credits = credits.map { WorkCredit(it.handle, it.displayName, it.role) },
    importedFrom = importedFrom,
    originalDate = originalDate,
    publishedAt = runCatching { Instant.parse(createdAt) }.getOrNull(),
    soundUrl = soundUrl.takeIf { it.isNotEmpty() }?.let { BuildConfig.API_BASE_URL.trimEnd('/') + it },
    altText = altText,
    habillage = Habillage.of(habillage),
    continued = continued ?: false,
    musicCredits = musicCredits.orEmpty().map { it.credit },
    soundStamp = sound?.toSoundStamp(),
    soundStamps = sounds.orEmpty().mapNotNull { it.toSoundStamp() }.ifEmpty { listOfNotNull(sound?.toSoundStamp()) },
    warning = warning?.takeIf { it.isNotEmpty() },
    page = (page ?: pages?.firstOrNull())?.toTextPage(),
    pages = pages.orEmpty().map { it.toTextPage() }.ifEmpty { listOfNotNull(page?.toTextPage()) },
    remixOf = remixOf?.toOrigin(),
    remixOpen = remixOpen ?: false,
)

/** Une page de texte, telle que l'app la dessine. */
internal fun app.diniz.core.network.generated.model.PageIn.toTextPage() = app.diniz.core.domain.TextPage(
    layout = app.diniz.core.domain.TextPage.Layout.of(layout?.value),
    paper = app.diniz.core.domain.TextPage.paper(paper),
    heading = heading.orEmpty(),
    body = body.orEmpty(),
)

/** Une page de texte, telle que le serveur la garde. */
internal fun app.diniz.core.domain.TextPage.toPageIn() = app.diniz.core.network.generated.model.PageIn(
    body = body, heading = heading, paper = paperHex,
    layout = app.diniz.core.network.generated.model.PageIn.Layout.entries.firstOrNull { it.value == layout.key },
)

/** Un cachet de son ; `null` : aucun (id vide : pas de son, ou coupé le temps d'un examen). */
private fun app.diniz.core.network.generated.model.SoundStampOut.toSoundStamp() = id?.takeIf { it.isNotEmpty() }?.let { soundId ->
    app.diniz.core.domain.SoundStamp(
        soundId, name.orEmpty(), authorHandle.orEmpty(), isOriginal ?: false,
        coverUrl?.takeIf { url -> url.isNotEmpty() }?.let { url -> BuildConfig.API_BASE_URL.trimEnd('/') + url },
    )
}

internal fun MediaOut.toWorkMedia() = WorkMedia(
    kind = if (kind == GeneratedMediaKind.VIDEO) MediaKind.VIDEO else MediaKind.IMAGE,
    url = BuildConfig.API_BASE_URL.trimEnd('/') + url,
    dominantColorHex = dominantColor,
    posterUrl = posterUrl?.takeIf { it.isNotEmpty() }?.let { BuildConfig.API_BASE_URL.trimEnd('/') + it },
    width = width,
    height = height,
    texts = texts.orEmpty().map { it.toLayer() },
    ecoUrl = ecoUrl?.takeIf { it.isNotEmpty() }?.let { BuildConfig.API_BASE_URL.trimEnd('/') + it },
    standardUrl = standardUrl?.takeIf { it.isNotEmpty() }?.let { BuildConfig.API_BASE_URL.trimEnd('/') + it },
    streamUrl = streamUrl?.takeIf { it.isNotEmpty() }?.let { BuildConfig.API_BASE_URL.trimEnd('/') + it },
)

internal fun GeneratedTextLayer.toLayer() = TextLayer(
    text = text, style = TextStyle.of(style?.value), color = color ?: "#FFFFFF", x = x ?: 0.5, y = y ?: 0.5,
    size = propertySize ?: 0.08, rotation = rotation ?: 0.0, start = start ?: 0.0, end = end ?: 0.0,
    font = app.diniz.core.domain.TextFont.of(font?.value), align = app.diniz.core.domain.TextAlign.of(align?.value),
)

internal fun TextLayer.toOut() = GeneratedTextLayer(
    text = text, color = color, end = end, rotation = rotation, propertySize = size, start = start,
    style = GeneratedTextLayer.Style.entries.firstOrNull { it.value == style.key }, x = x, y = y,
    font = GeneratedTextLayer.Font.entries.firstOrNull { it.value == font.key },
    align = GeneratedTextLayer.Align.entries.firstOrNull { it.value == align.key },
)

internal fun AuraSummary.toWorkAura() =
    WorkAura(plus = plus, minus = minus, contested = contested, todayPercent = todayPercent.takeIf { hasToday })

internal fun MyGiftOut.toMine() = MyWorkAura(points, cap, own ?: false)

/** Adresse complète d'un fichier servi par le serveur (photo de profil…) ; null si vide. */
fun mediaUrl(path: String?): String? = path?.takeIf { it.isNotEmpty() }?.let { BuildConfig.API_BASE_URL.trimEnd('/') + it }

internal fun AccountOut.toAccount() = Account(
    id, handle, displayName, verified,
    avatarUrl = mediaUrl(avatarUrl), bio = bio.orEmpty(), pronouns = pronouns.orEmpty(),
    links = links.orEmpty(), pinned = pinned.orEmpty(),
    pinnedThreads = pinnedThreads.orEmpty(),
)

internal fun MeOut.toAccount() = Account(
    id, handle, displayName, verified, hasPassword, isPrivate, ChallengePolicy.valueOf(challengePolicy.name),
    avatarUrl = mediaUrl(avatarUrl), bio = bio.orEmpty(), pronouns = pronouns.orEmpty(),
    links = links.orEmpty(), pinned = pinned.orEmpty(), recoveryCodesLeft = recoveryCodesLeft ?: 0,
    pinnedThreads = pinnedThreads.orEmpty(), email = email.orEmpty(),
)

/** Domaine reçu du serveur ; vide : publication libre. */
internal fun String.toSalon(): ArtDomain? = ArtDomain.entries.firstOrNull { it.name.lowercase() == this }

/** Domaine envoyé au serveur ; vide : publication libre. */
internal fun ArtDomain?.toSalonValue(): String = this?.name?.lowercase() ?: ""

internal fun app.diniz.core.network.generated.model.ArtDomain.toDomain(): ArtDomain =
    ArtDomain.entries.firstOrNull { it.name == name } ?: ArtDomain.CINEMA

internal fun ArtDomain.toDto(): app.diniz.core.network.generated.model.ArtDomain =
    app.diniz.core.network.generated.model.ArtDomain.entries.first { it.name == name }

private val errorJson = Json { ignoreUnknownKeys = true }

/** Message métier renvoyé par le serveur (ErrorOut), lisible tel quel par l'utilisateur. */
fun Response<*>.errorMessage(): String? = runCatching {
    errorBody()?.string()?.let { errorJson.decodeFromString(ErrorOut.serializer(), it) }
}.getOrNull()?.message

/** Toute erreur technique devient « indisponible » ; les refus métier gardent leur message. */
suspend fun <T> mapFailures(block: suspend () -> T): T = try {
    block()
} catch (failure: DinizFailure) {
    throw failure
} catch (error: Exception) {
    throw DinizFailure.Unavailable
}

internal fun DomainAuraOut.toDomainAura() = DomainAura(
    domain = domain.toDomain(),
    score = score,
    palier = palier,
    peers = peers,
    publicLevel = `public`,
    trendPercent = trendPercent.takeIf { hasTrend },
)

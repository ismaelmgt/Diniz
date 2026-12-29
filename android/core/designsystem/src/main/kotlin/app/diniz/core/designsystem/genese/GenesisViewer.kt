package app.diniz.core.designsystem.genese

import app.diniz.core.designsystem.theme.shownUrl
import app.diniz.core.designsystem.theme.DinizMediaQuality
import app.diniz.core.designsystem.theme.DinizPreferences

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BackHand
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import app.diniz.core.designsystem.component.DinizAvatar
import app.diniz.core.designsystem.component.DinizChoice
import app.diniz.core.designsystem.component.DinizChoicePanel
import app.diniz.core.designsystem.component.DinizConfirmLine
import app.diniz.core.designsystem.component.DinizConfirmPanel
import app.diniz.core.designsystem.component.LocalOpenProfile
import app.diniz.core.designsystem.component.LoopingVideo
import app.diniz.core.designsystem.component.ProfileFace
import app.diniz.core.designsystem.studio.relativeOf
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.GenesisFragment
import app.diniz.core.domain.MediaKind
import app.diniz.core.domain.Person
import app.diniz.core.domain.WorkGenesis
import app.diniz.core.domain.tr
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** D'où viennent les stories du lecteur. */
sealed interface GenesisSource {
    val creator: Person

    /** Les stories des dernières 24 h de cet artiste. */
    data class Creator(override val creator: Person) : GenesisSource

    /** Toute la naissance de cette œuvre publiée. */
    data class Work(val workId: String, override val creator: Person) : GenesisSource
}

private const val PHOTO_SECONDS = 6.0

/** Ce que le « ••• » d'une story des autres ouvre : la feuille « Signaler », ou la confirmation du blocage. */
private enum class SafetyPanel { REPORT, BLOCK }

/**
 * Le lecteur des stories, en plein écran : les stories d'un artiste (depuis la rangée de Messages ou sa photo de
 * profil), ou toute la naissance d'une œuvre publiée (depuis l'œuvre). Toucher à droite avance, à gauche revient ; le
 * doigt posé met en pause ; glisser vers le bas, la gauche ou la droite ferme (jamais vers le haut, et pas de croix).
 * Une photo reste six secondes, une vidéo le temps de sa lecture. Des stories simples : ni commentaires, ni étincelles.
 */
@Composable
fun GenesisViewer(center: GenesisCenter, source: GenesisSource, onClose: () -> Unit) {
    val context = LocalContext.current
    val openProfile = LocalOpenProfile.current
    val scope = rememberCoroutineScope()
    val fragments = remember { mutableStateListOf<GenesisFragment>() }
    var birth by remember { mutableStateOf<WorkGenesis?>(null) }
    var position by remember { mutableIntStateOf(0) }
    var progress by remember { mutableDoubleStateOf(0.0) }
    var isLoaded by remember { mutableStateOf(false) }
    var isPaused by remember { mutableStateOf(false) }
    var isMenuOpen by remember { mutableStateOf(false) }
    // Ce que le « ••• » d'une story des autres ouvre une fois refermé : signaler, ou confirmer le blocage.
    var safetyPanel by remember { mutableStateOf<SafetyPanel?>(null) }
    val safety = LocalAccountSafety.current
    val music = rememberStoryMusic()
    val close by rememberUpdatedState(onClose)
    val isWork = source is GenesisSource.Work
    val creator = source.creator
    val myHandle = center.myHandle
    val current = fragments.getOrNull(position)
    // Ses propres stories simples (celles qui racontent une œuvre publiée restent avec elle).
    val isMine = !isWork && myHandle != null && creator.handle == myHandle
    // Le « ••• » : supprimer sa propre story ; signaler ou bloquer l'auteur d'une story des autres.
    val hasMenu = isMine || (safety != null && creator.handle.isNotEmpty() && creator.handle != myHandle)

    fun next() {
        progress = 0.0
        if (position + 1 < fragments.size) position += 1 else close()
    }

    fun previous() {
        progress = 0.0
        if (position > 0) position -= 1
    }

    LaunchedEffect(source) {
        if (center.myHandle == null) center.loadRail()
        when (source) {
            is GenesisSource.Creator -> {
                fragments.clear()
                fragments.addAll(center.fragments(source.creator.handle))
                position = fragments.indexOfFirst { !it.seen }.takeIf { it >= 0 } ?: 0
            }
            is GenesisSource.Work -> {
                birth = center.workGenesis(source.workId)
                fragments.clear()
                fragments.addAll(birth?.fragments.orEmpty())
                position = 0
            }
        }
        isLoaded = true
    }
    // Vue (sauf les miennes, et la naissance d'une œuvre), puis les deux photos suivantes, prêtes avant qu'on y arrive.
    LaunchedEffect(isLoaded, position) {
        val fragment = fragments.getOrNull(position) ?: return@LaunchedEffect
        if (!isWork && creator.handle != center.myHandle) {
            center.markSeen(fragment)
            fragments[position] = fragment.copy(seen = true)
        }
        // En économie, une seule d'avance.
        val ahead = if (DinizPreferences.mediaQuality(context) == DinizMediaQuality.ECONOMY) 1 else 2
        prefetch(context, fragments.drop(position + 1).take(ahead).filter { it.media.kind != MediaKind.VIDEO }.map { it.media.shownUrl(context) })
    }
    // L'app en arrière-plan : la story s'arrête là où elle en est (minuteur de la photo, morceau), et reprend au retour.
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val isHalted = isPaused || !lifecycleState.isAtLeast(Lifecycle.State.STARTED)
    // Une photo avance d'elle-même au bout de six secondes ; le doigt posé l'arrête là où elle en est.
    LaunchedEffect(position, isHalted, isLoaded) {
        val fragment = fragments.getOrNull(position) ?: return@LaunchedEffect
        if (fragment.media.kind == MediaKind.VIDEO || isHalted) return@LaunchedEffect
        val start = System.nanoTime() - (progress * PHOTO_SECONDS * 1e9).toLong()
        while (true) {
            progress = ((System.nanoTime() - start) / 1e9 / PHOTO_SECONDS).coerceAtMost(1.0)
            if (progress >= 1.0) {
                next()
                return@LaunchedEffect
            }
            delay(50)
        }
    }
    // Le morceau suit la story à l'écran ; la pause (doigt posé, menu ouvert, app en arrière-plan) le suspend.
    LaunchedEffect(current?.id) { music.play(current?.sound?.url, current?.sound?.start ?: 0.0) }
    LaunchedEffect(isHalted) { if (isHalted) music.pause() else music.resume() }

    Box(
        Modifier.fillMaxSize().background(Color.Black).storyDismiss(onClose),
    ) {
        val fragment = current
        if (fragment != null) {
            // La photo ou la vidéo en fond, à la taille de l'écran : rognée pour le remplir.
            key(fragment.id) {
                if (fragment.media.kind == MediaKind.VIDEO) {
                    // Un lecteur neuf par story : la suivante ne reste jamais figée.
                    LoopingVideo(
                        url = remember(fragment.id) { fragment.media.shownUrl(context) }, isActive = true, isPaused = isPaused, isMuted = fragment.sound != null,
                        onProgress = { value ->
                            progress = value
                            if (value >= 0.995) next()
                        },
                    )
                } else {
                    AsyncImage(remember(fragment.id) { fragment.media.shownUrl(context) }, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
            }
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.7f), 0.26f to Color.Transparent,
                        0.58f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.82f),
                    ),
                ),
            )
            TapZones(
                onPrevious = { previous() },
                onNext = { next() },
                onPause = { paused -> if (!isMenuOpen) isPaused = paused },
            )
            Overlay(
                fragment = fragment,
                count = fragments.size,
                position = position,
                progress = progress,
                creator = creator,
                hasMenu = hasMenu,
                isWork = isWork,
                firstSealedAt = birth?.firstSealedAt,
                onOpenProfile = {
                    val handle = creator.handle
                    onClose()
                    openProfile.open(handle, ProfileFace.PUBLIC)
                },
                onMenu = {
                    isMenuOpen = true
                    isPaused = true
                },
            )
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (isLoaded) {
                    BasicText(
                        tr("Plus rien à voir ici pour l'instant."),
                        style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = Color.White.copy(alpha = 0.8f)),
                    )
                }
            }
        }
    }
    if (isMenuOpen && !isMine) {
        val name = creator.displayName
        DinizChoicePanel(
            title = tr("Cette story"),
            choices = listOf(
                DinizChoice(tr("Signaler %1\$s", name), Icons.Outlined.Flag) {
                    safetyPanel = SafetyPanel.REPORT
                    isPaused = true
                },
                DinizChoice(tr("Bloquer %1\$s", name), Icons.Outlined.BackHand) {
                    safetyPanel = SafetyPanel.BLOCK
                    isPaused = true
                },
            ),
            onDismiss = {
                isMenuOpen = false
                if (fragments.getOrNull(position) != null) isPaused = false
            },
        )
    }
    val resumeAfterPanel = {
        safetyPanel = null
        if (fragments.getOrNull(position) != null) isPaused = false
    }
    when (safetyPanel) {
        SafetyPanel.REPORT -> safety?.ReportPanel(creator.handle, creator.displayName, onDismiss = resumeAfterPanel)
        SafetyPanel.BLOCK -> DinizConfirmPanel(
            title = tr("Bloquer %1\$s ?", creator.displayName),
            lines = listOf(
                DinizConfirmLine(
                    Icons.Outlined.BackHand,
                    tr("Vous ne vous verrez plus : ni œuvres, ni aura, ni défis. Vos abonnements sont retirés. Tu pourras débloquer dans Paramètres."),
                ),
            ),
            action = tr("Bloquer"),
            destructive = true,
            onConfirm = {
                isPaused = true
                // Bloquer l'auteur : ses stories disparaissent, le lecteur se ferme.
                scope.launch { if (safety?.block(creator.handle) == true) close() else isPaused = false }
            },
            onDismiss = resumeAfterPanel,
        )
        null -> Unit
    }
    if (isMenuOpen && isMine) {
        DinizChoicePanel(
            title = tr("Cette story"),
            choices = listOf(
                DinizChoice(
                    tr("Supprimer cette story"), Icons.Outlined.Delete,
                    detail = tr("Elle disparaît tout de suite, pour tout le monde."), destructive = true,
                ) {
                    val fragment = fragments.getOrNull(position)
                    if (fragment != null) scope.launch {
                        // Elle disparaît tout de suite ; la dernière supprimée ferme le lecteur.
                        if (center.deleteFragment(fragment)) {
                            fragments.removeAll { it.id == fragment.id }
                            progress = 0.0
                            if (fragments.isEmpty()) {
                                close()
                                return@launch
                            }
                            position = position.coerceAtMost(fragments.size - 1)
                        }
                        isPaused = false
                    }
                },
            ),
            onDismiss = {
                isMenuOpen = false
                if (fragments.getOrNull(position) != null) isPaused = false
            },
        )
    }
}

/** Gauche : la story d'avant ; droite : la suivante. Le doigt posé met en pause, le doigt levé reprend, toujours. */
@Composable
private fun TapZones(onPrevious: () -> Unit, onNext: () -> Unit, onPause: (Boolean) -> Unit) {
    val previous by rememberUpdatedState(onPrevious)
    val next by rememberUpdatedState(onNext)
    val pause by rememberUpdatedState(onPause)
    val slop = with(LocalDensity.current) { 12.dp.toPx() }
    Row(Modifier.fillMaxSize()) {
        listOf(false, true).forEach { forward ->
            Box(
                Modifier.weight(1f).fillMaxHeight()
                    .semantics {
                        role = Role.Button
                        contentDescription = if (forward) tr("Story suivante") else tr("Story précédente")
                        onClick { if (forward) next() else previous(); true }
                    }
                    .pointerInput(forward) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            pause(true)
                            var moved = false
                            while (true) {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                if ((change.position - down.position).getDistance() > slop) moved = true
                                if (!change.pressed) break
                            }
                            pause(false)
                            // Un toucher court change de story ; un glissé, lui, ferme le lecteur (plus haut).
                            if (!moved) if (forward) next() else previous()
                        }
                    },
            )
        }
    }
}

@Composable
private fun Overlay(
    fragment: GenesisFragment,
    count: Int,
    position: Int,
    progress: Double,
    creator: Person,
    hasMenu: Boolean,
    isWork: Boolean,
    firstSealedAt: Instant?,
    onOpenProfile: () -> Unit,
    onMenu: () -> Unit,
) {
    val shadow = Shadow(Color.Black.copy(alpha = 0.6f), Offset.Zero, 12f)
    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
            .padding(start = DinizSpacing.lg, end = DinizSpacing.lg, top = DinizSpacing.sm, bottom = DinizSpacing.lg),
    ) {
        // Une barre par story : pleine pour celles passées, qui avance pour celle à l'écran.
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth().clearAndSetSemantics { }) {
            repeat(count) { index ->
                val filled = when {
                    index < position -> 1f
                    index == position -> progress.toFloat().coerceIn(0f, 1f)
                    else -> 0f
                }
                Box(Modifier.weight(1f).height(3.dp).background(Color.White.copy(alpha = 0.35f), CircleShape)) {
                    Box(Modifier.fillMaxWidth(filled).fillMaxHeight().background(Color.White, CircleShape))
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = DinizSpacing.md)) {
            // Sa photo et son nom : un toucher ferme la story et ouvre son profil.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md),
                modifier = Modifier.weight(1f, fill = false).clickable(role = Role.Button, onClickLabel = tr("Ouvre son profil"), onClick = onOpenProfile),
            ) {
                DinizAvatar(creator.avatarUrl, creator.displayName, 34.dp, onMedia = true)
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    BasicText(
                        creator.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = DinizTextStyles.ui(14.sp, FontWeight.SemiBold).copy(color = Color.White),
                    )
                    // Une story simple ne raconte aucune œuvre : seulement quand.
                    BasicText(
                        buildAnnotatedString {
                            if (fragment.genesisTitle.isNotEmpty()) {
                                withStyle(DinizTextStyles.oeuvre(DinizFontSize.bodyLarge).toSpanStyle()) { append(fragment.genesisTitle) }
                                append(" · ")
                            }
                            append(relativeOf(fragment.createdAt))
                        },
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.8f)),
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            if (hasMenu) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(44.dp).clickable(role = Role.Button, onClickLabel = tr("Options de la story"), onClick = onMenu)
                        .semantics { contentDescription = tr("Options de la story") },
                ) {
                    Image(rememberVectorPainter(Icons.Outlined.MoreHoriz), null, colorFilter = ColorFilter.tint(Color.White), modifier = Modifier.size(22.dp))
                }
            }
        }
        // Le jour de la naissance et le sceau : seulement pour une story qui raconte une œuvre.
        if (fragment.genesisTitle.isNotEmpty()) {
            BasicText(
                tr("JOUR %1\$s · %2\$s / %3\$s", fragment.day, fragment.index, fragment.total),
                style = DinizTextStyles.ui(DinizFontSize.label, FontWeight.SemiBold).copy(color = Color.White, letterSpacing = 1.2.sp),
                modifier = Modifier.padding(top = DinizSpacing.md).background(Color.Black.copy(alpha = 0.45f), CircleShape)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            )
        }
        Spacer(Modifier.weight(1f))
        if (fragment.note.isNotEmpty()) {
            BasicText(
                fragment.note,
                style = DinizTextStyles.oeuvre(28.sp).copy(color = Color.White, shadow = shadow),
                modifier = Modifier.fillMaxWidth().rotate(-2f).padding(bottom = DinizSpacing.xl),
            )
        }
        // Le crédit du morceau, toujours affiché (licences libres).
        fragment.sound?.let { sound ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth().padding(bottom = DinizSpacing.sm),
            ) {
                Image(rememberVectorPainter(Icons.Outlined.MusicNote), null, colorFilter = ColorFilter.tint(Color.White), modifier = Modifier.size(14.dp))
                BasicText(
                    sound.credit, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.Medium).copy(color = Color.White, shadow = shadow),
                )
            }
        }
        if (fragment.genesisTitle.isNotEmpty()) Seal(fragment, if (isWork) firstSealedAt else null)
    }
}

/** « Daté et scellé sur KHIS Rights · … » ; sous une œuvre publiée, son antériorité. */
@Composable
private fun Seal(fragment: GenesisFragment, firstSealedAt: Instant?) {
    val zone = ZoneId.systemDefault()
    val short = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withZone(zone)
    val long = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.LONG, FormatStyle.SHORT).withZone(zone)
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Image(rememberVectorPainter(Icons.Outlined.VerifiedUser), null, colorFilter = ColorFilter.tint(Color.White.copy(alpha = 0.75f)), modifier = Modifier.size(14.dp))
            val sealed = fragment.sealedAt
            BasicText(
                if (sealed != null) tr("Daté et scellé sur KHIS Rights · %1\$s", short.format(sealed)) else tr("Daté · %1\$s", short.format(fragment.createdAt)),
                style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.75f)),
            )
        }
        if (firstSealedAt != null) {
            BasicText(
                tr("Antériorité prouvée depuis le %1\$s", long.format(firstSealedAt)),
                style = DinizTextStyles.ui(DinizFontSize.label).copy(color = Color.White.copy(alpha = 0.6f)),
            )
        }
    }
}

/** Les photos qui suivent, chargées en avance. */
private fun prefetch(context: Context, urls: List<String>) {
    val loader = SingletonImageLoader.get(context)
    urls.forEach { loader.enqueue(ImageRequest.Builder(context).data(it).build()) }
}

/**
 * Fermer un écran des stories d'un glissé vers le bas, la gauche ou la droite (jamais vers le haut) : l'écran suit le
 * doigt en rétrécissant ; lâché assez loin, il se ferme.
 */
@Composable
internal fun Modifier.storyDismiss(onClose: () -> Unit): Modifier {
    val scope = rememberCoroutineScope()
    val drag = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    val close by rememberUpdatedState(onClose)
    val limit = with(LocalDensity.current) { 110.dp.toPx() }
    return this
        .graphicsLayer {
            val progress = (drag.value.getDistance() / (limit * 3)).coerceIn(0f, 1f)
            translationX = drag.value.x
            translationY = drag.value.y
            scaleX = 1f - 0.3f * progress
            scaleY = 1f - 0.3f * progress
            shape = RoundedCornerShape((40 * progress).dp)
            clip = true
        }
        .pointerInput(Unit) {
            detectDragGestures(
                onDragEnd = {
                    val value = drag.value
                    scope.launch {
                        if (value.y > limit || abs(value.x) > limit) {
                            close()
                        } else {
                            drag.animateTo(Offset.Zero, tween(180))
                        }
                    }
                },
                onDragCancel = { scope.launch { drag.animateTo(Offset.Zero, tween(180)) } },
            ) { change, amount ->
                change.consume()
                // Vers le haut : rien ne bouge.
                val next = drag.value + amount
                scope.launch { drag.snapTo(Offset(next.x, next.y.coerceAtLeast(0f))) }
            }
        }
}

/** Le morceau d'une story, joué en boucle depuis sa source à partir de son départ (l'aperçu, puis le lecteur). */
internal class StoryMusic(context: Context) {
    private val player = ExoPlayer.Builder(context).build().apply { repeatMode = Player.REPEAT_MODE_ONE }
    var isPlaying by mutableStateOf(false)
        private set

    fun play(url: String?, start: Double) {
        stop()
        if (url == null) return
        val clip = MediaItem.ClippingConfiguration.Builder().setStartPositionMs((start.coerceAtLeast(0.0) * 1000).toLong()).build()
        player.setMediaItem(MediaItem.Builder().setUri(url).setClippingConfiguration(clip).build())
        player.prepare()
        resume()
    }

    fun toggle() = if (isPlaying) pause() else resume()

    fun pause() {
        player.pause()
        isPlaying = false
    }

    fun resume() {
        if (player.mediaItemCount == 0) return
        player.play()
        isPlaying = true
    }

    fun stop() {
        player.pause()
        player.stop()
        player.clearMediaItems()
        isPlaying = false
    }

    fun release() = player.release()
}

@Composable
internal fun rememberStoryMusic(): StoryMusic {
    val context = LocalContext.current
    val music = remember { StoryMusic(context) }
    DisposableEffect(music) { onDispose { music.release() } }
    return music
}

package app.diniz.core.designsystem.genese

import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.diniz.core.designsystem.component.DinizAuraRing
import app.diniz.core.designsystem.component.DinizAvatar
import app.diniz.core.designsystem.component.LocalLive
import app.diniz.core.designsystem.theme.DinizGradient
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.GenesisRailEntry
import app.diniz.core.domain.tr
import coil3.compose.AsyncImage
import kotlinx.coroutines.withTimeoutOrNull

/**
 * La photo d'un profil, avec son anneau d'aura. Un direct en cours : un liseré rouge sur le bord intérieur de la photo ;
 * une story en cours : un liseré en dégradé tant qu'elle n'est pas vue (toujours pour la mienne), gris ensuite. Un
 * toucher ouvre le direct, sinon la story, sinon la photo en grand. Sur mon profil, un appui long modifie le profil.
 *
 * @param onLongPress mon profil seulement (modifier le profil) ; `null` ailleurs.
 */
@Composable
fun DinizProfileAvatar(
    handle: String,
    url: String?,
    name: String,
    size: Dp,
    palier: Int,
    modifier: Modifier = Modifier,
    onLongPress: (() -> Unit)? = null,
) {
    val genesis = LocalGenesis.current
    val streams = LocalStreams.current
    val liveScreens = LocalLive.current
    // L'identifiant du direct regardé, gardé à la rotation : son écran revient au lieu de le laisser tourner sans lui.
    var watchingLive by rememberSaveable { mutableStateOf<String?>(null) }
    var watching by remember { mutableStateOf<GenesisRailEntry?>(null) }
    var isPhotoShown by remember { mutableStateOf(false) }
    val story = genesis?.story(handle)
    // Son direct en cours (pas le mien : je le filme), s'il y en a un et que les directs sont allumés.
    val live = if (liveScreens != null) streams?.liveOf(handle)?.takeIf { !it.isMine } else null
    val haptics = LocalHapticFeedback.current
    val longPress by rememberUpdatedState(onLongPress)
    val tap: () -> Unit = {
        when {
            live != null -> watchingLive = live.id
            story != null -> watching = story
            url != null -> isPhotoShown = true
        }
    }
    val tapNow by rememberUpdatedState(tap)
    LaunchedEffect(genesis) { genesis?.loadRail() }
    // Une seule relecture des directs pour toutes les photos à l'écran (et la rangée de Messages) : StreamCenter compte.
    if (liveScreens != null && streams != null) LaunchedEffect(streams) { streams.follow() }
    // À voir : une story pas encore vue, ou la mienne (toujours en couleur, comme une invitation à la regarder).
    val unseen = (story?.unseen ?: 0) > 0 || story?.isMe == true
    val colors = DinizTheme.colors
    val ringWidth = maxOf(3.dp, size * 0.05f)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .semantics {
                contentDescription = if (live != null) tr("%1\$s est en direct", name) else name
                // Le même ordre que le toucher : son direct, puis sa story, puis la photo.
                val hint = when {
                    live != null -> tr("Ouvre son direct")
                    story != null -> tr("Ouvre sa story")
                    url != null -> tr("Montre la photo en grand")
                    else -> null
                }
                if (hint != null) {
                    role = Role.Button
                    onClick(label = hint) { tapNow(); true }
                }
                if (onLongPress != null) customActions = listOf(CustomAccessibilityAction(tr("Modifier le profil")) { longPress?.invoke(); true })
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    // Relâché avant 0,45 s : un toucher ; tenu plus longtemps (mon profil) : modifier le profil.
                    var cancelled = false
                    val up = withTimeoutOrNull(450) { waitForUpOrCancellation().also { if (it == null) cancelled = true } }
                    if (cancelled) return@awaitEachGesture
                    if (up != null) {
                        up.consume()
                        tapNow()
                    } else {
                        val action = longPress
                        if (action != null) {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            action()
                        }
                        waitForUpOrCancellation()?.consume()
                    }
                }
            },
    ) {
        DinizAuraRing(url, name, size, palier)
        // Sur la tranche intérieure de la photo, pas autour : l'anneau d'aura garde sa place.
        val brush: Brush? = when {
            live != null -> SolidColor(colors.live)
            story != null -> if (unseen) Brush.linearGradient(DinizGradient.aube) else SolidColor(colors.textMuted)
            else -> null
        }
        if (brush != null) Box(Modifier.size(size).border(ringWidth, brush, CircleShape))
    }
    if (watching != null && genesis != null) {
        val entry = watching!!
        GenesisFullScreen(onDismiss = { watching = null }) {
            GenesisViewer(genesis, GenesisSource.Creator(entry.creator)) { watching = null }
        }
    }
    if (isPhotoShown) GenesisFullScreen(onDismiss = { isPhotoShown = false }) {
        ProfilePhotoViewer(url, name) { isPhotoShown = false }
    }
    val watchedLive = watchingLive
    if (watchedLive != null && liveScreens != null) GenesisFullScreen(onDismiss = { watchingLive = null }) {
        liveScreens.Viewer(watchedLive) { watchingLive = null }
    }
}

/** La photo de profil en grand, sur fond noir ; un toucher ou un glissé (bas, gauche, droite) la referme. */
@Composable
private fun ProfilePhotoViewer(url: String?, name: String, onClose: () -> Unit) {
    BoxWithConstraints(
        contentAlignment = Alignment.Center,
        modifier = Modifier.fillMaxSize().storyDismiss(onClose).pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown()
                if (waitForUpOrCancellation() != null) onClose()
            }
        },
    ) {
        val side = minOf(maxWidth, maxHeight) - DinizSpacing.xl * 2
        Box(Modifier.size(side).clip(CircleShape).semantics { contentDescription = tr("Photo de profil de %1\$s", name) }) {
            if (url != null) {
                AsyncImage(url, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                DinizAvatar(null, name, side)
            }
        }
    }
}

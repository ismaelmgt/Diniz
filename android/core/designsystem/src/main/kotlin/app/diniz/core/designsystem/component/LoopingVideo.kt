package app.diniz.core.designsystem.component

import androidx.compose.runtime.compositionLocalOf
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import app.diniz.core.designsystem.theme.DinizMediaQuality
import app.diniz.core.designsystem.theme.DinizPreferences
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import kotlinx.coroutines.delay

/**
 * Vidéo en boucle : plein cadre si elle est au format vertical d'écran, entière sinon. Elle ne joue que si `isActive` ;
 * quittée, elle reprendra au début. La part la plus avancée vue est remontée ([onProgress]), et la position de lecture
 * dans la boucle en cours à part ([onPosition], pour la barre : elle revient à 0 à chaque tour). L'app passée en
 * arrière-plan, elle se met en pause ; revenue, elle reprend si elle jouait.
 */
@OptIn(UnstableApi::class)
@Composable
fun LoopingVideo(
    url: String,
    isActive: Boolean,
    onProgress: (Double) -> Unit,
    modifier: Modifier = Modifier,
    isPaused: Boolean = false,
    isMuted: Boolean = false,
    speed: Float = 1f,
    onPosition: (Double) -> Unit = {},
    /** Le doigt sur la barre de lecture : la vidéo s'arrête et montre cet instant (0 à 1) ; `null` : elle reprend. */
    scrub: Double? = null,
    onDuration: (Double) -> Unit = {},
) {
    val context = LocalContext.current
    val report = rememberUpdatedState(onProgress)
    val reportPosition = rememberUpdatedState(onPosition)
    val reportDuration = rememberUpdatedState(onDuration)
    // En économie : peu d'avance, et rien n'est chargé avant que la vidéo soit à l'écran (les voisines du fil ne
    // préchargent pas).
    val economy = remember(url) { DinizPreferences.mediaQuality(context) == DinizMediaQuality.ECONOMY }
    val player = remember(url) {
        val builder = ExoPlayer.Builder(context)
        if (economy) {
            builder.setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(2_000, 4_000, 1_000, 1_000).build())
        }
        builder.build().apply {
            setMediaItem(MediaItem.fromUri(url))
            repeatMode = Player.REPEAT_MODE_ONE
            if (!economy) prepare()
        }
    }
    var landscape by remember(url) { mutableStateOf(false) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                val rotated = videoSize.unappliedRotationDegrees % 180 != 0
                val (w, h) = if (rotated) videoSize.height to videoSize.width else videoSize.width to videoSize.height
                landscape = w > 0 && h.toFloat() / w < 1.2f
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    LaunchedEffect(player, isMuted, speed) {
        player.volume = if (isMuted) 0f else 1f
        player.setPlaybackSpeed(speed)
    }
    val suspended = LocalVideosSuspended.current
    // Sous le doigt : l'image exacte de l'instant demandé.
    LaunchedEffect(player, scrub) {
        val at = scrub ?: return@LaunchedEffect
        if (player.duration > 0) {
            player.setSeekParameters(androidx.media3.exoplayer.SeekParameters.EXACT)
            player.seekTo((at.coerceIn(0.0, 1.0) * player.duration).toLong())
        }
    }
    val scrubbing = scrub != null
    // L'app en arrière-plan (ON_STOP) : la vidéo s'arrête ; revenue au premier plan (ON_START), elle reprend si elle jouait.
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val inForeground = lifecycleState.isAtLeast(Lifecycle.State.STARTED)
    LaunchedEffect(player, isActive, isPaused, suspended, scrubbing, inForeground) {
        player.playWhenReady = isActive && !isPaused && !suspended && !scrubbing && inForeground
    }
    LaunchedEffect(player, isActive, isPaused, suspended, scrubbing) {
        if (isActive && player.playbackState == Player.STATE_IDLE) player.prepare()
        // Quittée (on a glissé vers une autre œuvre), la vidéo revient au début, comme sur Instagram.
        if (!isActive) {
            player.seekTo(0)
            reportPosition.value(0.0)
        }
        var furthest = 0.0
        var lastPosition = 0L
        while (isActive) {
            val duration = player.duration
            val position = player.currentPosition
            if (duration > 0 && !scrubbing) {
                reportDuration.value(duration / 1000.0)
                // Une boucle complète vaut 100 % vu ; sinon on retient le point le plus avancé.
                furthest = if (position < lastPosition) 1.0 else maxOf(furthest, position.toDouble() / duration)
                report.value(furthest.coerceAtMost(1.0))
                reportPosition.value((position.toDouble() / duration).coerceIn(0.0, 1.0))
            }
            lastPosition = position
            delay(250)
        }
    }
    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                useController = false
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                this.player = player
            }
        },
        update = {
            it.player = player
            it.resizeMode = if (landscape) AspectRatioFrameLayout.RESIZE_MODE_FIT else AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        },
        modifier = modifier.fillMaxSize(),
    )
}

/** Vrai quand un écran recouvre le fil (profil ouvert par-dessus) : les vidéos dessous s'arrêtent. */
val LocalVideosSuspended = compositionLocalOf { false }

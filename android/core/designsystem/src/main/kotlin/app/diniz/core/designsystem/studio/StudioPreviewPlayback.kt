package app.diniz.core.designsystem.studio

import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.SingleColorLut
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import app.diniz.core.domain.Adjustment
import app.diniz.core.domain.FilterPreset
import app.diniz.core.domain.MediaEdit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * L'aperçu qui bouge (C15) : la publication telle qu'elle passera dans le fil, en boucle. Une vidéo seule tourne avec
 * sa coupe, sa vitesse, son volume et ses couleurs ; des photos jouent leur son posé (le passage choisi, ou leurs pistes
 * Son) ; un montage se lit sur ses pistes, prises, éléments posés par-dessus, textes et pistes Son, comme dans l'atelier
 * de montage.
 */
@Composable
internal fun StudioPreviewPlayback(session: StudioSession, modifier: Modifier = Modifier) {
    val first = session.items.firstOrNull()
    val video = first?.videoUri
    when {
        session.isMontage && session.clips.isNotEmpty() -> MontagePlayback(session, modifier)
        first != null && first.isVideo && video != null && session.items.size == 1 ->
            StudioVideoPreview(video, first.edit, session.center.filters, modifier)
        first != null -> {
            EditedPreview(first, session.draft.aspect, session.center.filters, original = false)
            StudioPreviewSound(session)
        }
    }
}

/**
 * Le son posé sur des photos ou sur un texte : ses pistes Son, ou le passage choisi d'un seul morceau, en boucle tant que
 * l'aperçu est à l'écran.
 */
@Composable
internal fun StudioPreviewSound(session: StudioSession) {
    val loop = rememberLoopPlayer()
    val mix = rememberMixPlayer()
    val playable = session.sound?.playableUrl
    LaunchedEffect(session.hasSoundMix, playable, session.draft.soundStart, session.draft.soundLength) {
        if (session.hasSoundMix) {
            loop.stop()
            mix.play(session)
            return@LaunchedEffect
        }
        mix.stop()
        val sound = session.sound
        if (playable == null || sound == null) {
            loop.stop()
            return@LaunchedEffect
        }
        loop.loop(playable, session.draft.soundStart, passageLength(session.draft.soundStart, session.draft.soundLength, sound))
    }
}

/** La durée du passage joué : celle choisie, sans dépasser la fin du fichier (une demi-seconde au moins). */
internal fun passageLength(start: Double, length: Double, sound: StudioSound): Double {
    val total = sound.durationMs / 1000.0
    return if (total > 0) max(minOf(length, total - start), 0.5) else length
}

/**
 * Une vidéo retouchée, lue en boucle : sa coupe, sa vitesse, son volume, et ses couleurs (le filtre et les réglages,
 * appliqués à chaque image par une table de couleurs, la même courbe que pour les photos).
 */
@OptIn(UnstableApi::class)
@Composable
internal fun StudioVideoPreview(uri: Uri, edit: MediaEdit, filters: List<FilterPreset>, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val player = remember(uri) {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_ONE
            playWhenReady = true
        }
    }
    DisposableEffect(player) {
        // Un appareil qui ne sait pas appliquer les couleurs à la vidéo : elle joue quand même, sans elles (une fois).
        var retried = false
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                if (retried) return
                retried = true
                player.setVideoEffects(emptyList())
                player.prepare()
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    LaunchedEffect(player, edit.trimStart, edit.trimEnd, edit.filter, edit.intensity, edit.adjust, filters.size) {
        val cube = withContext(Dispatchers.Default) { colorCube(edit, filters) }
        player.setVideoEffects(listOfNotNull(cube?.let { SingleColorLut.createFromCube(it) }))
        val clip = MediaItem.ClippingConfiguration.Builder()
            .setStartPositionMs((edit.trimStart.coerceAtLeast(0.0) * 1000).toLong())
            .apply { if (edit.trimEnd > edit.trimStart) setEndPositionMs((edit.trimEnd * 1000).toLong()) }
            .build()
        player.setMediaItem(MediaItem.Builder().setUri(uri).setClippingConfiguration(clip).build())
        player.prepare()
    }
    LaunchedEffect(player, edit.speed, edit.volume) {
        player.setPlaybackSpeed(edit.speed.toFloat().coerceIn(0.25f, 4f))
        player.volume = (edit.volume / 100f).coerceIn(0f, 1f)
    }
    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                useController = false
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                this.player = player
            }
        },
        update = { it.player = player },
        modifier = modifier,
    )
}

/**
 * Les couleurs d'une retouche en table 3D (indexée [rouge][vert][bleu]) : la courbe de chaque canal puis la saturation
 * et le noir et blanc, exactement comme [StudioLook.colors] ; `null` quand rien ne change.
 */
private fun colorCube(edit: MediaEdit, filters: List<FilterPreset>, size: Int = 33): Array<Array<IntArray>>? {
    val (a, mono) = StudioLook.combined(edit, filters)
    val saturation = 1f + (a[Adjustment.SATURATION] ?: 0) / 100f + (a[Adjustment.VIBRANCE] ?: 0) / 200f
    val toned = Adjustment.entries.any { it != Adjustment.SATURATION && it != Adjustment.VIBRANCE && (a[it] ?: 0) != 0 }
    if (!toned && saturation == 1f && !mono) return null
    val s = if (mono) 0f else max(0f, saturation)
    // Les poids de ColorMatrix.setSaturation, pour la même saturation que sur les photos.
    val (wr, wg, wb) = Triple(0.213f * (1 - s), 0.715f * (1 - s), 0.072f * (1 - s))
    val curve = Array(3) { channel -> FloatArray(size) { (255 * StudioLook.tone(it / (size - 1.0), a, channel)).toFloat() } }
    return Array(size) { r ->
        Array(size) { g ->
            IntArray(size) { b ->
                val red = curve[0][r]
                val green = curve[1][g]
                val blue = curve[2][b]
                val outR = ((wr + s) * red + wg * green + wb * blue).roundToInt().coerceIn(0, 255)
                val outG = (wr * red + (wg + s) * green + wb * blue).roundToInt().coerceIn(0, 255)
                val outB = (wr * red + wg * green + (wb + s) * blue).roundToInt().coerceIn(0, 255)
                (0xFF shl 24) or (outR shl 16) or (outG shl 8) or outB
            }
        }
    }
}

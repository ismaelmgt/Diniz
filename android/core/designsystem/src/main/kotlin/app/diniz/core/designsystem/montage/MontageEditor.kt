package app.diniz.core.designsystem.montage

import app.diniz.core.designsystem.i18n.localPercent
import androidx.compose.runtime.rememberUpdatedState
import app.diniz.core.designsystem.i18n.DinizFixedLayout
import app.diniz.core.domain.tr
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizRadius
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Son d'une vidéo seule : elle joue en direct (coupée et cadrée), le son ajouté se cale sous l'image en glissant,
 * avec le volume de chacun. Les réglages sont rendus à la publication.
 */
@OptIn(UnstableApi::class)
@Composable
internal fun SoundStep(source: Uri, durationMs: Long, settings: MontageSettings, onChange: (MontageSettings) -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var soundDurationMs by remember { mutableLongStateOf(settings.sound?.let { audioDuration(it) } ?: 0L) }
    var soundName by remember { mutableStateOf(settings.sound?.name ?: "") }
    var levels by remember { mutableStateOf<List<Float>>(emptyList()) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var message by remember { mutableStateOf<String?>(null) }
    val current by rememberUpdatedState(settings)

    val videoPlayer = remember { ExoPlayer.Builder(context).build().apply { repeatMode = Player.REPEAT_MODE_ONE } }
    val soundPlayer = remember { ExoPlayer.Builder(context).build() }
    DisposableEffect(Unit) { onDispose { videoPlayer.release(); soundPlayer.release() } }
    LaunchedEffect(Unit) {
        settings.sound?.let { levels = MontageWaveform.levels(it, 160) }
        val clip = MediaItem.ClippingConfiguration.Builder()
            .setStartPositionMs(settings.trimStartMs).setEndPositionMs(settings.trimEndMs).build()
        videoPlayer.setMediaItem(MediaItem.Builder().setUri(source).setClippingConfiguration(clip).build())
        videoPlayer.prepare()
        videoPlayer.playWhenReady = true
    }
    LaunchedEffect(settings.sound) {
        val sound = settings.sound
        if (sound == null) soundPlayer.clearMediaItems() else {
            soundPlayer.setMediaItem(MediaItem.fromUri(Uri.fromFile(sound)))
            soundPlayer.prepare()
        }
    }
    LaunchedEffect(settings.originalVolume) { videoPlayer.volume = settings.originalVolume }
    LaunchedEffect(settings.soundVolume) { soundPlayer.volume = settings.soundVolume }
    LaunchedEffect(Unit) {
        while (true) {
            positionMs = videoPlayer.currentPosition
            if (current.sound != null) {
                val expected = current.soundStartMs + positionMs
                if (expected >= soundDurationMs) soundPlayer.pause() else {
                    if (abs(soundPlayer.currentPosition - expected) > 150) soundPlayer.seekTo(expected)
                    soundPlayer.playWhenReady = videoPlayer.isPlaying
                }
            }
            delay(50)
        }
    }
    val pickSound = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            val copy = copyToCache(context, uri)
            val length = copy?.let { audioDuration(it) } ?: 0
            if (copy == null || length <= 0) {
                message = tr("Ce son ne peut pas être lu.")
            } else {
                soundDurationMs = length
                soundName = displayName(context, uri)
                onChange(current.copy(sound = copy, soundStartMs = 0))
                message = null
                levels = MontageWaveform.levels(copy, 160)
            }
        }
    }
    Column(
        verticalArrangement = Arrangement.spacedBy(DinizSpacing.md),
        modifier = Modifier.fillMaxSize().background(Color.Black).windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = DinizSpacing.lg, vertical = DinizSpacing.md),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            BasicText(
                tr("Son"), style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = Color.White),
                modifier = Modifier.weight(1f),
            )
            TextButton("OK", bold = true, onClick = onDone)
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(DinizRadius.md)),
        ) {
            val ratio = settings.aspect.ratio
            AndroidView(
                factory = {
                    PlayerView(it).apply {
                        useController = false
                        player = videoPlayer
                        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    }
                },
                update = { it.resizeMode = if (ratio == null) AspectRatioFrameLayout.RESIZE_MODE_FIT else AspectRatioFrameLayout.RESIZE_MODE_ZOOM },
                modifier = if (ratio == null) Modifier.fillMaxSize() else Modifier.fillMaxHeight().aspectRatio(ratio, matchHeightConstraintsFirst = true),
            )
        }
        if (settings.sound != null) {
            Caption(tr("%1\$s · fais glisser pour caler", soundName), "")
            // Le temps va de gauche à droite dans toutes les langues : la piste du son ne se retourne pas.
            DinizFixedLayout { SoundTrack(settings, durationMs, soundDurationMs, levels, positionMs) { onChange(it) } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(DinizSpacing.xs)) {
            Chip(tr("Mes sons"), settings.sound != null) { pickSound.launch("audio/*") }
            Chip(tr("Sans son ajouté"), settings.sound == null) { onChange(current.copy(sound = null)) }
        }
        VolumeRow(tr("Son de la vidéo"), settings.originalVolume) { onChange(current.copy(originalVolume = it)) }
        if (settings.sound != null) VolumeRow(tr("Son ajouté"), settings.soundVolume) { onChange(current.copy(soundVolume = it)) }
        message?.let { BasicText(it, style = DinizTextStyles.ui(DinizFontSize.body).copy(color = Color.White)) }
    }
}

/** Piste image : toute la vidéo d'origine ; les poignées gardent le passage voulu. */
@Composable
internal fun ImageTrack(settings: MontageSettings, durationMs: Long, positionMs: Long, onChange: (MontageSettings) -> Unit) {
    val colors = DinizTheme.colors
    val density = LocalDensity.current
    // Le temps va de gauche à droite dans toutes les langues : la piste ne se retourne pas.
    DinizFixedLayout {
    BoxWithConstraints(Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(6.dp)).background(colors.surfaceRaised)) {
        val widthPx = with(density) { maxWidth.toPx() }
        val scale = widthPx / durationMs.coerceAtLeast(1)
        val start = settings.trimStartMs * scale
        val end = settings.trimEndMs * scale
        Box(
            Modifier.offset { IntOffset(start.roundToInt(), 0) }.width(with(density) { (end - start).toDp() }).fillMaxHeight()
                .background(colors.textPrimary.copy(alpha = 0.25f)).border(2.dp, colors.textPrimary, RoundedCornerShape(6.dp)),
        )
        Handle(start, tr("Début")) { dx -> onChange(settings.copy(trimStartMs = ((settings.trimStartMs + dx / scale).toLong()).coerceIn(0, settings.trimEndMs - 1000))) }
        Handle(end, tr("Fin")) { dx -> onChange(settings.copy(trimEndMs = ((settings.trimEndMs + dx / scale).toLong()).coerceIn(settings.trimStartMs + 1000, durationMs))) }
        Box(Modifier.offset { IntOffset((start + positionMs * scale).roundToInt(), 0) }.width(2.dp).fillMaxHeight().background(colors.textPrimary))
    }
    }
}

@Composable
private fun Handle(x: Float, label: String, onDrag: (Float) -> Unit) {
    val colors = DinizTheme.colors
    Box(
        Modifier.offset { IntOffset((x - 18).roundToInt(), 0) }.width(36.dp).fillMaxHeight()
            .pointerInput(Unit) { detectHorizontalDragGestures { change, amount -> change.consume(); onDrag(amount) } }
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.width(12.dp).fillMaxHeight().background(colors.textPrimary, CircleShape))
    }
}

/** Piste son : le morceau entier, à faire glisser sous l'image pour caler un moment sur un geste. */
@Composable
private fun SoundTrack(
    settings: MontageSettings, durationMs: Long, soundDurationMs: Long, levels: List<Float>, positionMs: Long,
    onChange: (MontageSettings) -> Unit,
) {
    val colors = DinizTheme.colors
    val density = LocalDensity.current
    BoxWithConstraints(
        Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(6.dp)).background(colors.surface)
            .semantics { contentDescription = tr("Son ajouté, glisser pour caler") },
    ) {
        val widthPx = with(density) { maxWidth.toPx() }
        val scale = widthPx / durationMs.coerceAtLeast(1)
        val start = settings.trimStartMs * scale
        val end = settings.trimEndMs * scale
        var current by remember { mutableFloatStateOf(settings.soundStartMs.toFloat()) }
        current = settings.soundStartMs.toFloat()
        Canvas(
            Modifier.fillMaxSize().pointerInput(scale, soundDurationMs) {
                detectDragGestures { change, amount ->
                    change.consume()
                    current = (current - amount.x / scale).coerceIn(0f, (soundDurationMs - 500).coerceAtLeast(0).toFloat())
                    onChange(settings.copy(soundStartMs = current.toLong()))
                }
            },
        ) {
            val left = start - settings.soundStartMs * scale
            val total = soundDurationMs * scale
            val step = total / levels.size.coerceAtLeast(1)
            levels.forEachIndexed { index, level ->
                val x = left + index * step + step / 2
                if (x in 0f..size.width) {
                    val h = (level * size.height * 0.8f).coerceAtLeast(2f)
                    drawRect(colors.textSecondary, Offset(x - 0.75f, (size.height - h) / 2), Size(1.5f, h))
                }
            }
        }
        Box(
            Modifier.offset { IntOffset(start.roundToInt(), 0) }.width(with(density) { (end - start).toDp() }).fillMaxHeight()
                .border(2.dp, colors.textPrimary, RoundedCornerShape(6.dp)),
        )
        Box(Modifier.offset { IntOffset((start + positionMs * scale).roundToInt(), 0) }.width(2.dp).fillMaxHeight().background(colors.textPrimary))
    }
}

@Composable
private fun VolumeRow(title: String, value: Float, onChange: (Float) -> Unit) {
    val colors = DinizTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        BasicText(title, style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textPrimary), modifier = Modifier.width(110.dp))
        BoxWithConstraints(
            Modifier.weight(1f).height(32.dp).semantics { contentDescription = "$title, ${localPercent(value.toDouble())}" }
                .pointerInput(Unit) {
                    detectDragGestures(onDragStart = { onChange((it.x / size.width).coerceIn(0f, 1f)) }) { change, _ ->
                        change.consume()
                        onChange((change.position.x / size.width).coerceIn(0f, 1f))
                    }
                },
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(Modifier.fillMaxWidth().height(4.dp).background(colors.border, CircleShape))
            Box(Modifier.fillMaxWidth(value).height(4.dp).background(colors.textPrimary, CircleShape))
            Box(Modifier.offset(x = maxWidth * value - 9.dp).width(18.dp).height(18.dp).background(colors.textPrimary, CircleShape))
        }
    }
}

@Composable
private fun Caption(title: String, detail: String) {
    val style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = DinizTheme.colors.textSecondary)
    Row(Modifier.fillMaxWidth()) {
        BasicText(title, style = style, maxLines = 1, modifier = Modifier.weight(1f))
        BasicText(detail, style = style, maxLines = 1)
    }
}

@Composable
internal fun Chip(title: String, on: Boolean, onClick: () -> Unit) {
    val colors = DinizTheme.colors
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.heightIn(min = 30.dp).background(if (on) colors.textPrimary else colors.surface, CircleShape)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = DinizSpacing.sm),
    ) {
        BasicText(
            title,
            style = DinizTextStyles.ui(DinizFontSize.caption, if (on) FontWeight.SemiBold else FontWeight.Normal)
                .copy(color = if (on) colors.onPrimary else colors.textPrimary),
        )
    }
}

@Composable
private fun TextButton(title: String, bold: Boolean = false, onClick: () -> Unit) {
    BasicText(
        title,
        style = DinizTextStyles.ui(DinizFontSize.bodyLarge, if (bold) FontWeight.SemiBold else FontWeight.Normal)
            .copy(color = DinizTheme.colors.textPrimary),
        modifier = Modifier.heightIn(min = 44.dp).clickable(role = Role.Button, onClick = onClick).padding(vertical = DinizSpacing.sm),
    )
}

private fun clock(ms: Long): String {
    val seconds = (ms / 1000.0).roundToInt()
    return "%d:%02d".format(seconds / 60, seconds % 60)
}

private fun videoDuration(context: Context, uri: Uri): Long = runCatching {
    MediaMetadataRetriever().use { it.setDataSource(context, uri); it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() }
}.getOrNull() ?: 1000L

internal fun audioDuration(file: File): Long = runCatching {
    MediaMetadataRetriever().use { it.setDataSource(file.absolutePath); it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() }
}.getOrNull() ?: 0L

internal fun copyToCache(context: Context, uri: Uri): File? = runCatching {
    val file = File(context.cacheDir, "son-${System.nanoTime()}")
    context.contentResolver.openInputStream(uri)?.use { input -> file.outputStream().use { input.copyTo(it) } } ?: return null
    file
}.getOrNull()

internal fun displayName(context: Context, uri: Uri): String =
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0)?.substringBeforeLast('.') else null
    } ?: tr("Mon son")

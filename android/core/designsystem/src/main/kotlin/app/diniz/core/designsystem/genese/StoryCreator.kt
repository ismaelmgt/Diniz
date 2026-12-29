package app.diniz.core.designsystem.genese

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Paint
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import app.diniz.core.designsystem.component.CenteredOn
import app.diniz.core.designsystem.component.DinizBottomPanel
import app.diniz.core.designsystem.component.DinizLayer
import app.diniz.core.designsystem.component.DinizNamePanel
import app.diniz.core.designsystem.component.LoopingVideo
import app.diniz.core.designsystem.component.TextLayerView
import app.diniz.core.designsystem.creation.Access
import app.diniz.core.designsystem.creation.GalleryItem
import app.diniz.core.designsystem.creation.InAppGallery
import app.diniz.core.designsystem.creation.access
import app.diniz.core.designsystem.creation.loadGallery
import app.diniz.core.designsystem.studio.LibraryPickerDialog
import app.diniz.core.designsystem.studio.LocalPublications
import app.diniz.core.designsystem.studio.PillChoice
import app.diniz.core.designsystem.studio.SoundPill
import app.diniz.core.designsystem.studio.StudioBlack
import app.diniz.core.designsystem.studio.StudioLook
import app.diniz.core.designsystem.studio.TextCanvas
import app.diniz.core.designsystem.studio.TextEditResult
import app.diniz.core.designsystem.studio.TextEditorDialog
import app.diniz.core.designsystem.studio.relativeOf
import app.diniz.core.designsystem.studio.soundLabel
import app.diniz.core.designsystem.studio.textPalette
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.GenesisMediaFile
import app.diniz.core.domain.GenesisSummary
import app.diniz.core.domain.LibraryTrack
import app.diniz.core.domain.StorySoundChoice
import app.diniz.core.domain.TextLayer
import app.diniz.core.domain.TextStyle
import app.diniz.core.domain.tr
import app.diniz.core.domain.trPlural
import coil3.compose.AsyncImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Duration
import java.time.Instant
import kotlin.coroutines.resume
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/** La plus longue vidéo d'une story, en secondes. */
private const val STORY_MAX_SECONDS = 60.0

/** Ce qui deviendra la story : une photo, ou une vidéo (et sa première image). */
internal sealed interface StoryShot {
    val poster: Bitmap?

    data class Photo(val image: Bitmap) : StoryShot {
        override val poster: Bitmap get() = image
    }

    /** Une vidéo de plus d'une minute est coupée à la première minute au partage. */
    data class Video(val uri: Uri, override val poster: Bitmap?, val duration: Double, val mimeType: String) : StoryShot {
        /** Efface la vidéo filmée (toujours dans le cache de l'app) quand elle ne sert plus ; jamais celle de la pellicule. */
        fun removeFile(context: Context) {
            if (uri.scheme != "file") return
            val file = File(uri.path ?: return)
            if (file.canonicalPath.startsWith(context.cacheDir.canonicalPath)) file.delete()
        }
    }
}

/**
 * Créer une story, l'appareil d'abord : l'appareil s'ouvre en plein écran (toucher : photo ; maintenir : vidéo d'une
 * minute au plus), tes dernières photos défilent en bandeau, « Ta pellicule » les ouvre toutes. Puis l'aperçu : « Aa »
 * pour écrire sur l'image, ♪ pour un morceau, « Elle parle de… » (facultatif) pour l'accrocher à une œuvre en cours, et
 * « Partager ». À poser en plein écran ([GenesisFullScreen], couche WORK).
 */
@Composable
fun StoryCreator(center: GenesisCenter, onClose: () -> Unit) {
    val context = LocalContext.current
    var shot by remember { mutableStateOf<StoryShot?>(null) }
    // La vidéo filmée ne reste pas dans le cache de l'app une fois l'appareil fermé.
    val latestShot by rememberUpdatedState(shot)
    DisposableEffect(Unit) { onDispose { (latestShot as? StoryShot.Video)?.removeFile(context) } }
    DinizTheme(darkTheme = true) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            val current = shot
            if (current != null) {
                StoryPreview(center, current, onRetake = {
                    (current as? StoryShot.Video)?.removeFile(context)
                    shot = null
                }, onShared = {
                    (current as? StoryShot.Video)?.removeFile(context)
                    shot = null
                    onClose()
                })
            } else {
                StoryCameraScreen(onClose = onClose, onShot = { shot = it })
            }
        }
    }
}

@Composable
private fun StoryCameraScreen(onClose: () -> Unit, onShot: (StoryShot) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val engine = remember { StoryCameraEngine(context) }
    var availability by remember { mutableStateOf(StoryCameraEngine.Availability.STARTING) }
    var isFront by remember { mutableStateOf(false) }
    var isFlashOn by remember { mutableStateOf(false) }
    var isRecording by remember { mutableStateOf(false) }
    var recorded by remember { mutableDoubleStateOf(0.0) }
    var isRollOpen by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    val shotTaken by rememberUpdatedState(onShot)
    DisposableEffect(engine) { onDispose { engine.unbind() } }

    fun start() = scope.launch {
        availability = if (engine.bind(owner, isFront)) StoryCameraEngine.Availability.READY else StoryCameraEngine.Availability.UNAVAILABLE
    }
    val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) start() else availability = StoryCameraEngine.Availability.DENIED
    }
    LaunchedEffect(Unit) {
        val hasCamera = context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
        when {
            !hasCamera -> availability = StoryCameraEngine.Availability.UNAVAILABLE
            granted(context, Manifest.permission.CAMERA) -> start()
            else -> askCamera.launch(Manifest.permission.CAMERA)
        }
    }
    // Le temps filmé ; la minute atteinte, la vidéo s'arrête d'elle-même.
    LaunchedEffect(isRecording) {
        if (!isRecording) return@LaunchedEffect
        val began = System.nanoTime()
        while (true) {
            recorded = ((System.nanoTime() - began) / 1e9).coerceAtMost(STORY_MAX_SECONDS)
            delay(100)
        }
    }

    fun open(uri: Uri, isVideo: Boolean?) = scope.launch {
        isLoading = true
        notice = null
        val made = loadShot(context, uri, isVideo)
        isLoading = false
        if (made != null) shotTaken(made) else notice = tr("Ce média ne s'ouvre pas. Choisis-en un autre.")
    }
    val systemPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            isRollOpen = false
            open(uri, null)
        }
    }

    fun takePhoto() = scope.launch {
        val image = engine.photo(isFlashOn) ?: return@launch
        shotTaken(StoryShot.Photo(image))
    }

    fun record(withAudio: Boolean) {
        if (isRecording || availability != StoryCameraEngine.Availability.READY) return
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        isRecording = engine.startRecording(withAudio = withAudio, torch = isFlashOn) { file ->
            isRecording = false
            // L'appareil fermé pendant qu'on filmait : la vidéo ne reste pas dans le cache de l'app.
            if (file != null) if (scope.isActive) open(Uri.fromFile(file), true) else file.delete()
        }
    }
    // Le micro : demandé à la première vidéo, qui part dès la réponse (comme l'iPhone) ; refusé, elle part muette. Le
    // doigt levé pendant la demande : la vidéo s'arrête dès son début, et ce qu'elle a filmé s'ouvre (comme l'iPhone).
    var waitingMic by remember { mutableStateOf(false) }
    var stopWhenStarted by remember { mutableStateOf(false) }
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (waitingMic) {
            waitingMic = false
            record(withAudio = ok)
            if (stopWhenStarted) {
                stopWhenStarted = false
                engine.stopRecording()
            }
        }
    }

    fun startRecording() {
        if (waitingMic) return
        val mic = granted(context, Manifest.permission.RECORD_AUDIO)
        val prefs = context.getSharedPreferences("diniz.story", Context.MODE_PRIVATE) // i18n: clé
        if (!mic && !prefs.getBoolean("micAsked", false)) { // i18n: clé
            prefs.edit().putBoolean("micAsked", true).apply() // i18n: clé
            waitingMic = true
            askMic.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        record(withAudio = mic)
    }

    Box(Modifier.fillMaxSize()) {
        when (availability) {
            StoryCameraEngine.Availability.READY, StoryCameraEngine.Availability.STARTING ->
                AndroidView(factory = { engine.previewView }, modifier = Modifier.fillMaxSize())
            else -> Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(DinizSpacing.md),
                modifier = Modifier.align(Alignment.Center).padding(start = DinizSpacing.xxl, end = DinizSpacing.xxl, bottom = 160.dp),
            ) {
                Image(rememberVectorPainter(Icons.Outlined.PhotoCamera), null, colorFilter = ColorFilter.tint(Color.White), modifier = Modifier.size(30.dp))
                BasicText(
                    if (availability == StoryCameraEngine.Availability.DENIED) {
                        tr("Autorise l'appareil photo dans Réglages, ou choisis une photo dans ta pellicule.")
                    } else {
                        tr("L'appareil photo n'est pas disponible : choisis une photo dans ta pellicule.")
                    },
                    style = DinizTextStyles.ui(DinizFontSize.body).copy(color = Color.White.copy(alpha = 0.8f), textAlign = TextAlign.Center),
                )
            }
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.45f), 0.18f to Color.Transparent,
                    0.6f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.7f),
                ),
            ),
        )
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            // En haut : Annuler, « Ta story », le flash, changer de caméra (cachés pendant qu'on filme).
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(DinizSpacing.lg),
                modifier = Modifier.fillMaxWidth().padding(horizontal = DinizSpacing.xl).alpha(if (isRecording) 0f else 1f),
            ) {
                BasicText(
                    tr("Annuler"),
                    style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.Medium).copy(color = Color.White),
                    modifier = Modifier.heightIn(min = 44.dp).clickable(enabled = !isRecording, role = Role.Button, onClick = onClose).padding(vertical = 12.dp),
                )
                Spacer(Modifier.weight(1f))
                BasicText(tr("Ta story"), style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = Color.White))
                Spacer(Modifier.weight(1f))
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(36.dp, 44.dp).clickable(enabled = !isRecording, role = Role.Button) { isFlashOn = !isFlashOn }
                        .semantics { contentDescription = if (isFlashOn) tr("Flash allumé") else tr("Flash éteint") },
                ) { StoryFlashIcon(isFlashOn, Modifier.size(24.dp)) }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(36.dp, 44.dp)
                        .clickable(enabled = !isRecording && availability == StoryCameraEngine.Availability.READY, role = Role.Button) {
                            isFront = !isFront
                            start()
                        }
                        .semantics { contentDescription = tr("Changer de caméra") },
                ) { StoryFlipIcon(Modifier.size(24.dp)) }
            }
            Spacer(Modifier.weight(1f))
            notice?.let {
                BasicText(
                    it,
                    style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = Color.White, textAlign = TextAlign.Center),
                    modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = DinizSpacing.md)
                        .background(Color.Black.copy(alpha = 0.6f), CircleShape).padding(horizontal = DinizSpacing.lg, vertical = DinizSpacing.sm),
                )
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(DinizSpacing.md),
                modifier = Modifier.fillMaxWidth().padding(bottom = DinizSpacing.lg)
                    // Glisser vers le haut au-dessus du déclencheur : toute la pellicule.
                    .pointerInput(isRecording) {
                        var total = 0f
                        detectVerticalDragGestures(onDragStart = { total = 0f }, onDragEnd = {
                            if (total < -50.dp.toPx() && !isRecording) isRollOpen = true
                        }) { _, amount -> total += amount }
                    },
            ) {
                if (!isRecording) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.widthIn(min = 120.dp).heightIn(min = 44.dp).clickable(role = Role.Button) { isRollOpen = true },
                    ) {
                        Image(rememberVectorPainter(Icons.Outlined.KeyboardArrowUp), null, colorFilter = ColorFilter.tint(Color.White), modifier = Modifier.size(18.dp))
                        BasicText(tr("Ta pellicule"), style = DinizTextStyles.ui(13.sp, FontWeight.SemiBold).copy(color = Color.White))
                    }
                    RecentStrip(onPick = { open(it.uri, it.isVideo) })
                }
                Shutter(
                    isRecording = isRecording,
                    recorded = recorded,
                    enabled = availability == StoryCameraEngine.Availability.READY && !isLoading,
                    onTap = { takePhoto() },
                    onHoldStart = { startRecording() },
                    onHoldEnd = { if (waitingMic) stopWhenStarted = true else engine.stopRecording() },
                )
                BasicText(
                    if (isRecording) tr("Lâche pour terminer") else tr("Toucher : photo · Maintenir : vidéo, une minute au plus"),
                    style = DinizTextStyles.ui(13.sp).copy(color = Color.White.copy(alpha = 0.8f)),
                )
            }
        }
        if (isLoading) {
            StorySpinner(Color.White, Modifier.align(Alignment.Center).size(28.dp))
        }
    }
    if (isRollOpen) {
        GenesisFullScreen(onDismiss = { isRollOpen = false }, layer = DinizLayer.WORK) {
            Column(Modifier.fillMaxSize().background(StudioBlack).statusBarsPadding().navigationBarsPadding()) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().height(52.dp).padding(horizontal = DinizSpacing.lg)) {
                    BasicText(
                        tr("Annuler"),
                        style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.Medium).copy(color = Color.White),
                        modifier = Modifier.clickable(role = Role.Button) { isRollOpen = false }.padding(vertical = 12.dp),
                    )
                    Spacer(Modifier.weight(1f))
                    BasicText(tr("Ta pellicule"), style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = Color.White))
                    Spacer(Modifier.weight(1f))
                    Spacer(Modifier.width(56.dp))
                }
                InAppGallery(
                    chosen = emptyList(),
                    maxMedia = 1,
                    onToggle = { item ->
                        isRollOpen = false
                        open(item.uri, item.isVideo)
                    },
                    onSystemPicker = { systemPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
                    onCamera = null,
                    cameraFull = false,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

private fun granted(context: Context, permission: String) =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

/** Tes dernières photos et vidéos : elles défilent ; une touchée s'ouvre dans l'aperçu. */
@Composable
private fun RecentStrip(onPick: (GalleryItem) -> Unit) {
    val context = LocalContext.current
    var items by remember { mutableStateOf(emptyList<GalleryItem>()) }
    LaunchedEffect(Unit) { if (access(context) != Access.NONE) items = loadGallery(context).take(30) }
    if (items.isEmpty()) return
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = DinizSpacing.lg),
        modifier = Modifier.fillMaxWidth().height(76.dp).semantics { contentDescription = tr("Tes dernières photos et vidéos") },
    ) {
        items(items, key = { it.uri.toString() }) { item ->
            Box(
                Modifier.size(width = 60.dp, height = 76.dp).clip(RoundedCornerShape(8.dp)).background(Color.White.copy(alpha = 0.08f))
                    .clickable(role = Role.Button, onClickLabel = if (item.isVideo) tr("Vidéo") else tr("Photo")) { onPick(item) },
            ) {
                AsyncImage(item.uri, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        }
    }
}

/** Le déclencheur, 82 : toucher prend une photo ; maintenu plus de 280 ms, il filme (arc rouge, une minute au plus). */
@Composable
private fun Shutter(
    isRecording: Boolean,
    recorded: Double,
    enabled: Boolean,
    onTap: () -> Unit,
    onHoldStart: () -> Unit,
    onHoldEnd: () -> Unit,
) {
    val colors = DinizTheme.colors
    val tap by rememberUpdatedState(onTap)
    val holdStart by rememberUpdatedState(onHoldStart)
    val holdEnd by rememberUpdatedState(onHoldEnd)
    val recordingNow by rememberUpdatedState(isRecording)
    val scale by animateFloatAsState(if (isRecording) 1.15f else 1f, label = "shutter")
    val scope = rememberCoroutineScope()
    Canvas(
        Modifier.size(82.dp).scale(scale).alpha(if (enabled) 1f else 0.35f)
            .semantics {
                role = Role.Button
                contentDescription = tr("Prendre une photo")
                onClick(label = tr("Maintenir pour filmer")) { tap(); true }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    awaitFirstDown()
                    // Déjà en train de filmer (partie après la demande du micro) : le lâcher l'arrête.
                    if (recordingNow) {
                        waitForUpOrCancellation()
                        holdEnd()
                        return@awaitEachGesture
                    }
                    var held = false
                    val timer: Job = scope.launch {
                        delay(280)
                        held = true
                        holdStart()
                    }
                    waitForUpOrCancellation()
                    timer.cancel()
                    if (held) holdEnd() else tap()
                }
            },
    ) {
        val ring = 5.dp.toPx()
        drawCircle(Color.White.copy(alpha = if (isRecording) 0.35f else 1f), radius = size.minDimension / 2 - ring / 2, style = Stroke(ring))
        if (isRecording) {
            val inset = ring / 2 + 2.5.dp.toPx()
            drawArc(
                colors.live, -90f, (360 * recorded / STORY_MAX_SECONDS).toFloat(), false,
                topLeft = Offset(inset, inset), size = Size(size.width - inset * 2, size.height - inset * 2),
                style = Stroke(ring, cap = StrokeCap.Round),
            )
            val side = 30.dp.toPx()
            drawRoundRect(
                colors.live, topLeft = Offset((size.width - side) / 2, (size.height - side) / 2), size = Size(side, side),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(8.dp.toPx()),
            )
        } else {
            drawCircle(Color.White.copy(alpha = 0.92f), radius = size.minDimension / 2 - 9.dp.toPx())
        }
    }
}

/** Une photo ou une vidéo de la pellicule (ou tout juste filmée), prête pour l'aperçu ; `null` si elle ne s'ouvre pas. */
private suspend fun loadShot(context: Context, uri: Uri, isVideo: Boolean?): StoryShot? = withContext(Dispatchers.IO) {
    val mime = if (uri.scheme == "file") "video/mp4" else context.contentResolver.getType(uri).orEmpty() // i18n: type
    val video = isVideo ?: mime.startsWith("video/")
    runCatching {
        if (video) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                val duration = (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) / 1000.0
                StoryShot.Video(uri, retriever.getFrameAtTime(0), duration, mime.ifEmpty { "video/mp4" })
            } finally {
                retriever.release()
            }
        } else {
            StudioLook.decode(context, uri, 2160)?.let { StoryShot.Photo(it) }
        }
    }.getOrNull()
}

// ─── L'aperçu ───

/** De quoi parle la story (ou le direct) : rien de précis, une œuvre en cours, ou une nouvelle. */
sealed interface StoryTarget {
    data object Simple : StoryTarget
    data class Existing(val id: String, val title: String) : StoryTarget
    data class New(val title: String) : StoryTarget

    val label: String
        get() = when (this) {
            Simple -> tr("rien de précis")
            is Existing -> title
            is New -> title
        }

    val isWork: Boolean get() = this != Simple
}

private data class Writing(val layerId: String?, val layer: TextLayer)

/**
 * L'aperçu, en plein écran : « ‹ Reprendre », « Aa » et ♪ en haut ; en bas, « Elle parle de… » et « Partager ». Les
 * textes se glissent, se pincent, se touchent pour les réécrire, comme pour une publication.
 */
@Composable
private fun StoryPreview(center: GenesisCenter, shot: StoryShot, onRetake: () -> Unit, onShared: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val publications = LocalPublications.current
    val haptics = LocalHapticFeedback.current
    var texts by remember { mutableStateOf(emptyList<TextLayer>()) }
    var selection by remember { mutableStateOf<String?>(null) }
    var writing by remember { mutableStateOf<Writing?>(null) }
    var target by remember { mutableStateOf<StoryTarget>(StoryTarget.Simple) }
    var isChoosingTarget by remember { mutableStateOf(false) }
    var isSending by remember { mutableStateOf(false) }
    var canvas by remember { mutableStateOf(IntSize(390, 844)) }
    var track by remember { mutableStateOf<LibraryTrack?>(null) }
    var isPickingTrack by remember { mutableStateOf(false) }
    val music = rememberStoryMusic()
    val palette = remember(shot) { textPalette(shot.poster) }
    // Les textes tels qu'ils partent : dessinés à part (sans cadre ni poignées), incrustés au partage.
    val textsLayer = rememberGraphicsLayer()
    val aspect = if (canvas.height > 0) canvas.width.toDouble() / canvas.height else 9.0 / 19.5
    LaunchedEffect(track) { music.play(track?.url, 0.0) }
    LaunchedEffect(Unit) {
        center.message = null
        center.loadMine()
        // On reprend l'œuvre en cours nourrie cette semaine ; sinon une story simple.
        val weekAgo = Instant.now().minus(Duration.ofDays(7))
        center.openGeneses.filter { (it.lastFragmentAt ?: Instant.MIN) > weekAgo }
            .maxByOrNull { it.lastFragmentAt ?: Instant.MIN }
            ?.let { target = StoryTarget.Existing(it.id, it.title) }
    }

    fun startWriting(layerId: String?) {
        val layer = layerId?.let { id -> texts.firstOrNull { it.id == id } }
            ?: TextLayer(text = "", style = TextStyle.SIMPLE, x = 0.5, y = 0.45, size = 0.08, font = app.diniz.core.domain.TextFont.SIMPLE)
        writing = Writing(layerId, layer)
    }

    fun finishWriting(w: Writing, result: TextEditResult?) {
        writing = null
        result ?: return
        val written = result.text.trim()
        val id = w.layerId
        if (id != null && texts.any { it.id == id }) {
            if (written.isEmpty()) {
                texts = texts.filterNot { it.id == id }
                selection = null
            } else {
                texts = texts.map {
                    if (it.id == id) it.copy(text = written, style = result.style, color = result.color, font = result.font, align = result.align, size = result.size) else it
                }
            }
        } else if (written.isNotEmpty()) {
            val layer = TextLayer(
                text = written, x = w.layer.x, y = w.layer.y, style = result.style, color = result.color,
                font = result.font, align = result.align, size = result.size,
            )
            texts = texts + layer
            selection = layer.id
        }
    }

    fun share() = scope.launch {
        if (isSending) return@launch
        isSending = true
        selection = null
        val overlay = if (texts.isEmpty()) null else runCatching { textsLayer.toImageBitmap() }.getOrNull()
        val file = renderStory(context, shot, overlay, aspect)
        if (file == null) {
            center.message = tr("La story n'a pas pu se préparer. Réessaie.")
            isSending = false
            return@launch
        }
        val sound = track?.let { StorySoundChoice(it.id) }
        val sent = when (val chosen = target) {
            StoryTarget.Simple -> center.add(file, null, null, "", sound)
            is StoryTarget.Existing -> center.add(file, chosen.id, null, "", sound)
            is StoryTarget.New -> center.add(file, null, chosen.title, "", sound)
        }
        isSending = false
        if (sent) {
            music.stop()
            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            onShared()
        }
    }

    Box(Modifier.fillMaxSize().onSizeChanged { canvas = it }) {
        when (shot) {
            is StoryShot.Photo -> Image(shot.image.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            // Un morceau posé remplace le son de la vidéo.
            is StoryShot.Video -> LoopingVideo(shot.uri.toString(), isActive = true, onProgress = {}, isPaused = isSending, isMuted = track != null)
        }
        // Invisible : les textes seuls, enregistrés pour être incrustés dans la story.
        BoxWithConstraints(
            Modifier.fillMaxSize().drawWithContent { textsLayer.record { this@drawWithContent.drawContent() } },
        ) {
            val rect = with(LocalDensity.current) { Rect(0f, 0f, maxWidth.toPx(), maxHeight.toPx()) }
            CenteredOn(rect, texts.map { it.x to it.y }) { texts.forEach { TextLayerView(it, maxWidth) } }
        }
        TextCanvas(
            texts = texts, contentAspect = aspect, editing = !isSending, selection = selection,
            onSelect = { selection = it }, onChange = { texts = it }, onEdit = { startWriting(it) }, story = true,
        )
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(horizontal = DinizSpacing.xl).alpha(if (isSending) 0f else 1f),
            ) {
                BasicText(
                    tr("‹ Reprendre"),
                    style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.Medium).copy(color = Color.White, shadow = TextShadow),
                    modifier = Modifier.heightIn(min = 44.dp).clickable(enabled = !isSending, role = Role.Button, onClick = onRetake).padding(vertical = 12.dp),
                )
                Spacer(Modifier.weight(1f))
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(44.dp).clickable(enabled = !isSending, role = Role.Button) { startWriting(null) }
                        .semantics { contentDescription = tr("Écrire sur la photo") },
                ) { BasicText("Aa", style = DinizTextStyles.ui(22.sp, FontWeight.Bold).copy(color = Color.White, shadow = TextShadow)) }
                if (publications != null) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(start = DinizSpacing.sm).size(44.dp)
                            .clickable(enabled = !isSending, role = Role.Button) { isPickingTrack = true }
                            .semantics { contentDescription = tr("Ajouter un morceau") },
                    ) { BasicText("♪", style = androidx.compose.ui.text.TextStyle(fontSize = 24.sp, color = Color.White, shadow = TextShadow)) }
                }
            }
            track?.let { picked ->
                SoundPill(
                    label = soundLabel(picked.title, picked.licenseLabel), progress = null, playing = music.isPlaying, canPlay = true,
                    onToggle = { music.toggle() },
                    choices = listOf(
                        PillChoice(tr("Changer de morceau")) { isPickingTrack = true },
                        PillChoice(tr("Retirer"), destructive = true) { track = null },
                    ),
                    modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = DinizSpacing.xs).alpha(if (isSending) 0f else 1f),
                )
            }
            Spacer(Modifier.weight(1f))
            center.message?.let {
                BasicText(
                    it,
                    style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = Color.White, textAlign = TextAlign.Center),
                    modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = DinizSpacing.md, start = DinizSpacing.lg, end = DinizSpacing.lg)
                        .background(Color.Black.copy(alpha = 0.6f), CircleShape).padding(horizontal = DinizSpacing.lg, vertical = DinizSpacing.sm),
                )
            }
            // Comme l'iPhone : « Elle parle de… » prend toute la place que « Partager » lui laisse ; seul ce dont elle parle
            // se coupe, et seulement quand il ne tient vraiment pas.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth().padding(start = DinizSpacing.xl, end = DinizSpacing.xl, bottom = DinizSpacing.lg),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f, fill = false).heightIn(min = 44.dp)
                        .clickable(enabled = !isSending, role = Role.Button) { isChoosingTarget = true },
                ) {
                    BasicText(tr("Elle parle de…"), style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = Color.White.copy(alpha = 0.9f), shadow = TextShadow))
                    BasicText(
                        target.label, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = (if (target.isWork) DinizTextStyles.oeuvre(17.sp) else DinizTextStyles.ui(DinizFontSize.bodyLarge))
                            .copy(color = Color.White, textDecoration = TextDecoration.Underline, shadow = TextShadow),
                    )
                }
                Spacer(Modifier.width(DinizSpacing.md))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.heightIn(min = 44.dp).clickable(enabled = !isSending, role = Role.Button) { share() },
                ) {
                    if (isSending) StorySpinner(Color.White, Modifier.size(16.dp))
                    BasicText(tr("Partager"), style = DinizTextStyles.ui(18.sp, FontWeight.Bold).copy(color = Color.White, shadow = TextShadow))
                    if (!isSending) BasicText("›", style = DinizTextStyles.ui(20.sp, FontWeight.Bold).copy(color = Color.White, shadow = TextShadow))
                }
            }
        }
    }
    writing?.let { w ->
        TextEditorDialog(w.layer, palette, shot.poster) { finishWriting(w, it) }
    }
    if (isPickingTrack && publications != null) {
        LibraryPickerDialog(publications, onClose = { isPickingTrack = false }) { picked ->
            track = picked
            isPickingTrack = false
        }
    }
    if (isChoosingTarget) {
        DinizTheme(darkTheme = androidx.compose.foundation.isSystemInDarkTheme()) {
            StoryTargetSheet(center, target, onPick = { target = it }, onDismiss = { isChoosingTarget = false })
        }
    }
}

private val TextShadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.5f), Offset.Zero, 8f)

/**
 * « Elle parle de… » (une story) ou « Il parle de… » (un direct) : mes œuvres en cours, une nouvelle, ou rien de précis.
 * [onPick] reçoit le choix ; le panneau se referme alors de lui-même.
 */
@Composable
fun StoryTargetSheet(center: GenesisCenter, target: StoryTarget, onPick: (StoryTarget) -> Unit, onDismiss: () -> Unit, isLive: Boolean = false) {
    val colors = DinizTheme.colors
    var isNaming by remember { mutableStateOf(false) }
    LaunchedEffect(center) { center.loadMine() }
    DinizBottomPanel(onDismiss = onDismiss, scrollable = true) {
        Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.md), modifier = Modifier.padding(top = DinizSpacing.md)) {
            BasicText(
                if (isLive) tr("Il parle de…") else tr("Elle parle de…"),
                style = DinizTextStyles.ui(22.sp, FontWeight.Bold).copy(color = colors.textPrimary),
                modifier = Modifier.semantics { heading() },
            )
            BasicText(
                if (isLive) {
                    tr("Facultatif. Tes abonnés verront de quelle œuvre il parle.")
                } else {
                    tr("Facultatif. Quand tu publieras cette œuvre, ces stories resteront avec elle : on verra comment elle est née.")
                },
                style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary),
            )
            val open = center.openGeneses
            TargetCard {
                open.forEachIndexed { index, genesis ->
                    TargetRow(
                        title = genesis.title, workTitle = true, detail = targetDetail(genesis), divided = index > 0,
                        chosen = target == StoryTarget.Existing(genesis.id, genesis.title),
                    ) { onPick(StoryTarget.Existing(genesis.id, genesis.title)); onDismiss() }
                }
                if (target is StoryTarget.New) {
                    TargetRow(target.title, workTitle = true, detail = tr("Nouvelle œuvre"), divided = open.isNotEmpty(), chosen = true) { isNaming = true }
                }
                TargetRow(
                    tr("Une nouvelle œuvre"), workTitle = false, detail = tr("Lui donner un nom"),
                    divided = open.isNotEmpty() || target is StoryTarget.New, chosen = false,
                ) { isNaming = true }
            }
            TargetCard {
                TargetRow(
                    tr("Rien de précis"), workTitle = false,
                    detail = if (isLive) tr("Un direct, sans œuvre précise") else tr("Une story simple, qui s'efface après 24 h"),
                    divided = false, chosen = target == StoryTarget.Simple,
                ) { onPick(StoryTarget.Simple); onDismiss() }
            }
        }
    }
    if (isNaming) {
        DinizNamePanel(
            title = tr("Nouvelle œuvre"),
            placeholder = tr("Le nom de l'œuvre en train de naître"),
            action = tr("Choisir"),
            initial = (target as? StoryTarget.New)?.title.orEmpty(),
            onDismiss = { isNaming = false },
        ) { name ->
            isNaming = false
            onPick(StoryTarget.New(name))
            onDismiss()
        }
    }
}

private fun targetDetail(genesis: GenesisSummary): String {
    val count = trPlural("%1\$d stories", "%1\$d story", genesis.fragments)
    val last = genesis.lastFragmentAt ?: return count
    return "$count · ${relativeOf(last)}"
}

@Composable
private fun TargetCard(content: @Composable () -> Unit) {
    val colors = DinizTheme.colors
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(colors.surface, shape).border(1.dp, colors.border, shape),
    ) { content() }
}

@Composable
private fun TargetRow(title: String, workTitle: Boolean, detail: String, divided: Boolean, chosen: Boolean, onClick: () -> Unit) {
    val colors = DinizTheme.colors
    Column {
        if (divided) Box(Modifier.fillMaxWidth().padding(start = DinizSpacing.lg).height(1.dp).background(colors.border))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md),
            modifier = Modifier.fillMaxWidth().heightIn(min = 58.dp).semantics { selected = chosen }
                .clickable(role = Role.Button, onClick = onClick).padding(horizontal = DinizSpacing.lg),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                BasicText(
                    title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = (if (workTitle) DinizTextStyles.oeuvre(19.sp) else DinizTextStyles.ui(DinizFontSize.bodyLarge)).copy(color = colors.textPrimary),
                )
                BasicText(detail, style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary))
            }
            if (chosen) Image(rememberVectorPainter(Icons.Outlined.Check), null, colorFilter = ColorFilter.tint(colors.textPrimary), modifier = Modifier.size(18.dp))
        }
    }
}

// ─── Le rendu ───

/**
 * La story telle qu'elle part : 1080 de large, aux proportions de l'écran (elle s'y montre entière), les textes incrustés.
 * Une photo : JPEG 0,88. Une vidéo : telle quelle sans texte et d'une minute au plus ; sinon recadrée, coupée à la
 * minute, les textes par-dessus, en MP4 (Media3 Transformer).
 */
private suspend fun renderStory(context: Context, shot: StoryShot, overlay: ImageBitmap?, aspect: Double): GenesisMediaFile? {
    val width = 1080
    val height = ((width / aspect / 2).roundToInt() * 2).coerceAtLeast(2)
    val texts = overlay?.asAndroidBitmap()?.let { Bitmap.createScaledBitmap(it.copy(Bitmap.Config.ARGB_8888, false), width, height, true) }
    return when (shot) {
        is StoryShot.Photo -> withContext(Dispatchers.Default) {
            runCatching {
                val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                val canvas = android.graphics.Canvas(out)
                canvas.drawColor(android.graphics.Color.BLACK)
                val image = shot.image
                val scale = maxOf(width.toFloat() / image.width, height.toFloat() / image.height)
                val w = image.width * scale
                val h = image.height * scale
                val paint = Paint(Paint.FILTER_BITMAP_FLAG)
                canvas.drawBitmap(image, null, android.graphics.RectF((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2), paint)
                texts?.let { canvas.drawBitmap(it, 0f, 0f, paint) }
                val bytes = ByteArrayOutputStream().use { stream ->
                    out.compress(Bitmap.CompressFormat.JPEG, 88, stream)
                    stream.toByteArray()
                }
                GenesisMediaFile(bytes, "image/jpeg", "story.jpg") // i18n: nom de fichier
            }.getOrNull()
        }
        is StoryShot.Video -> {
            if (texts == null && shot.duration <= STORY_MAX_SECONDS + 0.5) {
                withContext(Dispatchers.IO) {
                    runCatching {
                        val bytes = context.contentResolver.openInputStream(shot.uri)?.use { it.readBytes() } ?: return@runCatching null
                        val mp4 = shot.mimeType != "video/quicktime"
                        GenesisMediaFile(bytes, if (mp4) "video/mp4" else "video/quicktime", if (mp4) "story.mp4" else "story.mov") // i18n: noms de fichier
                    }.getOrNull()
                }
            } else {
                val out = runCatching { exportVideo(context, shot, texts, width, height) }.getOrNull() ?: return null
                withContext(Dispatchers.IO) {
                    runCatching { GenesisMediaFile(out.readBytes(), "video/mp4", "story.mp4") }.getOrNull().also { out.delete() } // i18n: nom de fichier
                }
            }
        }
    }
}

/** La vidéo cadrée aux proportions de la story (remplie, comme à l'écran), coupée à la minute, les textes par-dessus. */
@androidx.annotation.OptIn(UnstableApi::class)
private suspend fun exportVideo(context: Context, shot: StoryShot.Video, texts: Bitmap?, width: Int, height: Int): File = withContext(Dispatchers.Main) {
    val output = File(context.cacheDir, "story-${System.nanoTime()}.mp4") // i18n: nom de fichier
    val endMs = (minOf(shot.duration.takeIf { it > 0 } ?: STORY_MAX_SECONDS, STORY_MAX_SECONDS) * 1000).toLong()
    val clip = MediaItem.ClippingConfiguration.Builder().setStartPositionMs(0).setEndPositionMs(endMs).build()
    val effects = listOfNotNull(
        Presentation.createForWidthAndHeight(width, height, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP),
        texts?.let { OverlayEffect(listOf<androidx.media3.effect.TextureOverlay>(BitmapOverlay.createStaticBitmapOverlay(it))) },
    )
    val item = EditedMediaItem.Builder(MediaItem.Builder().setUri(shot.uri).setClippingConfiguration(clip).build())
        .setFrameRate(30)
        .setEffects(Effects(emptyList(), effects))
        .build()
    suspendCancellableCoroutine { done ->
        val transformer = Transformer.Builder(context)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    if (done.isActive) done.resume(output)
                }

                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    output.delete()
                    if (done.isActive) done.cancel(exportException)
                }
            })
            .build()
        transformer.start(item, output.absolutePath)
        done.invokeOnCancellation {
            transformer.cancel()
            output.delete()
        }
    }
}

// ─── Les icônes de l'appareil (celles de la maquette) ───

/** Changer de caméra : deux arcs fléchés, dessinés sur une grille de 24 (l'appareil des stories et des directs). */
@Composable
fun StoryFlipIcon(modifier: Modifier = Modifier, color: Color = Color.White) {
    Canvas(modifier) {
        val unit = size.minDimension / 24
        fun point(x: Double, y: Double) = Offset((x * unit).toFloat(), (y * unit).toFloat())
        val path = Path()
        fun arc(cx: Double, cy: Double, from: Double, to: Double) {
            for (step in 0..32) {
                val angle = Math.toRadians(from + (to - from) * step / 32)
                val p = point(cx + 8 * kotlin.math.cos(angle), cy + 8 * kotlin.math.sin(angle))
                if (step == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
            }
        }
        // Le haut, de gauche à droite, puis sa pointe ; le bas, de droite à gauche, puis la sienne.
        arc(11.748, 10.992, 194.5, 321.3)
        point(20.0, 8.0).let { path.lineTo(it.x, it.y) }
        arc(12.252, 13.008, 14.5, 141.3)
        point(4.0, 16.0).let { path.lineTo(it.x, it.y) }
        listOf(listOf(20.0 to 4.0, 20.0 to 8.0, 16.0 to 8.0), listOf(4.0 to 20.0, 4.0 to 16.0, 8.0 to 16.0)).forEach { line ->
            line.forEachIndexed { i, (x, y) -> point(x, y).let { if (i == 0) path.moveTo(it.x, it.y) else path.lineTo(it.x, it.y) } }
        }
        drawPath(path, color, style = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** Le flash : l'éclair de la maquette, plein quand il est allumé. */
@Composable
internal fun StoryFlashIcon(isOn: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val unit = size.minDimension / 24
        val points = listOf(13 to 2, 4 to 14, 11 to 14, 10 to 22, 19 to 10, 12 to 10)
        val bolt = Path().apply {
            points.forEachIndexed { i, (x, y) -> if (i == 0) moveTo(x * unit, y * unit) else lineTo(x * unit, y * unit) }
            close()
        }
        if (isOn) drawPath(bolt, Color.White, style = Fill)
        drawPath(bolt, Color.White, style = Stroke(1.8.dp.toPx(), join = StrokeJoin.Round))
    }
}

package app.diniz.core.designsystem.studio

import app.diniz.core.designsystem.component.DinizLayer
import app.diniz.core.designsystem.component.DinizLayerEffect
import androidx.activity.compose.rememberLauncherForActivityResult
import app.diniz.core.domain.tr
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private fun songClock(value: Double) = clockOf((value * 1000).toLong())

private fun tenth(value: Double) = (value * 10).roundToInt() / 10.0

/**
 * Un morceau seul : le morceau, rogné à ses deux bouts, et des couches posées par-dessus (une voix, un instrument) dont
 * on choisit quand elles entrent et leur volume. Pas de frise à manier au doigt. Le morceau dure ce qu'il dure une fois
 * rogné ; une couche s'arrête avec lui.
 */
@Composable
internal fun SongStep(session: StudioSession, onBack: () -> Unit, onNext: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val deck = remember { SoundDeck(context) }
    DisposableEffect(deck) { onDispose { deck.stop() } }
    var playhead by remember { mutableDoubleStateOf(0.0) }
    var playing by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf(false) }
    var preparing by remember { mutableStateOf(false) }
    // Le morceau : le premier son posé ; les autres sont ses couches.
    val main = session.sounds.firstOrNull()
    val layers = session.sounds.drop(1)
    val length = main?.length ?: 0.0
    // Une nouvelle couche entre à la tête de lecture (au début si elle est au bout).
    val layerStart = if (playhead < length - 1) playhead else 0.0

    fun stop() {
        playing = false
        deck.stop()
    }

    fun update(id: String, change: (StudioSoundPiece) -> StudioSoundPiece) {
        session.sounds = session.sounds.map { if (it.id == id) change(it) else it }
    }

    // Une couche s'arrête avec le morceau.
    fun fitLayer(id: String) {
        val piece = session.sounds.firstOrNull { it.id == id } ?: return
        val file = session.soundFileDuration(piece)
        val available = if (file > 0) file - piece.offset else piece.length
        val song = session.sounds.firstOrNull()?.length ?: 0.0
        update(id) { it.copy(length = max(min(available, song - it.start), 0.5)) }
        session.scheduleSave()
    }

    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            preparing = true
            val at = layerStart
            scope.launch {
                val piece = session.addMontageSound(uri, at)
                preparing = false
                piece?.let {
                    fitLayer(it.id)
                    editing = it.id
                }
            }
        }
    }

    LaunchedEffect(playing) {
        if (!playing) {
            deck.stop()
            return@LaunchedEffect
        }
        val song = session.sounds.firstOrNull()?.length ?: 0.0
        if (playhead >= song - 0.05) playhead = 0.0
        deck.start { playing = false }
        var last = System.nanoTime()
        try {
            while (playing) {
                delay(40)
                val now = System.nanoTime()
                playhead = min(playhead + (now - last) / 1e9, song)
                last = now
                // Comme à la sortie : le mixeur règle chaque piste (volume, muette, baisse sous les autres).
                deck.sync(session.audibleSounds(playhead, solo = null, clipsSpeak = false), session.soundFiles, playhead)
                if (playhead >= song) playing = false
            }
        } finally {
            deck.stop()
        }
    }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        StudioBar("‹", tr("Façonner"), tr("Suivant"), enabled = main != null, onLeading = { stop(); onBack() }) { stop(); onNext() }
        StudioSteps(StudioStep.SHAPE, isDuel = session.draft.battleId.isNotEmpty())
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = DinizSpacing.lg).padding(bottom = DinizSpacing.xl),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            // Le morceau, rogné à ses deux bouts.
            main?.let { piece ->
                val file = session.soundFileDuration(piece)
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    BasicText(
                        tr("Le morceau · %1\$s → %2\$s", songClock(piece.offset), songClock(piece.offset + piece.length)),
                        style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.SemiBold).copy(color = Color.White.copy(alpha = 0.65f)),
                    )
                    if (file > 1) {
                        TrimBand(file, piece.offset, piece.offset + piece.length, onChange = { start, end ->
                            update(piece.id) { it.copy(start = 0.0, offset = start, length = end - start) }
                            session.mixLength = end - start
                            playhead = min(playhead, end - start)
                            deck.rewind()
                        }, onEnd = { session.scheduleSave() })
                        BasicText(
                            tr("Tire les deux bords pour couper le début et la fin."),
                            style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.5f)),
                        )
                    }
                }
            }
            // L'écoute.
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(50.dp).background(Color.White, CircleShape)
                            .clickable(role = Role.Button, onClickLabel = if (playing) tr("Pause") else tr("Écouter le morceau")) { playing = !playing },
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            rememberVectorPainter(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow), null,
                            colorFilter = ColorFilter.tint(StudioBlack), modifier = Modifier.size(22.dp),
                        )
                    }
                    BasicText(
                        "${songClock(playhead)} / ${songClock(length)}",
                        style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = Color.White),
                    )
                }
                ScrubBar(playhead, max(length, 0.1), Modifier.fillMaxWidth()) { time ->
                    playhead = time
                    deck.rewind()
                }
            }
            // Les couches.
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                StudioLabel(tr("Couches par-dessus"))
                layers.forEach { layer ->
                    Row(
                        Modifier.fillMaxWidth().background(Color.White.copy(alpha = 0.07f), RoundedCornerShape(12.dp))
                            .clickable(role = Role.Button, onClickLabel = tr("Régler cette couche")) { editing = layer.id }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            BasicText(
                                session.soundName(layer), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = Color.White),
                            )
                            BasicText(
                                tr("entre à %1\$s · volume %2\$s", songClock(layer.start), layer.volume),
                                style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.6f)),
                            )
                        }
                        MiniWave(layer.fileId, modifier = Modifier.width(70.dp).height(24.dp))
                        BasicText("›", style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = Color.White.copy(alpha = 0.4f)))
                    }
                }
                if (preparing) {
                    BasicText(
                        tr("Préparation du son…"), style = DinizTextStyles.ui(DinizFontSize.body).copy(color = Color.White.copy(alpha = 0.7f)),
                        modifier = Modifier.heightIn(min = 44.dp),
                    )
                }
                StudioAction("+ " + tr("Ajouter une couche"), primary = true) {
                    stop()
                    picking = true
                }
                if (layers.isEmpty()) {
                    BasicText(
                        tr("Une voix, un instrument, un bruit : posés par-dessus le morceau, à l'instant choisi."),
                        style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.5f)),
                    )
                }
            }
        }
    }
    if (picking) {
        LibraryPickerDialog(session.center, onClose = { picking = false }, onPickSound = { card ->
            picking = false
            val piece = session.addReusedSound(card, layerStart)
            fitLayer(piece.id)
            editing = piece.id
        }, onFiles = {
            picking = false
            pickFile.launch(arrayOf("audio/*"))
        }) { track ->
            picking = false
            val piece = session.addLibrarySound(track, layerStart)
            fitLayer(piece.id)
            editing = piece.id
        }
    }
    editing?.let { id -> LayerSheet(session, id, length) { editing = null } }
}

/** Une couche : quand elle entre, son volume, ses fondus, et quel passage de son fichier on entend. */
@Composable
private fun LayerSheet(session: StudioSession, layerId: String, songLength: Double, onClose: () -> Unit) {
    val layer = session.sounds.firstOrNull { it.id == layerId }
    fun update(change: (StudioSoundPiece) -> StudioSoundPiece) {
        session.sounds = session.sounds.map { if (it.id == layerId) change(it) else it }
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        // Un réglage du morceau en cours de création : jamais refermé de lui-même.
        DinizLayerEffect(DinizLayer.WORK, onClose)
        Column(
            Modifier.fillMaxSize().background(Color(0xFF141416)).statusBarsPadding().navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            StudioBar(tr("Retirer"), layer?.let { session.soundName(it) } ?: tr("Couche"), "OK", onLeading = {
                session.sounds = session.sounds.filterNot { it.id == layerId }
                session.scheduleSave()
                onClose()
            }, onTrailing = onClose)
            if (layer == null) return@Column
            val file = session.soundFileDuration(layer)
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = DinizSpacing.lg),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    StudioLabel(tr("Entre à %1\$s", songClock(layer.start)))
                    Wheel(tr("Entre à"), layer.start, 0.5, 0.0..max(songLength - 0.5, 0.0), songClock(layer.start), showsTitle = false) { start ->
                        val available = if (file > 0) file - layer.offset else layer.length
                        update { it.copy(start = start, length = max(min(available, songLength - start), 0.5)) }
                        session.scheduleSave()
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    StudioLabel(tr("Volume"))
                    StudioSlider(tr("Volume"), layer.volume.toFloat(), { value ->
                        update { it.copy(volume = value.roundToInt()) }
                        session.scheduleSave()
                    })
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    StudioLabel(tr("Fondus"))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0.0, 1.0, 2.0).forEach { value ->
                            TextChip(if (value == 0.0) tr("Sans") else "${value.toInt()} s", layer.fadeIn == value && layer.fadeOut == value) {
                                update { it.copy(fadeIn = value, fadeOut = value) }
                                session.scheduleSave()
                            }
                        }
                    }
                }
                if (file > layer.length + 0.5) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        StudioLabel(tr("Passage · %1\$s → %2\$s", songClock(layer.offset), songClock(layer.offset + layer.length)))
                        Band(file, layer.length, layer.offset, onChange = { offset -> update { it.copy(offset = offset) } }, onRelease = { session.scheduleSave() })
                    }
                }
            }
        }
    }
}

/** Le fichier entier en barres, et la partie gardée entre deux poignées blanches qu'on tire : le début, la fin. */
@Composable
private fun TrimBand(total: Double, start: Double, end: Double, onChange: (Double, Double) -> Unit, onEnd: () -> Unit) {
    val change by rememberUpdatedState(onChange)
    val release by rememberUpdatedState(onEnd)
    val latestStart by rememberUpdatedState(start)
    val latestEnd by rememberUpdatedState(end)
    val full = max(total, 0.1)
    BoxWithConstraints(
        Modifier.fillMaxWidth().height(64.dp)
            .semantics { contentDescription = tr("Le morceau gardé, de %1\$s à %2\$s", songClock(start), songClock(end)) },
    ) {
        val width = maxWidth
        val widthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val x0 = width * (start / full).toFloat()
        val x1 = width * (end / full).toFloat()
        MiniWave(null, 4.dp, Modifier.fillMaxSize().alpha(0.5f))
        Box(Modifier.width(x0).fillMaxHeight().background(Color.Black.copy(alpha = 0.55f)))
        Box(Modifier.offset(x = x1).width((width - x1).coerceAtLeast(0.dp)).fillMaxHeight().background(Color.Black.copy(alpha = 0.55f)))
        Box(Modifier.offset(x = x0).width((x1 - x0).coerceAtLeast(12.dp)).fillMaxHeight().border(2.5.dp, Color.White, RoundedCornerShape(8.dp)))
        listOf(true, false).forEach { leading ->
            Box(
                Modifier.offset(x = (if (leading) x0 else x1) - 11.dp).width(22.dp).fillMaxHeight()
                    .pointerInput(full, widthPx, leading) {
                        var fromStart = 0.0
                        var fromEnd = 0.0
                        var moved = 0f
                        detectHorizontalDragGestures(
                            onDragStart = {
                                fromStart = latestStart
                                fromEnd = latestEnd
                                moved = 0f
                            },
                            onDragEnd = { release() },
                        ) { c, amount ->
                            c.consume()
                            moved += amount
                            val delta = moved / widthPx * full
                            if (leading) {
                                change(tenth((fromStart + delta).coerceIn(0.0, fromEnd - 1)), fromEnd)
                            } else {
                                change(fromStart, tenth((fromEnd + delta).coerceIn(fromStart + 1, total)))
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.width(10.dp).fillMaxHeight().background(Color.White, RoundedCornerShape(3.dp)), contentAlignment = Alignment.Center) {
                    Box(Modifier.width(2.dp).height(16.dp).background(StudioBlack.copy(alpha = 0.5f), CircleShape))
                }
            }
        }
    }
}

/** Une petite onde dessinée : la même pour un même fichier. */
@Composable
private fun MiniWave(seed: String?, spacing: Dp = 3.dp, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val step = spacing.toPx()
        var hash = seed?.hashCode() ?: 0
        var x = 0f
        var k = 0
        while (x < size.width) {
            val value = if (seed == null) {
                0.3f + 0.7f * kotlin.math.abs(kotlin.math.sin(k * 0.55) * kotlin.math.cos(k * 0.21)).toFloat()
            } else {
                hash = hash * 1103515245 + 12345
                0.25f + 0.6f * ((hash ushr 16) and 0xFF) / 255f
            }
            val h = size.height * value
            drawRoundRect(
                Color.White.copy(alpha = 0.55f), topLeft = Offset(x, (size.height - h) / 2), size = Size(1.6.dp.toPx(), h),
                cornerRadius = CornerRadius(0.8.dp.toPx()),
            )
            x += step
            k++
        }
    }
}

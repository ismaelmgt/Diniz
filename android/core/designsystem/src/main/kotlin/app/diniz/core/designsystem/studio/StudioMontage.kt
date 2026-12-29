package app.diniz.core.designsystem.studio

import app.diniz.core.designsystem.i18n.localNumber
import app.diniz.core.designsystem.i18n.localPercent
import app.diniz.core.designsystem.i18n.localSpeed
import android.content.Context
import app.diniz.core.designsystem.i18n.DinizFixedLayout
import app.diniz.core.domain.tr
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FilterCenterFocus
import androidx.compose.material.icons.outlined.FirstPage
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.KeyboardDoubleArrowLeft
import androidx.compose.material.icons.outlined.KeyboardDoubleArrowRight
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.OpenWith
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.RotateLeft
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.diniz.core.designsystem.component.TextLayerView
import app.diniz.core.designsystem.component.displayedRect
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.domain.TextFont
import app.diniz.core.domain.TextLayer
import app.diniz.core.domain.TextStyle
import java.util.Locale
import java.util.UUID
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Ce qui est choisi dans le montage : une prise, un élément par-dessus, un texte, ou un morceau de son. */
private sealed interface MontageSelection {
    data class Clip(val id: String) : MontageSelection
    data class Layer(val id: String) : MontageSelection
    data class Text(val id: String) : MontageSelection
    data class Sound(val id: String) : MontageSelection
}

/** Un outil ouvert en mode, avec ses réglages fins ; « Annuler » revient à l'état d'avant. */
private enum class MontageMode(val title: String) {
    TRIM(tr("Rogner")), DURATION(tr("Durée")), SPEED(tr("Vitesse")), VOLUME(tr("Volume et fondus")), PLACE(tr("Placer")), STYLE(tr("Style")),
    PASSAGE(tr("Passage")), LENGTH(tr("Durée du son")),
}

private data class MontageWriting(val layerId: String?, val layer: TextLayer)

private const val FRAME_ASPECT = 9.0 / 16.0
private val TRACK = 26.dp
/** La piste des prises, la plus grande : on y lit les images du film. */
private val CLIP = 46.dp
private val GAP = 5.dp
private val RULER = 20.dp
private val VIDEO_COLOR = Color(0xFF7A5B4F)
private val PHOTO_COLOR = Color(0xFF5F6B7A)
private val LAYER_COLOR = Color(0xFF4F6B5B)
private val TEXT_COLOR = Color(0xFF5B5F7A)
/** Une piste Son : assez haute pour lire son onde, ses fondus et sa ligne de volume. */
private val SOUND = 38.dp
/** La couleur de chaque piste Son, la même dans le mixeur (comme l'iPhone). */
private val LANE_COLORS = listOf(
    Color(0xFF2E3A7A), Color(0xFF346E58), Color(0xFF7A3E62), Color(0xFF6E5A2E),
    Color(0xFF2E6670), Color(0xFF5B3E7A), Color(0xFF7A4A2E), Color(0xFF3E5A7A),
)
private fun laneColor(lane: Int) = LANE_COLORS[Math.floorMod(lane, LANE_COLORS.size)]
private val FADER_YELLOW = Color(0xFFFFD66B)

/** Une valeur ramenée entre deux bornes, même quand la borne haute passe sous la basse (elle gagne alors la basse). */
private fun Double.within(low: Double, high: Double): Double = if (high < low) low else coerceIn(low, high)

/**
 * L'état du montage à l'écran et ses gestes : la tête de lecture, le zoom, ce qui est choisi, le mode ouvert, ce qu'on
 * porte depuis le portefeuille. Le montage lui-même (prises, éléments, textes, sons) vit dans la session.
 */
private class MontageEditor(val session: StudioSession) {
    /** Des pistes Son seules : ni prise, ni élément, ni texte ; la durée se règle à la seconde près. */
    var soundOnly = false
    /** Ce qu'on entend pendant la lecture : la barre de lecture le recale quand on saute ailleurs. */
    var deck: SoundDeck? = null
    var playhead by mutableDoubleStateOf(0.0)
    var playing by mutableStateOf(false)
    /** Le zoom de la frise : combien de dp pour une seconde. */
    var pps by mutableFloatStateOf(36f)
    var selection by mutableStateOf<MontageSelection?>(null)
    var mode by mutableStateOf<MontageMode?>(null)
    /** Placer : le sous-outil « Précis ». */
    var fine by mutableStateOf(false)
    var snaps by mutableStateOf(true)
    var writing by mutableStateOf<MontageWriting?>(null)
    /** « Son » touché : la bibliothèque libre ou mes fichiers ? */
    var pickingLibrary by mutableStateOf(false)
    /** Le mixeur ouvert. */
    var mixing by mutableStateOf(false)
    /** « S » : la piste écoutée seule ; un réglage d'écoute, jamais gardé dans le brouillon. */
    var soloLane by mutableStateOf<Int?>(null)
    var bubble by mutableStateOf<String?>(null)
    var lifted by mutableStateOf<String?>(null)
    var liftOffset by mutableFloatStateOf(0f)
    var density = 1f
    /** Pour les bulles qui s'effacent seules. */
    lateinit var scope: kotlinx.coroutines.CoroutineScope
    /** Une légère vibration : un bord vient de s'aimanter. */
    var onSnap: () -> Unit = {}
    var modeStart: StudioSession.MontageSnapshot? = null
        private set
    /**
     * Rogner, Durée, Vitesse : l'état d'où ce qui est posé suit les prises, en direct. C'est l'entrée dans l'outil ; une
     * coupe (« Couper ici ») ne déplace rien et devient le nouveau point de départ (ses deux moitiés sont deux prises).
     */
    var liveBase: StudioSession.MontageSnapshot? = null
        private set
    /** L'état du début du geste en cours ; observé : au lâcher, les rangées se refont. */
    private var base by mutableStateOf<StudioSession.MontageSnapshot?>(null)
    /**
     * Un son glissé vers une autre piste : il reste dans sa rangée jusqu'au lâcher et n'est que décalé à l'écran (de
     * `second` pistes) ; changer de rangée en plein geste retirerait son bloc et couperait le geste.
     */
    var laneShift by mutableStateOf<Pair<String, Int>?>(null)
        private set
    /** Le repère où un bord vient de s'aimanter : la vibration ne joue qu'une fois par repère. */
    private var lastSnap: Double? = null

    /** Un morceau publié seul : il dure jusqu'à la fin de son dernier son. */
    val isSong: Boolean get() = soundOnly && session.isTrack
    /** La longueur de la frise : pour un morceau, sa durée et trente secondes de place après, pour y poser d'autres sons. */
    val total: Double
        get() = when {
            !soundOnly -> session.montageDuration
            isSong -> min(session.mixMaxLength, session.mixLength + 30)
            else -> session.mixLength
        }
    /** Où la lecture s'arrête : la fin du montage, ou celle du son. */
    val playEnd: Double get() = if (soundOnly) session.mixLength else total
    val ppsPx: Float get() = pps * density

    // Pendant un geste, chaque bloc garde la rangée qu'il avait au début du geste (un élément glissé sur un autre ne
    // change pas de rangée sous le doigt) ; le rangement se refait au lâcher.
    val layerLanes: List<List<StudioLayer>>
        get() = pack(session.layers, { it.start }, { it.end }, base?.layers, { it.id })
    /** Les pistes Son, chacune à sa place (le mixeur les règle une à une) ; des pistes Son seules en montrent toujours une. */
    val soundLanes: List<List<StudioSoundPiece>>
        get() {
            val top = session.sounds.maxOfOrNull { it.lane } ?: return if (soundOnly) listOf(emptyList()) else emptyList()
            // Pendant qu'on glisse un son vers une autre piste : une piste vide de plus, en bas, où le poser.
            val shown = if (laneShift != null) min(top + 1, app.diniz.core.domain.Montage.SOUND_LANES - 1) else top
            return (0..shown).map { lane -> session.sounds.filter { it.lane == lane } }
        }

    /** Choisir un bloc ; pendant un mode, le choix reste celui du mode. */
    fun select(target: MontageSelection?) {
        if (mode != null) return
        playing = false
        selection = target
    }

    fun begin(target: MontageSelection) {
        if (base == null) {
            if (mode == null) session.checkpoint()
            base = session.montageSnapshot
        }
        if (selection != target) select(target)
    }

    /** Fin d'un geste : rien n'a changé, il ne laisse pas de trace dans « Annuler ». */
    fun end() {
        // Un son glissé vers une autre piste : il n'y passe qu'au lâcher, avant le rangement des pistes.
        laneShift?.let { (id, rows) ->
            updateSound(id) { it.copy(lane = (it.lane + rows).coerceIn(0, app.diniz.core.domain.Montage.SOUND_LANES - 1)) }
            laneShift = null
        }
        // Rien ne dépasse le film, et tout tombe sur une image (règle 4) ; les morceaux qui se croisent sur une piste se fondent.
        session.fitMontageToFilm()
        // Une piste ne joue pas plus de deux morceaux à la fois : celui qu'on vient de bouger cède la place.
        (selection as? MontageSelection.Sound)?.let { session.settleLanes(moved = it.id) }
        session.settleSoundFades()
        val before = base
        if (mode == null && before != null) {
            if (before == session.montageSnapshot) session.revert(before) else session.scheduleSave()
        }
        base = null
        lastSnap = null
        bubble = null
        closeGaps()
        fitMix()
    }

    /** La fin du son le plus long (une minute au plus) : après, il n'y a plus rien. */
    val longest: Double
        get() = minOf(Math.round((session.sounds.maxOfOrNull { it.end } ?: 1.0) * 10) / 10.0, session.mixMaxLength)

    /** La musique s'arrête avec le son le plus long ; raccourcie exprès, elle ne le dépasse jamais. */
    fun fitMix() {
        if (!soundOnly || session.sounds.isEmpty()) return
        if (!session.mixLengthPinned || session.mixLength > longest) session.mixLength = max(longest, 1.0)
        if (session.mixLength >= longest - 0.05) session.mixLengthPinned = false
        playhead = min(playhead, session.mixLength)
    }

    /** Un geste est en cours (le morceau ne se recale qu'une fois le doigt levé). */
    val isGesturing: Boolean get() = base != null

    /**
     * Le plus tard où peut commencer un son : dans un morceau, pas au-delà de la fin des autres (aucun son isolé loin
     * après un silence) ; ailleurs, avant la fin de la frise.
     */
    fun latestStart(id: String): Double {
        if (!isSong) return max(total - 0.2, 0.0)
        return session.sounds.filter { it.id != id }.maxOfOrNull { it.end } ?: 0.0
    }

    /**
     * Des pistes Son seules ne laissent aucun silence : chaque son reprend au plus tard là où finit ce qui joue avant lui
     * (un son peut toujours passer par-dessus un autre).
     */
    fun closeGaps() {
        if (!soundOnly) return
        var cursor = 0.0
        val moved = session.sounds.sortedBy { it.start }.associate { piece ->
            val start = if (piece.start > cursor + 0.01) cursor else piece.start
            cursor = max(cursor, start + piece.length)
            piece.id to start
        }
        if (moved.any { (id, start) -> session.sounds.first { it.id == id }.start != start }) {
            session.sounds = session.sounds.map { it.copy(start = moved[it.id] ?: it.start) }
        }
    }

    fun say(message: String) {
        bubble = message
        scope.launch {
            delay(1600)
            if (bubble == message) bubble = null
        }
    }

    /** Au-delà de ce que le serveur accepte : rien n'est ajouté, une bulle le dit. */
    fun full(count: Int, limit: Int, message: String): Boolean {
        if (count < limit) return false
        say(message)
        return true
    }

    fun clipsFull() = full(session.clips.size, MontageRules.MAX_CLIPS, tr("%1\$s prises au plus", MontageRules.MAX_CLIPS))
    fun layersFull() = full(session.layers.size, MontageRules.MAX_LAYERS, tr("%1\$s éléments par-dessus au plus", MontageRules.MAX_LAYERS))
    fun textsFull() = full(session.montageTexts.size, MontageRules.MAX_TEXTS, tr("%1\$s textes au plus", MontageRules.MAX_TEXTS))
    fun soundsFull() = full(session.sounds.size, MontageRules.MAX_SOUNDS, tr("%1\$s morceaux de son au plus", MontageRules.MAX_SOUNDS))

    /** L'identifiant de ce qui est choisi (prise, élément, texte ou son). */
    private val selectedId: String?
        get() = when (val chosen = selection) {
            is MontageSelection.Clip -> chosen.id
            is MontageSelection.Layer -> chosen.id
            is MontageSelection.Text -> chosen.id
            is MontageSelection.Sound -> chosen.id
            null -> null
        }

    /**
     * Un instant s'aimante au repère le plus proche (règle 7) : la tête de lecture, 0, la fin du film, les débuts des
     * prises, les bords des éléments, textes et sons, tels qu'au début du geste ; jamais les bords de ce qu'on tire. À 3
     * images près, ou 8 dp à l'écran quand on est loin ; le résultat tombe sur une image.
     */
    fun snapped(time: Double): Double {
        val ref = base ?: session.montageSnapshot
        val marks = MontageRules.marks(playhead, ref.clips, session::duration, MontageRules.Placed(ref.layers, ref.texts, ref.sounds), selectedId)
        val mark = if (snaps) MontageRules.nearest(time, marks, MontageRules.reach(pps)) else null
        if (mark == null) {
            lastSnap = null
            return MontageRules.onFrame(time)
        }
        if (lastSnap != mark) {
            lastSnap = mark
            onSnap()
        }
        return MontageRules.onFrame(mark)
    }

    fun updateLayer(id: String, change: (StudioLayer) -> StudioLayer) {
        val index = session.layers.indexOfFirst { it.id == id }
        if (index >= 0) session.layers[index] = change(session.layers[index])
    }

    fun updateText(id: String, change: (TextLayer) -> TextLayer) {
        session.montageTexts = session.montageTexts.map { if (it.id == id) change(it) else it }
    }

    fun updateSound(id: String, change: (StudioSoundPiece) -> StudioSoundPiece) {
        session.sounds = session.sounds.map { if (it.id == id) change(it) else it }
    }

    /**
     * Rogner une prise au doigt : depuis l'état du début du geste, à chaque mouvement ; la coupe tombe sur une image, et ce
     * qui est posé suit sa prise (règle 3). Tant que les prises ne sont pas toutes chargées, rien ne bouge.
     */
    fun resizeClip(id: String, dt: Double, leading: Boolean) {
        val before = base ?: return
        if (!session.montageIsLoaded) return
        val old = before.clips.firstOrNull { it.id == id } ?: return
        val index = session.clips.indexOfFirst { it.id == id }.takeIf { it >= 0 } ?: return
        val item = session.item(old.itemKey) ?: return
        val start = session.startOf(index)
        val clip = if (item.isVideo) {
            val duration = item.durationMs / 1000.0
            val end = if (old.edit.trimEnd > 0) old.edit.trimEnd else duration
            val edit = if (leading) {
                old.edit.copy(trimStart = (old.edit.trimStart + dt * old.edit.speed).within(0.0, max(end - 0.3, 0.0)))
            } else {
                val length = snapped(start + (end - old.edit.trimStart) / old.edit.speed + dt) - start
                old.edit.copy(trimEnd = (old.edit.trimStart + length * old.edit.speed).within(old.edit.trimStart + 0.3, duration))
            }
            old.copy(
                edit = edit.copy(
                    trimStart = MontageRules.onFrame(edit.trimStart),
                    trimEnd = if (edit.trimEnd > 0) MontageRules.onFrame(edit.trimEnd) else edit.trimEnd,
                ),
            )
        } else {
            val length = if (leading) old.photoDuration - dt else snapped(start + old.photoDuration + dt) - start
            old.copy(photoDuration = (Math.round(length * 10) / 10.0).within(0.5, 30.0))
        }
        session.clips[index] = clip
        session.settleMontage(before)
        bubble = preciseClock(session.duration(clip))
    }

    /** Tirer le bord d'un élément, d'un texte ou d'un son : son début ou sa fin (un son garde son passage du fichier). */
    fun moveEdge(target: MontageSelection, dt: Double, leading: Boolean) {
        val before = base ?: return
        val length = total
        when (target) {
            is MontageSelection.Layer -> {
                val old = before.layers.firstOrNull { it.id == target.id } ?: return
                updateLayer(target.id) {
                    if (leading) it.copy(start = snapped(old.start + dt).within(0.0, old.end - 0.2))
                    else it.copy(end = snapped(old.end + dt).within(old.start + 0.2, length))
                }
                session.layers.firstOrNull { it.id == target.id }?.let { bubble = "${preciseClock(it.start)} → ${preciseClock(it.end)}" }
            }
            is MontageSelection.Text -> {
                val old = before.texts.firstOrNull { it.id == target.id } ?: return
                val oldEnd = if (old.end > 0) old.end else length
                updateText(target.id) {
                    if (leading) it.copy(start = snapped(old.start + dt).within(0.0, oldEnd - 0.2), end = oldEnd)
                    else it.copy(end = snapped(oldEnd + dt).within(old.start + 0.2, length))
                }
                session.montageTexts.firstOrNull { it.id == target.id }?.let {
                    bubble = "${preciseClock(it.start)} → ${preciseClock(if (it.end > 0) it.end else length)}"
                }
            }
            is MontageSelection.Sound -> {
                val old = before.sounds.firstOrNull { it.id == target.id } ?: return
                val file = session.soundFileDuration(old)
                // Les voisins de piste : on ne les couvre que d'un fondu croisé.
                val (earliest, latest) = session.edgeBounds(old)
                updateSound(target.id) {
                    if (leading) {
                        // Le début avance ou recule dans le fichier : la fin reste en place.
                        val start = snapped(old.start + dt).within(maxOf(old.start - old.offset, 0.0, earliest), old.end - 0.2)
                        it.copy(start = start, offset = old.offset + (start - old.start), length = old.end - start)
                    } else {
                        // Des pistes Son seules : un son s'allonge jusqu'à une minute, la durée suit au lâcher.
                        var end = snapped(old.end + dt).within(old.start + 0.2, if (soundOnly) session.mixMaxLength else length)
                        if (file > 0) end = min(end, old.start + file - old.offset)
                        end = end.within(old.start + 0.2, latest)
                        it.copy(length = end - old.start)
                    }
                }
                session.sounds.firstOrNull { it.id == target.id }?.let { bubble = "${preciseClock(it.start)} → ${preciseClock(it.end)}" }
            }
            is MontageSelection.Clip -> Unit
        }
    }

    /**
     * Glisser un élément, un texte ou un son choisi : il se déplace dans le temps, sa durée ne change pas. Un son glissé de
     * [rows] pistes vers le bas (ou le haut) passe sur une autre piste du mixeur.
     */
    fun slide(target: MontageSelection, dt: Double, rows: Int = 0) {
        val before = base ?: return
        val length = total
        when (target) {
            is MontageSelection.Layer -> {
                val old = before.layers.firstOrNull { it.id == target.id } ?: return
                val span = old.end - old.start
                val start = snapped(old.start + dt).within(0.0, max(length - span, 0.0))
                updateLayer(target.id) { it.copy(start = start, end = start + span) }
                bubble = preciseClock(start)
            }
            is MontageSelection.Text -> {
                val old = before.texts.firstOrNull { it.id == target.id } ?: return
                val span = (if (old.end > 0) old.end else length) - old.start
                val start = snapped(old.start + dt).within(0.0, max(length - span, 0.0))
                updateText(target.id) { it.copy(start = start, end = start + span) }
                bubble = preciseClock(start)
            }
            is MontageSelection.Sound -> {
                val old = before.sounds.firstOrNull { it.id == target.id } ?: return
                val start = snapped(old.start + dt).within(0.0, latestStart(target.id))
                // Au plus une piste sous la dernière (la piste vide montrée pendant le geste) ; la piste ne change qu'au lâcher.
                val top = min((base?.sounds ?: session.sounds).maxOfOrNull { it.lane } ?: 0, app.diniz.core.domain.Montage.SOUND_LANES - 2) + 1
                val lane = (old.lane + rows).coerceIn(0, top)
                updateSound(target.id) { it.copy(start = start) }
                laneShift = if (lane != old.lane) target.id to (lane - old.lane) else null
                bubble = if (lane == old.lane) preciseClock(start) else tr("Piste %1\$s", lane + 1)
            }
            is MontageSelection.Clip -> Unit
        }
    }

    /** La ligne de volume du morceau choisi, tirée de [dy] px depuis le début du geste (vers le haut : plus fort). */
    fun dragVolume(id: String, dy: Float) {
        val old = base?.sounds?.firstOrNull { it.id == id } ?: return
        val height = SOUND.value * density
        val level = (old.volume - dy / height * 100).coerceIn(0f, 100f)
        updateSound(id) { it.copy(volume = level.roundToInt()) }
        bubble = localPercent(level.roundToInt() / 100.0)
    }

    /** Une pastille de fondu tirée de [dt] secondes vers l'intérieur du morceau ; dix secondes et la moitié au plus. */
    fun dragFade(id: String, dt: Double, leading: Boolean) {
        val old = base?.sounds?.firstOrNull { it.id == id } ?: return
        val limit = min(old.length / 2, MontageRules.MAX_FADE)
        if (leading) {
            session.chooseFade(id, fadeIn = MontageRules.onFrame(((old.chosenFadeIn ?: old.fadeIn) + dt).within(0.0, limit)))
        } else {
            session.chooseFade(id, fadeOut = MontageRules.onFrame(((old.chosenFadeOut ?: old.fadeOut) - dt).within(0.0, limit)))
        }
        session.sounds.firstOrNull { it.id == id }?.let {
            bubble = if (leading) tr("Fondu d'entrée %1\$s", preciseClock(it.fadeIn)) else tr("Fondu de sortie %1\$s", preciseClock(it.fadeOut))
        }
    }

    /** Un appui long sur une prise : elle se soulève et suit le doigt. */
    fun lift(id: String) {
        playing = false
        lifted = id
        selection = MontageSelection.Clip(id)
    }

    /** Lâchée : elle prend la place sous son milieu. */
    fun dropLifted(id: String) {
        val from = session.clips.indexOfFirst { it.id == id }
        val offset = liftOffset
        lifted = null
        liftOffset = 0f
        if (from < 0) return
        val middle = session.startOf(from) + session.duration(session.clips[from]) / 2 + offset / ppsPx
        var target = session.clips.lastIndex
        for (index in session.clips.indices) {
            if (middle < session.startOf(index) + session.duration(session.clips[index])) {
                target = index
                break
            }
        }
        if (target == from) return
        session.checkpoint()
        val before = session.montageSnapshot
        val moved = session.clips.removeAt(from)
        session.clips.add(target, moved)
        session.settleMontage(before)
        playhead = session.startOf(target)
        session.scheduleSave()
    }

    fun remove(change: () -> Unit) {
        session.checkpoint()
        change()
        selection = null
        session.scheduleSave()
    }

    /** Retirer une prise : ce qui était posé sur les suivantes recule avec elles. */
    fun removeClip(id: String) = remove {
        val before = session.montageSnapshot
        session.clips.removeAll { it.id == id }
        session.settleMontage(before)
    }

    fun duplicateClip(index: Int) {
        if (clipsFull()) return
        session.checkpoint()
        val before = session.montageSnapshot
        val source = session.clips[index]
        val copy = StudioClip(itemKey = source.itemKey, edit = source.edit, photoDuration = source.photoDuration)
        session.clips.add(index + 1, copy)
        session.settleMontage(before)
        select(MontageSelection.Clip(copy.id))
        session.scheduleSave()
    }

    fun duplicateLayer(id: String) {
        val source = session.layers.firstOrNull { it.id == id } ?: return
        if (layersFull()) return
        session.checkpoint()
        val span = source.end - source.start
        val start = min(source.end, max(total - span, 0.0))
        val copy = source.copy(id = UUID.randomUUID().toString(), start = start, end = start + span)
        session.layers.add(copy)
        select(MontageSelection.Layer(copy.id))
        session.scheduleSave()
    }

    fun duplicateText(id: String) {
        val source = session.montageTexts.firstOrNull { it.id == id } ?: return
        if (textsFull()) return
        session.checkpoint()
        val copy = source.copy(id = UUID.randomUUID().toString(), y = min(source.y + 0.08, 0.95))
        session.montageTexts = session.montageTexts + copy
        select(MontageSelection.Text(copy.id))
        session.scheduleSave()
    }

    fun duplicateSound(id: String) {
        val source = session.sounds.firstOrNull { it.id == id } ?: return
        if (soundsFull()) return
        session.checkpoint()
        val copy = source.copy(id = UUID.randomUUID().toString(), start = min(source.end, max(total - 0.2, 0.0)))
        session.sounds = session.sounds + copy
        session.fitMontageToFilm()
        session.settleSoundFades()
        select(MontageSelection.Sound(copy.id))
        session.scheduleSave()
    }

    /**
     * Les ciseaux : couper sous la tête de lecture ce qui est choisi (sans rien de choisi : la prise qui passe). Les deux
     * morceaux restent sur la piste, on retire ou déplace celui qu'on veut. Rend un message quand rien n'est coupé.
     */
    fun cut(): String? {
        playing = false
        val at = playhead
        when (val chosen = selection) {
            is MontageSelection.Clip -> return split(session.clips.indexOfFirst { it.id == chosen.id })
            null -> {
                if (!soundOnly) return session.clipAt(at)?.let { split(it.first) } ?: tr("Ajoute d'abord une prise")
                // Rien de choisi : le son qui passe sous la tête de lecture.
                val piece = session.sounds.firstOrNull { at > it.start + 0.1 && at < it.end - 0.1 } ?: return tr("Place la tête de lecture sur un son")
                selection = MontageSelection.Sound(piece.id)
                return cut()
            }
            is MontageSelection.Layer -> {
                val index = session.layers.indexOfFirst { it.id == chosen.id }.takeIf { it >= 0 } ?: return null
                val layer = session.layers[index]
                if (at <= layer.start + 0.1 || at >= layer.end - 0.1) return tr("Place la tête de lecture dans l'élément")
                if (layersFull()) return null
                session.checkpoint()
                val second = layer.copy(id = UUID.randomUUID().toString(), start = at)
                session.layers[index] = layer.copy(end = at)
                session.layers.add(index + 1, second)
                selection = MontageSelection.Layer(second.id)
            }
            is MontageSelection.Text -> {
                val text = session.montageTexts.firstOrNull { it.id == chosen.id } ?: return null
                val end = if (text.end > 0) text.end else total
                if (at <= text.start + 0.2 || at >= end - 0.2) return tr("Place la tête de lecture dans le texte")
                if (textsFull()) return null
                session.checkpoint()
                val second = text.copy(id = UUID.randomUUID().toString(), start = at, end = end)
                session.montageTexts = session.montageTexts.flatMap { if (it.id == text.id) listOf(it.copy(end = at), second) else listOf(it) }
                selection = MontageSelection.Text(second.id)
            }
            is MontageSelection.Sound -> {
                val piece = session.sounds.firstOrNull { it.id == chosen.id } ?: return null
                if (at <= piece.start + 0.1 || at >= piece.end - 0.1) return tr("Place la tête de lecture dans le son")
                if (soundsFull()) return null
                session.checkpoint()
                val second = piece.copy(
                    id = UUID.randomUUID().toString(), start = at, offset = piece.offset + (at - piece.start), length = piece.end - at, fadeIn = 0.0,
                    chosenFadeIn = 0.0,
                )
                session.sounds = session.sounds.flatMap {
                    if (it.id == piece.id) listOf(it.copy(length = at - piece.start, fadeOut = 0.0, chosenFadeOut = 0.0), second) else listOf(it)
                }
                session.settleSoundFades()
                selection = MontageSelection.Sound(second.id)
            }
        }
        session.scheduleSave()
        return null
    }

    /** Sépare la prise [index] sous la tête de lecture en deux prises ; rend un message quand c'est impossible. */
    fun split(index: Int): String? {
        if (index < 0) return null
        val (at, local) = session.clipAt(playhead) ?: return null
        val clip = session.clips[index]
        val length = session.duration(clip)
        if (at != index || local <= 0.05 || local >= length - 0.05) return tr("Place la tête de lecture dans la prise")
        if (clipsFull()) return null
        if (mode == null) session.checkpoint()
        val first: StudioClip
        val second: StudioClip
        if (session.item(clip.itemKey)?.isVideo == true) {
            val cut = MontageRules.onFrame(clip.edit.trimStart + local * clip.edit.speed)
            first = clip.copy(edit = clip.edit.copy(trimEnd = cut, fadeOut = 0.0))
            second = StudioClip(itemKey = clip.itemKey, edit = clip.edit.copy(trimStart = cut, fadeIn = 0.0), photoDuration = clip.photoDuration)
        } else {
            val cut = MontageRules.onFrame(local)
            first = clip.copy(photoDuration = cut)
            second = StudioClip(itemKey = clip.itemKey, edit = clip.edit, photoDuration = length - cut)
        }
        session.clips[index] = first
        session.clips.add(index + 1, second)
        selection = MontageSelection.Clip(second.id)
        if (mode == null) session.scheduleSave() else liveBase = session.montageSnapshot
        return null
    }

    /** Garde la prise à partir de la tête de lecture (« Garder l'après ») ou jusqu'à elle (« Garder l'avant »). */
    fun trim(index: Int, keepAfter: Boolean) {
        val (at, local) = session.clipAt(playhead) ?: return
        if (at != index) return
        val clip = session.clips[index]
        val length = session.duration(clip)
        if (local <= 0.05 || local >= length - 0.05) return
        session.clips[index] = if (session.item(clip.itemKey)?.isVideo == true) {
            val point = MontageRules.onFrame(clip.edit.trimStart + local * clip.edit.speed)
            clip.copy(edit = if (keepAfter) clip.edit.copy(trimStart = point) else clip.edit.copy(trimEnd = point))
        } else {
            val cut = MontageRules.onFrame(local)
            clip.copy(photoDuration = (if (keepAfter) length - cut else cut).coerceAtLeast(0.5))
        }
        if (keepAfter) playhead = session.startOf(index)
    }

    fun enter(new: MontageMode) {
        playing = false
        fine = false
        session.checkpoint()
        modeStart = session.montageSnapshot
        liveBase = modeStart
        mode = new
    }

    /** « Annuler » : le montage revient à l'état d'avant le mode. */
    fun cancelMode() {
        modeStart?.let { session.revert(it) }
        mode = null
        modeStart = null
        liveBase = null
        fine = false
    }

    /** « OK » : on garde les réglages (le mode n'a rien changé : pas de trace dans « Annuler »). */
    fun commitMode() {
        val start = modeStart
        if (start != null && start == session.montageSnapshot) session.revert(start) else session.scheduleSave()
        mode = null
        modeStart = null
        liveBase = null
        fine = false
    }

    fun startWriting(id: String? = null) {
        playing = false
        if (id == null && textsFull()) return
        val layer = id?.let { key -> session.montageTexts.firstOrNull { it.id == key } }
            ?: TextLayer(text = "", style = TextStyle.SIMPLE, y = 0.3, font = TextFont.SIMPLE)
        writing = MontageWriting(id, layer)
    }

    /** Annulé : rien ne change. Un nouveau texte commence sous la tête de lecture et dure trois secondes ; un texte vidé est retiré. */
    fun finishWriting(w: MontageWriting, result: TextEditResult?) {
        writing = null
        if (result == null) return
        val written = result.text.trim()
        val length = total
        fun TextLayer.styled() = copy(text = written, style = result.style, color = result.color, font = result.font, align = result.align, size = result.size)
        if (w.layerId != null) {
            session.checkpoint()
            if (written.isEmpty()) {
                session.montageTexts = session.montageTexts.filterNot { it.id == w.layerId }
                selection = null
            } else {
                updateText(w.layerId) { it.styled() }
            }
        } else if (written.isNotEmpty() && length > 0) {
            session.checkpoint()
            // Un nouveau texte couvre la prise sous la tête de lecture, du début à la fin de cette prise (il la suit ensuite).
            var start = playhead.within(0.0, max(length - 0.5, 0.0))
            var end = min(start + 3, max(length, start + 0.5))
            session.clipAt(playhead)?.let { (index, _) ->
                start = session.startOf(index)
                end = start + session.duration(session.clips[index])
            }
            val layer = w.layer.copy(id = UUID.randomUUID().toString(), start = start, end = end).styled()
            session.montageTexts = session.montageTexts + layer
            select(MontageSelection.Text(layer.id))
        } else {
            return
        }
        session.scheduleSave()
    }

    /** La place (centre, taille, angle) de l'élément ou du texte choisi. */
    val placement: StudioPlacement?
        get() = when (val chosen = selection) {
            is MontageSelection.Layer -> session.layers.firstOrNull { it.id == chosen.id }?.let { StudioPlacement(it.x, it.y, it.width, it.rotation) }
            is MontageSelection.Text -> session.montageTexts.firstOrNull { it.id == chosen.id }?.let { StudioPlacement(it.x, it.y, it.size, it.rotation) }
            else -> null
        }

    fun setPlacement(change: (StudioPlacement) -> StudioPlacement) {
        val placed = change(placement ?: return)
        when (val chosen = selection) {
            is MontageSelection.Layer -> updateLayer(chosen.id) {
                it.copy(x = placed.x.within(0.0, 1.0), y = placed.y.within(0.0, 1.0), width = placed.scale.within(0.05, 1.0), rotation = placed.rotation)
            }
            is MontageSelection.Text -> updateText(chosen.id) {
                it.copy(x = placed.x.within(0.0, 1.0), y = placed.y.within(0.0, 1.0), size = placed.scale.within(0.02, 0.4), rotation = placed.rotation)
            }
            else -> Unit
        }
    }

    /** La place d'avant le mode, pour « Tout remettre ». */
    val placementBefore: StudioPlacement?
        get() {
            val start = modeStart ?: return null
            return when (val chosen = selection) {
                is MontageSelection.Layer -> start.layers.firstOrNull { it.id == chosen.id }?.let { StudioPlacement(it.x, it.y, it.width, it.rotation) }
                is MontageSelection.Text -> start.texts.firstOrNull { it.id == chosen.id }?.let { StudioPlacement(it.x, it.y, it.size, it.rotation) }
                else -> null
            }
        }
}

/**
 * Range des blocs en pistes, comme [pack] ; [frozenOn] (l'état du début d'un geste) : chaque bloc garde la rangée qu'il y
 * avait, les nouveaux sont rangés après. `null` : tout est rangé à neuf.
 */
private fun <T> pack(items: List<T>, start: (T) -> Double, end: (T) -> Double, frozenOn: List<T>?, id: (T) -> String): List<List<T>> {
    if (frozenOn == null) return pack(items, start, end)
    val rows = pack(frozenOn, start, end)
    val rowOf = HashMap<String, Int>()
    rows.forEachIndexed { index, row -> row.forEach { rowOf[id(it)] = index } }
    val lanes = List(rows.size) { mutableListOf<T>() }
    val fresh = mutableListOf<T>()
    for (item in items) rowOf[id(item)]?.let { lanes[it].add(item) } ?: fresh.add(item)
    return lanes + pack(fresh, start, end)
}

/** Range des blocs qui durent un temps en pistes : deux qui se chevauchent vont sur deux pistes. */
private fun <T> pack(items: List<T>, start: (T) -> Double, end: (T) -> Double): List<List<T>> {
    val lanes = mutableListOf<MutableList<T>>()
    val ends = mutableListOf<Double>()
    for (item in items.sortedBy(start)) {
        val index = ends.indexOfFirst { it <= start(item) + 0.001 }
        if (index >= 0) {
            lanes[index].add(item)
            ends[index] = end(item)
        } else {
            lanes.add(mutableListOf(item))
            ends.add(end(item))
        }
    }
    return lanes
}

/**
 * Le montage : une seule vidéo verticale (9:16), montée sur des pistes sous une tête de lecture blanche.
 *
 * En bas, le portefeuille des médias choisis : on en fait glisser un sur une piste (les Prises se suivent ; Dessus, Texte
 * et Son ont autant de pistes qu'il en faut, toujours une vide de plus). Sur les pistes, au doigt : on fait glisser la
 * frise, on la pince pour zoomer, on tire les poignées d'un bloc choisi, on déplace une prise d'un appui long ; les
 * ciseaux coupent sous la tête de lecture, la piste reste. Sur l'aperçu, textes et éléments se manipulent comme dans une
 * story. Les outils fins s'ouvrent en mode. Annuler / Rétablir en haut. Le serveur assemble la vidéo à la publication.
 */
/**
 * [soundOnly] : des pistes Son seules (la musique des photos, ou un morceau publié seul) ; [nextWord] : « OK » (elles se
 * referment) ou « Suivant » (un morceau, vers son habillage).
 */
@Composable
internal fun MontageStep(session: StudioSession, onBack: () -> Unit, onNext: () -> Unit, soundOnly: Boolean = false, nextWord: String = "OK") {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val editor = remember(session) { MontageEditor(session) }
    editor.density = density.density
    editor.soundOnly = soundOnly
    editor.scope = scope
    val haptics = LocalHapticFeedback.current
    editor.onSnap = { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    // L'image de l'aperçu et les vignettes de la frise : la réserve d'images de toute l'app, en deux tailles.
    val frames = remember { MontageFrames(context, FrameSize.PREVIEW) }
    val stripFrames = remember { MontageFrames(context, FrameSize.THUMB) }
    DisposableEffect(Unit) { onDispose { scope.launch(kotlinx.coroutines.NonCancellable) { MontageFrameReserve.trim() } } }
    val palette = remember { textPalette(session.clips.firstOrNull()?.let { session.item(it.itemKey)?.preview }) }
    // Ce qu'on entend pendant la lecture.
    val deck = remember { SoundDeck(context) }
    editor.deck = deck
    DisposableEffect(deck) { onDispose { deck.stop() } }
    val total = editor.total
    if (editor.playhead > total) editor.playhead = total

    val pickSound = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val at = editor.playhead.within(0.0, max(editor.total - 0.5, 0.0))
            // Un long fichier met un instant à se préparer : on le dit.
            editor.bubble = tr("Préparation du son…")
            scope.launch {
                val piece = session.addMontageSound(uri, at)
                if (editor.bubble == tr("Préparation du son…")) editor.bubble = null
                piece?.let { editor.select(MontageSelection.Sound(it.id)) }
            }
        }
    }
    // Un son retiré, ajouté ou déplacé d'un outil : les trous se referment (pendant un geste, au lâcher).
    LaunchedEffect(session.sounds) {
        if (!editor.isGesturing) {
            editor.closeGaps()
            editor.fitMix()
        }
        if (editor.isSong) session.fitSongLength()
    }
    // À l'ouverture, dès que les prises sont chargées : un brouillon qui dépassait le film est remis dans ses bornes.
    val loaded = session.montageIsLoaded
    LaunchedEffect(loaded) {
        if (!loaded || soundOnly) return@LaunchedEffect
        val before = session.montageSnapshot
        session.fitMontageToFilm()
        if (session.montageSnapshot != before) session.scheduleSave()
    }
    // Rogner, Durée, Vitesse changent les prises : ce qui est posé suit, en direct, depuis l'état d'entrée dans l'outil.
    val liveMode = editor.mode?.takeIf { it == MontageMode.TRIM || it == MontageMode.DURATION || it == MontageMode.SPEED }
    LaunchedEffect(liveMode) {
        if (liveMode == null) return@LaunchedEffect
        snapshotFlow { session.clips.toList() }.drop(1).collect { editor.liveBase?.let(session::settleMontage) }
    }
    LaunchedEffect(editor.playing) {
        if (!editor.playing) return@LaunchedEffect
        if (editor.playhead >= editor.playEnd - 0.05) editor.playhead = 0.0
        // Le son du téléphone : pris une fois, maintenant ; repris par un appel ou une autre sortie, la lecture s'arrête.
        deck.start { editor.playing = false }
        var last = System.nanoTime()
        try {
            while (editor.playing) {
                delay(40)
                val now = System.nanoTime()
                editor.playhead = min(editor.playhead + (now - last) / 1e9, editor.playEnd)
                last = now
                // Les pistes Son s'entendent pendant la lecture, réglées par le mixeur, avec le son des prises (comme à la sortie).
                if (soundOnly) {
                    deck.sync(session.audibleSounds(editor.playhead, editor.soloLane, clipsSpeak = false), session.soundFiles, editor.playhead)
                } else {
                    // Le son des prises passé par sa ligne du mixeur, et faisant baisser les pistes réglées pour, comme au rendu.
                    val at = editor.playhead
                    val heard = session.heardMontage(at, editor.soloLane)
                    deck.sync(heard.pieces, heard.files, at, heard.rates)
                }
                if (editor.playhead >= editor.playEnd) editor.playing = false
            }
        } finally {
            deck.stop()
        }
    }
    val cut: () -> Unit = { editor.cut()?.let { editor.say(it) } }

    // Le temps va de gauche à droite dans toutes les langues : la table de montage ne se retourne pas.
    DinizFixedLayout {
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            MontageTopBar(editor, onBack, onNext, nextWord)
            // Les étapes restent visibles, même pendant un outil (comme sur l'iPhone).
            StudioSteps(StudioStep.SHAPE, isDuel = session.draft.battleId.isNotEmpty())
            // Un remix : à qui est l'original, et que son nom restera sur la publication.
            session.draft.remixOf?.let { app.diniz.core.designsystem.component.RemixMontageBanner(it) }
            // L'aperçu prend toute la place que laissent les pistes et les outils.
            if (soundOnly) SoundOnlyPreview(session, Modifier.weight(1f)) else MontagePreview(editor, frames, Modifier.weight(1f))
            PlayRow(editor)
            // Une seule piste de prises, les pistes Son dessous : de quoi monter sans se perdre dans les pistes.
            if (!soundOnly) {
                BasicText(
                    tr("Maintiens une prise et glisse pour l'ordre"),
                    style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.55f)),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = DinizSpacing.lg),
                )
            }
            Timeline(editor, stripFrames)
            val mode = editor.mode
            when {
                mode != null -> ModePanel(editor, mode, frames, palette, cut)
                else -> {
                    // On sait toujours ce qui est choisi : son nom et sa durée, et « OK » pour revenir aux outils de départ.
                    if (editor.selection != null) SelectionBar(editor)
                    Tools(editor, cut) { pickSound.launch(arrayOf("audio/*")) }
                }
            }
            Spacer(Modifier.height(DinizSpacing.sm))
        }
    }
    }
    if (editor.pickingLibrary) {
        LibraryPickerDialog(session.center, onClose = { editor.pickingLibrary = false }, onPickSound = { card ->
            editor.pickingLibrary = false
            val piece = session.addReusedSound(card, editor.playhead.within(0.0, max(editor.total - 0.5, 0.0)))
            editor.select(MontageSelection.Sound(piece.id))
        }, onFiles = {
            editor.pickingLibrary = false
            pickSound.launch(arrayOf("audio/*"))
        }) { track ->
            editor.pickingLibrary = false
            val piece = session.addLibrarySound(track, editor.playhead.within(0.0, max(editor.total - 0.5, 0.0)))
            editor.select(MontageSelection.Sound(piece.id))
        }
    }
    editor.writing?.let { w -> TextEditorDialog(w.layer, palette) { editor.finishWriting(w, it) } }
    if (editor.mixing) {
        StudioMixerSheet(session, editor.soloLane, onSolo = { editor.soloLane = it }) {
            editor.mixing = false
            session.scheduleSave()
        }
    }
}

// ─── En haut ───

@Composable
private fun MontageTopBar(editor: MontageEditor, onBack: () -> Unit, onNext: () -> Unit, nextWord: String) {
    val mode = editor.mode
    val session = editor.session
    if (mode != null) {
        if (mode == MontageMode.PLACE && editor.fine) {
            StudioBar("‹ " + tr("Placer"), tr("Précis"), "OK", onLeading = { editor.fine = false }, onTrailing = editor::commitMode)
        } else {
            StudioBar(tr("Annuler"), mode.title, "OK", onLeading = editor::cancelMode, onTrailing = editor::commitMode)
        }
        return
    }
    val ready = if (editor.soundOnly) session.sounds.isNotEmpty() else session.clips.isNotEmpty()
    StudioBarLayout(
        leading = {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                BasicText(
                    "‹", style = DinizTextStyles.ui(24.sp).copy(color = Color.White.copy(alpha = 0.8f)),
                    modifier = Modifier.clickable(role = Role.Button, onClickLabel = tr("Revenir aux médias"), onClick = onBack).padding(vertical = 8.dp, horizontal = 4.dp),
                )
                Glyph(Icons.AutoMirrored.Outlined.Undo, tr("Annuler"), enabled = session.undoStack.isNotEmpty()) { session.undo() }
                Glyph(Icons.AutoMirrored.Outlined.Redo, tr("Rétablir"), enabled = session.redoStack.isNotEmpty()) { session.redo() }
            }
        },
        title = "${if (editor.soundOnly) tr("Pistes son") else tr("Montage")} · ${clock(editor.playEnd)}",
    ) {
        BasicText(
            if (editor.soundOnly) nextWord else tr("Suivant"), style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = Color.White.copy(alpha = if (ready) 1f else 0.35f)),
            modifier = Modifier.clickable(enabled = ready, role = Role.Button, onClick = onNext).padding(vertical = 10.dp, horizontal = StudioBarTouch),
        )
    }
}

@Composable
private fun Glyph(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Image(
        rememberVectorPainter(icon), label, colorFilter = ColorFilter.tint(Color.White.copy(alpha = if (enabled) 1f else 0.35f)),
        modifier = Modifier.size(36.dp).clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(7.dp),
    )
}

// ─── L'aperçu ───

/** L'aperçu : la prise qui passe, puis les éléments et les textes, qu'on manipule comme dans une story. */
/**
 * Des pistes Son seules : la photo sur laquelle la musique jouera, la page du texte qu'elle accompagne (ou une note, pour
 * un morceau sans photo).
 */
@Composable
private fun SoundOnlyPreview(session: StudioSession, modifier: Modifier) {
    Box(modifier.fillMaxWidth().heightIn(min = 120.dp).padding(horizontal = DinizSpacing.lg), contentAlignment = Alignment.Center) {
        val image = session.current?.preview
        val page = session.draft.page
        if (page != null) {
            StudioPagePreview(page, "", compact = true, Modifier.fillMaxHeight().aspectRatio(4f / 5f).clip(RoundedCornerShape(10.dp)))
        } else if (image != null) {
            Image(image.asImageBitmap(), null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)))
        } else {
            Image(rememberVectorPainter(Icons.Outlined.MusicNote), null, colorFilter = ColorFilter.tint(Color.White.copy(alpha = 0.5f)), modifier = Modifier.size(40.dp))
        }
    }
}

@Composable
private fun MontagePreview(editor: MontageEditor, frames: MontageFrames, modifier: Modifier = Modifier) {
    val session = editor.session
    BoxWithConstraints(modifier.fillMaxWidth().heightIn(min = 180.dp), contentAlignment = Alignment.Center) {
        val density = LocalDensity.current
        val box = with(density) { displayedRect(FRAME_ASPECT, maxWidth.toPx(), maxHeight.toPx(), fills = false) }
        val boxW = with(density) { box.width.toDp() }
        val boxH = with(density) { box.height.toDp() }
        Box(Modifier.size(boxW, boxH).clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.06f))) {
            FrameAt(session, editor.total, frames, editor.playhead, ContentScale.Fit, Modifier.fillMaxSize())
            val at = editor.playhead
            val layers = session.layers.filter { at >= it.start && at < it.end }
            val chosen = editor.selection
            val texts = session.montageTexts.filter { it.isVisible(at) || (chosen as? MontageSelection.Text)?.id == it.id }
            val items = layers.map { ManipItem("l:${it.id}", StudioPlacement(it.x, it.y, it.width, it.rotation), 0.05..1.0) } +
                texts.map { ManipItem("t:${it.id}", StudioPlacement(it.x, it.y, it.size, it.rotation), 0.02..0.4) }
            val selectedKey = when (chosen) {
                is MontageSelection.Layer -> "l:${chosen.id}"
                is MontageSelection.Text -> "t:${chosen.id}"
                else -> null
            }
            ManipulationCanvas(
                items = items,
                rect = Rect(0f, 0f, box.width, box.height),
                selected = selectedKey,
                enabled = editor.mode == null || editor.mode == MontageMode.PLACE,
                snaps = editor.snaps,
                onSelect = { key ->
                    when {
                        key == null -> editor.select(null)
                        key.startsWith("l:") -> editor.select(MontageSelection.Layer(key.drop(2)))
                        else -> editor.select(MontageSelection.Text(key.drop(2)))
                    }
                },
                onTapSelected = { key -> if (key.startsWith("t:") && editor.mode == null) editor.startWriting(key.drop(2)) },
                onCommit = { key, placed ->
                    if (editor.mode == null) session.checkpoint()
                    if (key.startsWith("l:")) {
                        editor.updateLayer(key.drop(2)) { it.copy(x = placed.x, y = placed.y, width = placed.scale, rotation = placed.rotation) }
                    } else {
                        editor.updateText(key.drop(2)) { it.copy(x = placed.x, y = placed.y, size = placed.scale, rotation = placed.rotation) }
                    }
                    session.scheduleSave()
                },
                onDelete = { key ->
                    val id = key.drop(2)
                    editor.remove {
                        if (key.startsWith("l:")) session.layers.removeAll { it.id == id }
                        else session.montageTexts = session.montageTexts.filterNot { it.id == id }
                    }
                },
            ) { key, scale ->
                val id = key.drop(2)
                if (key.startsWith("l:")) {
                    val image = session.layers.firstOrNull { it.id == id }?.let { session.item(it.itemKey)?.preview }
                    Box(Modifier.width(boxW * scale.toFloat())) {
                        if (image != null) Image(remember(image) { image.asImageBitmap() }, null, contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxWidth())
                        else Box(Modifier.fillMaxWidth().height(60.dp).background(Color.White.copy(alpha = 0.2f)))
                    }
                } else {
                    session.montageTexts.firstOrNull { it.id == id }?.let { TextLayerView(it.copy(size = scale, rotation = 0.0), boxW) }
                }
            }
        }
    }
}

/** L'image du montage à un instant : la prise qui passe, à son moment ; une vidéo, l'image tirée à cet instant. */
@Composable
private fun FrameAt(session: StudioSession, total: Double, frames: MontageFrames, time: Double, scale: ContentScale, modifier: Modifier) {
    val found = if (time < 0 || time > total) null else session.clipAt(time)
    if (found == null) {
        Box(modifier.background(Color.White.copy(alpha = 0.06f)))
        return
    }
    val (index, local) = found
    val clip = session.clips[index]
    val item = session.item(clip.itemKey) ?: return
    val uri = item.videoUri
    if (item.isVideo && uri != null) {
        val at = clip.edit.trimStart + local * clip.edit.speed
        var shown by remember(item.key) { mutableStateOf(item.preview) }
        LaunchedEffect(uri, frames.slot(at)) { frames.load(uri, at)?.let { shown = it } }
        (frames.cached(uri, at) ?: shown)?.let { Image(remember(it) { it.asImageBitmap() }, null, contentScale = scale, modifier = modifier) }
    } else {
        item.preview?.let { Image(it.asImageBitmap(), null, contentScale = scale, modifier = modifier) }
    }
}

/**
 * Un montage lu dans l'aperçu avant publication (C15) : la prise sous la tête de lecture, ce qui est posé par-dessus, les
 * textes de cet instant et les pistes Son, en boucle du début à la fin, comme dans le fil.
 */
@Composable
internal fun MontagePlayback(session: StudioSession, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val frames = remember { MontageFrames(context, FrameSize.PREVIEW) }
    val deck = remember { SoundDeck(context) }
    DisposableEffect(deck) { onDispose { deck.stop() } }
    var playhead by remember { mutableDoubleStateOf(0.0) }
    LaunchedEffect(session) {
        // Le son du téléphone : pris une fois, à l'ouverture de l'aperçu ; repris par un appel, l'aperçu se tait.
        deck.start {}
        var last = System.nanoTime()
        try {
            while (true) {
                delay(40)
                val now = System.nanoTime()
                val total = session.montageDuration
                if (total <= 0) {
                    last = now
                    continue
                }
                playhead += (now - last) / 1e9
                last = now
                if (playhead >= total) {
                    // En boucle, comme dans le fil.
                    playhead = 0.0
                    deck.rewind()
                }
                // Les pistes Son réglées par le mixeur, avec le son des prises à leur vitesse (comme à la sortie).
                val at = playhead
                val heard = session.heardMontage(at, solo = null)
                deck.sync(heard.pieces, heard.files, at, heard.rates)
            }
        } finally {
            deck.stop()
        }
    }
    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val density = LocalDensity.current
        val box = with(density) { displayedRect(FRAME_ASPECT, maxWidth.toPx(), maxHeight.toPx(), fills = false) }
        val boxW = with(density) { box.width.toDp() }
        val boxH = with(density) { box.height.toDp() }
        val at = playhead
        Box(Modifier.size(boxW, boxH).clipToBounds()) {
            FrameAt(session, session.montageDuration, frames, at, ContentScale.Crop, Modifier.fillMaxSize())
            val layers = session.layers.filter { at >= it.start && at < it.end }
            if (layers.isNotEmpty()) {
                ManipulationCanvas(
                    items = layers.map { ManipItem(it.id, StudioPlacement(it.x, it.y, it.width, it.rotation), 0.05..1.0) },
                    rect = Rect(0f, 0f, box.width, box.height),
                    selected = null, enabled = false, snaps = false,
                    onSelect = {}, onTapSelected = {}, onCommit = { _, _ -> }, onDelete = {},
                ) { id, scale ->
                    val image = session.layers.firstOrNull { it.id == id }?.let { session.item(it.itemKey)?.preview }
                    if (image != null) {
                        Image(remember(image) { image.asImageBitmap() }, null, contentScale = ContentScale.FillWidth, modifier = Modifier.width(boxW * scale.toFloat()))
                    }
                }
            }
            TextCanvas(session.montageTexts, FRAME_ASPECT, editing = false, selection = null, onSelect = {}, onChange = {}, onEdit = {}, time = at)
        }
    }
}

/** ▶/⏸, l'instant, la barre de lecture qu'on fait glisser pour revenir en arrière ou avancer, la durée. */
@Composable
private fun PlayRow(editor: MontageEditor) {
    Box(Modifier.fillMaxWidth().padding(horizontal = DinizSpacing.lg)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Image(
                rememberVectorPainter(if (editor.playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow),
                if (editor.playing) tr("Pause") else if (editor.soundOnly) tr("Écouter les pistes") else tr("Lire le montage"),
                colorFilter = ColorFilter.tint(Color.White),
                modifier = Modifier.size(36.dp, 30.dp).clickable(role = Role.Button) { editor.playing = !editor.playing },
            )
            BasicText(preciseClock(editor.playhead), style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.SemiBold).copy(color = Color.White))
            ScrubBar(editor.playhead, editor.total, Modifier.weight(1f)) { time ->
                editor.playhead = time
                // Les sons reprennent au nouvel endroit.
                editor.deck?.rewind()
            }
            BasicText(clock(editor.playEnd), style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.5f)))
        }
        editor.bubble?.let {
            BasicText(
                it, style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.SemiBold).copy(color = StudioBlack),
                modifier = Modifier.align(Alignment.Center).background(Color.White, CircleShape).padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
    }
}

/** Une barre de lecture qu'on touche ou fait glisser au doigt : la tête de lecture y va (revenir en arrière, avancer). */
@Composable
internal fun ScrubBar(value: Double, total: Double, modifier: Modifier, onScrub: (Double) -> Unit) {
    val scrub by rememberUpdatedState(onScrub)
    val length by rememberUpdatedState(total)
    val progress = if (total > 0) (value / total).coerceIn(0.0, 1.0).toFloat() else 0f
    Canvas(
        modifier.height(30.dp)
            .semantics { contentDescription = tr("Position de lecture, %1\$s sur %2\$s", clock(value), clock(total)) }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    scrub((down.position.x / size.width).coerceIn(0f, 1f) * length)
                    do {
                        val event = awaitPointerEvent()
                        event.changes.forEach { change ->
                            change.consume()
                            scrub((change.position.x / size.width).coerceIn(0f, 1f) * length)
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
    ) {
        val y = size.height / 2
        val bar = 4.dp.toPx()
        drawRoundRect(Color.White.copy(alpha = 0.22f), Offset(0f, y - bar / 2), Size(size.width, bar), CornerRadius(bar / 2))
        drawRoundRect(Color.White, Offset(0f, y - bar / 2), Size(size.width * progress, bar), CornerRadius(bar / 2))
        drawCircle(Color.White, radius = 7.dp.toPx(), center = Offset(size.width * progress, y))
    }
}

// ─── Les pistes ───

/**
 * La frise (planche M1) : la tête de lecture reste au milieu, c'est le film qui glisse dessous. On la fait glisser (même
 * sur une prise : seul l'appui long la soulève), on la pince pour zoomer. Les pistes vides n'apparaissent que pendant
 * qu'on porte une carte du portefeuille.
 */
@Composable
private fun Timeline(editor: MontageEditor, frames: MontageFrames) {
    val session = editor.session
    val total = editor.total
    // Un ancien brouillon qui a des éléments par-dessus les montre encore, pour pouvoir les retirer ; on n'en pose plus.
    // Les textes se touchent sur l'image : ils n'ont pas de piste.
    val dessus = if (editor.soundOnly || session.layers.isEmpty()) emptyList() else editor.layerLanes
    val textes = emptyList<List<TextLayer>>()
    val sons = editor.soundLanes
    val rows = dessus.size + textes.size
    BoxWithConstraints(
        Modifier.fillMaxWidth()
            .height(RULER + GAP + (TRACK + GAP) * rows + (SOUND + GAP) * sons.size + if (editor.soundOnly) 0.dp else CLIP + GAP)
            .clipToBounds()
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    // Une prise soulevée (appui long) se déplace : le film ne défile pas sous elle.
                    if (editor.lifted != null) return@detectTransformGestures
                    editor.playing = false
                    if (zoom != 1f) editor.pps = (editor.pps * zoom).coerceIn(8f, 240f)
                    editor.playhead = (editor.playhead - pan.x / editor.ppsPx).within(0.0, editor.total)
                }
            }
            .pointerInput(Unit) { detectTapGestures { if (editor.mode == null) editor.selection = null } }
            .semantics { contentDescription = tr("Frise du montage, %1\$s sur %2\$s", clock(editor.playhead), clock(total)) },
    ) {
        val centre = maxWidth / 2
        val centrePx = with(LocalDensity.current) { centre.toPx() }
        Column(
            Modifier.wrapContentWidth(Alignment.Start, unbounded = true)
                .offset { IntOffset((centrePx - editor.playhead * editor.ppsPx).roundToInt(), 0) },
            verticalArrangement = Arrangement.spacedBy(GAP),
        ) {
            Ruler(editor)
            // Chaque bloc garde son identité (une clé stable) : un geste en cours n'est jamais coupé par un changement de place.
            dessus.forEach { lane -> Lane(editor) { lane.forEach { key(it.id) { LayerBlock(editor, it, frames) } } } }
            textes.forEach { lane -> Lane(editor) { lane.forEach { key(it.id) { TextBlock(editor, it) } } } }
            if (!editor.soundOnly) Lane(editor, CLIP) { session.clips.forEachIndexed { index, clip -> ClipBlock(editor, index, clip, frames) } }
            val shifted = editor.laneShift?.first
            sons.forEach { lane ->
                // La rangée du son qu'on glisse passe devant les autres : son bloc, décalé, se voit par-dessus.
                Lane(editor, SOUND, raised = shifted != null && lane.any { it.id == shifted }) { lane.forEach { key(it.id) { SoundBlock(editor, it) } } }
            }
        }
        if (editor.soundOnly && editor.playEnd > 0) EndMark(editor, centre)
        Box(Modifier.offset(x = centre - 1.dp).width(2.dp).fillMaxHeight().background(Color.White))
        Box(Modifier.offset(x = centre - 4.5.dp).size(9.dp).background(Color.White, CircleShape))
    }
}

/** Des pistes Son seules : où le son s'arrête, rien n'est entendu après (règle du son 6). */
@Composable
private fun EndMark(editor: MontageEditor, centre: Dp) {
    val x = centre + (editor.pps * (editor.playEnd - editor.playhead)).toFloat().dp
    Canvas(Modifier.offset(x = x).width(1.dp).fillMaxHeight()) {
        val dash = 3.dp.toPx()
        var y = 0f
        while (y < size.height) {
            drawRect(Color.White.copy(alpha = 0.4f), topLeft = Offset(0f, y), size = Size(1.dp.toPx(), dash))
            y += dash * 2
        }
    }
    BasicText(
        tr("fin %1\$s", clock(editor.playEnd)), maxLines = 1, softWrap = false,
        style = DinizTextStyles.ui((DinizFontSize.label.value - 1).sp, FontWeight.SemiBold).copy(color = Color.White),
        modifier = Modifier.offset(x = x + 4.dp, y = 2.dp).wrapContentWidth(Alignment.Start, unbounded = true),
    )
}

/**
 * La règle : un trait à chaque pas, le temps écrit un pas sur deux. Le pas vaut une demi-seconde de très près, puis 1, 2
 * ou 5 secondes selon le zoom.
 */
@Composable
private fun Ruler(editor: MontageEditor) {
    val pps = editor.pps
    val step = when {
        pps > 90 -> 0.5
        pps > 30 -> 1.0
        pps > 14 -> 2.0
        else -> 5.0
    }
    val marks = max((editor.total / step).toInt() + 1, 1)
    Box(Modifier.width((pps * editor.total.toFloat()).coerceAtLeast(1f).dp).height(RULER)) {
        Canvas(Modifier.fillMaxSize()) {
            for (k in 0 until marks) {
                val x = (k * step * pps).toFloat().dp.toPx()
                val labelled = k % 2 == 0
                val h = (if (labelled) 6.dp else 3.dp).toPx()
                drawRect(
                    Color.White.copy(alpha = if (labelled) 0.45f else 0.25f),
                    topLeft = Offset(x, size.height - h), size = Size(1.dp.toPx(), h),
                )
            }
        }
        for (k in 0 until marks step 2) {
            Box(Modifier.offset(x = (k * step * pps).toFloat().dp - 20.dp).width(40.dp), contentAlignment = Alignment.TopCenter) {
                BasicText(clock(k * step), maxLines = 1, style = DinizTextStyles.ui((DinizFontSize.label.value - 1).sp).copy(color = Color.White.copy(alpha = 0.45f)))
            }
        }
    }
}

@Composable
private fun Lane(editor: MontageEditor, height: Dp = TRACK, raised: Boolean = false, content: @Composable () -> Unit) {
    Box(Modifier.zIndex(if (raised) 1f else 0f).width((editor.pps * editor.total.toFloat()).coerceAtLeast(1f).dp).height(height)) { content() }
}

@Composable
private fun Block(
    editor: MontageEditor,
    start: Double,
    length: Double,
    color: Color,
    selected: Boolean,
    icon: ImageVector?,
    label: String,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = TRACK,
    /** L'étiquette dans une pastille sombre, en haut à gauche (sur les images d'une prise). */
    pill: Boolean = false,
    shift: Float = 0f,
    /** Décalé vers le haut ou le bas (un son glissé vers une autre piste, jusqu'au lâcher). */
    shiftY: Dp = 0.dp,
    lifted: Boolean = false,
    onLeading: ((Double) -> Unit)? = null,
    onTrailing: ((Double) -> Unit)? = null,
    /** L'étiquette en haut (un son : son onde et sa ligne de volume dessous). */
    labelTop: Boolean = false,
    background: @Composable () -> Unit = {},
    /** Par-dessus tout, poignées comprises (la ligne de volume et les fondus d'un son choisi). */
    overlay: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit = {},
) {
    val pps = editor.pps
    Box(
        Modifier
            .offset { IntOffset(((start * pps).toFloat().dp.toPx() + shift).roundToInt(), shiftY.roundToPx()) }
            .zIndex(if (lifted || shiftY != 0.dp) 1f else 0f)
            .graphicsLayer {
                if (lifted) {
                    scaleX = 1.06f
                    scaleY = 1.06f
                    shadowElevation = 12f
                }
            }
            .width(((pps * length).toFloat().dp - 2.dp).coerceAtLeast(8.dp)).height(height)
            .clip(RoundedCornerShape(6.dp)).background(color)
            .then(modifier)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
    ) {
        background()
        val content = @Composable {
            if (icon != null) Image(rememberVectorPainter(icon), null, colorFilter = ColorFilter.tint(Color.White), modifier = Modifier.size(11.dp))
            BasicText(label, maxLines = 1, overflow = TextOverflow.Clip, style = DinizTextStyles.ui(DinizFontSize.label, FontWeight.Medium).copy(color = Color.White))
        }
        if (pill) {
            Row(
                Modifier.align(Alignment.TopStart).padding(start = 6.dp, top = 4.dp)
                    .background(Color.Black.copy(alpha = 0.55f), CircleShape).padding(horizontal = 5.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) { content() }
        } else {
            Row(
                Modifier.fillMaxHeight().padding(start = 10.dp, end = 10.dp, top = if (labelTop) 3.dp else 0.dp),
                verticalAlignment = if (labelTop) Alignment.Top else Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                content()
            }
        }
        if (selected) Box(Modifier.matchParentSize().border(2.5.dp, Color.White, RoundedCornerShape(6.dp)))
        if (onLeading != null) Handle(editor, Modifier.align(Alignment.CenterStart), onLeading)
        if (onTrailing != null) Handle(editor, Modifier.align(Alignment.CenterEnd), onTrailing)
        overlay()
    }
}

/** Une poignée blanche au bord d'un bloc choisi, à sa hauteur : la tirer allonge ou raccourcit (secondes depuis le début du geste). */
@Composable
private fun Handle(editor: MontageEditor, modifier: Modifier, onDrag: (Double) -> Unit) {
    val drag by rememberUpdatedState(onDrag)
    Box(
        modifier.width(10.dp).fillMaxHeight().background(Color.White, RoundedCornerShape(2.dp))
            .pointerInput(Unit) {
                montageDrag(editor, horizontal = true, onStart = { editor.selection?.let(editor::begin) }) { moved ->
                    drag((moved.x / editor.ppsPx).toDouble())
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.width(2.dp).height(10.dp).background(StudioBlack.copy(alpha = 0.5f), CircleShape))
    }
}

/** Glisser un bloc choisi : il se déplace dans le temps. */
private fun Modifier.slide(editor: MontageEditor, target: MontageSelection, active: Boolean) = pointerInput(target, active) {
    if (!active) return@pointerInput
    montageDrag(editor, horizontal = true, onStart = { editor.begin(target) }) { moved ->
        editor.slide(target, (moved.x / editor.ppsPx).toDouble())
    }
}

/**
 * Un glissé du montage, de [onStart] à la fin du geste ([MontageEditor.end]) ; [onMove] reçoit le chemin parcouru depuis
 * le début : la somme des pas bruts du doigt. Compose donne chaque pas (position et position d'avant) dans le repère
 * actuel de l'élément : un bord ou un bloc qui bouge avec le doigt ne fausse donc pas la mesure (pas de saccade), sans
 * jamais lire la position de l'élément lui-même. La fin est toujours appelée, même quand le geste est coupé (son bloc retiré, ses clés changées) : rien ne
 * reste à moitié fait (bulle affichée, morceau non rangé).
 */
private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.montageDrag(
    editor: MontageEditor,
    horizontal: Boolean,
    onStart: () -> Unit,
    onMove: (Offset) -> Unit,
) {
    var dragging = false
    var moved = Offset.Zero
    val start: (Offset) -> Unit = {
        dragging = true
        moved = Offset.Zero
        onStart()
    }
    val stop: () -> Unit = {
        if (dragging) {
            dragging = false
            editor.end()
        }
    }
    try {
        if (horizontal) {
            detectHorizontalDragGestures(onDragStart = start, onDragEnd = stop, onDragCancel = stop) { change, amount ->
                change.consume()
                moved += Offset(amount, 0f)
                onMove(moved)
            }
        } else {
            detectDragGestures(onDragStart = start, onDragEnd = stop, onDragCancel = stop) { change, amount ->
                change.consume()
                moved += amount
                onMove(moved)
            }
        }
    } finally {
        stop()
    }
}

/** Glisser un son choisi : dans le temps, et vers le haut ou le bas pour changer de piste. */
private fun Modifier.slideSound(editor: MontageEditor, target: MontageSelection, active: Boolean) = pointerInput(target, active) {
    if (!active) return@pointerInput
    val row = (SOUND + GAP).toPx()
    montageDrag(editor, horizontal = false, onStart = { editor.begin(target) }) { moved ->
        editor.slide(target, (moved.x / editor.ppsPx).toDouble(), (moved.y / row).roundToInt())
    }
}

@Composable
private fun ClipBlock(editor: MontageEditor, index: Int, clip: StudioClip, frames: MontageFrames) {
    val session = editor.session
    val item = session.item(clip.itemKey)
    val video = item?.isVideo == true
    val length = session.duration(clip)
    val selected = editor.selection == MontageSelection.Clip(clip.id)
    val active = selected && editor.mode == null
    val lifted = editor.lifted == clip.id
    val free = editor.mode == null
    Block(
        editor, session.startOf(index), length, if (video) VIDEO_COLOR else PHOTO_COLOR, selected,
        if (video) Icons.Outlined.Videocam else Icons.Outlined.Image,
        if (clip.edit.speed != 1.0) "${clock(length)} · ${speedLabel(clip.edit.speed)}" else clock(length),
        if (video) tr("Prise %1\$s, vidéo, %2\$s. Appui long puis glisser pour la déplacer", index + 1, clock(length))
        else tr("Prise %1\$s, photo, %2\$s. Appui long puis glisser pour la déplacer", index + 1, clock(length)),
        onClick = { editor.select(MontageSelection.Clip(clip.id)) },
        // L'appui long soulève la prise pour la déplacer ; un simple glissé sur elle fait défiler le film.
        modifier = Modifier.pointerInput(clip.id, free) {
            if (!free) return@pointerInput
            detectDragGesturesAfterLongPress(
                onDragStart = { editor.lift(clip.id) },
                onDragEnd = { editor.dropLifted(clip.id) },
                onDragCancel = {
                    editor.lifted = null
                    editor.liftOffset = 0f
                },
            ) { change, amount ->
                change.consume()
                editor.liftOffset += amount.x
            }
        },
        height = CLIP,
        pill = true,
        shift = if (lifted) editor.liftOffset else 0f,
        lifted = lifted,
        onLeading = ({ dt: Double -> editor.resizeClip(clip.id, dt, leading = true) }).takeIf { active },
        onTrailing = ({ dt: Double -> editor.resizeClip(clip.id, dt, leading = false) }).takeIf { active },
        background = { Filmstrip(item, length * editor.pps, CLIP, editor.pps, frames, clip.edit.trimStart, clip.edit.speed, opaque = true) },
    )
}

/**
 * Une vidéo comme une pellicule, avec ses vraies images : chacune à l'instant du fichier sous sa place (`trimStart` +
 * position × vitesse) ; une photo, son image. Pleine sur la piste des prises, voilée sur les éléments par-dessus.
 */
@Composable
private fun Filmstrip(
    item: StudioItem?, width: Double, height: Dp, pps: Float, frames: MontageFrames, trimStart: Double, speed: Double, opaque: Boolean,
) {
    val image = item?.preview
    val uri = item?.videoUri
    val alpha = if (opaque) 1f else 0.55f
    if (item != null && item.isVideo && uri != null) {
        val tile = max(height.value * 0.62f, 18f)
        val count = max(1, (width / tile).toInt() + 1)
        Row(Modifier.fillMaxSize().alpha(alpha)) {
            for (k in 0 until count) {
                StripFrame(frames, item, uri, trimStart + (k * tile / pps) * speed, Modifier.width(tile.dp).fillMaxHeight())
            }
        }
    } else if (image != null) {
        Image(remember(image) { image.asImageBitmap() }, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().alpha(alpha))
    }
}

/** Une image de la pellicule : l'affiche le temps de tirer la vraie. */
@Composable
private fun StripFrame(frames: MontageFrames, item: StudioItem, uri: Uri, at: Double, modifier: Modifier) {
    var shown by remember(item.key) { mutableStateOf(item.preview) }
    LaunchedEffect(uri, frames.slot(at)) { frames.load(uri, at)?.let { shown = it } }
    val image = frames.cached(uri, at) ?: shown ?: return
    Image(remember(image) { image.asImageBitmap() }, null, contentScale = ContentScale.Crop, modifier = modifier.clipToBounds())
}

/**
 * La vraie onde du fichier, sur le passage du morceau (règle du son 3) : lue sur le téléphone ; le temps de la lire (ou
 * d'avoir le fichier), une ligne calme.
 */
@Composable
private fun Waveform(path: String?, offset: Double, pps: Float) {
    val peaks = path?.let { StudioWaveforms.peaks(it) }
    Canvas(Modifier.fillMaxSize()) {
        val step = 2.5.dp.toPx()
        val bar = 1.5.dp.toPx()
        val top = 12.dp.toPx()
        // Combien de valeurs de l'onde pour un pixel de la frise.
        val perPixel = StudioWaveforms.PER_SECOND / (pps * density)
        var x = 0f
        while (x < size.width) {
            val index = (offset * StudioWaveforms.PER_SECOND + x * perPixel).toInt()
            val level = if (peaks == null || peaks.isEmpty()) 0.12f else peaks.getOrElse(index) { 0f }
            val h = max(1.5.dp.toPx(), (size.height - 14.dp.toPx()) * level)
            drawRect(Color.White.copy(alpha = 0.55f), topLeft = Offset(x, top + (size.height - top - h) / 2), size = Size(bar, h))
            x += step
        }
    }
}

/** Les fondus, dessinés en rampes sombres aux deux bouts du morceau. */
@Composable
private fun FadeRamps(piece: StudioSoundPiece, pps: Float) {
    Canvas(Modifier.fillMaxSize()) {
        val fadeIn = (piece.fadeIn * pps).toFloat().dp.toPx()
        val fadeOut = (piece.fadeOut * pps).toFloat().dp.toPx()
        val shade = Color.Black.copy(alpha = 0.45f)
        if (fadeIn > 0) {
            drawPath(androidx.compose.ui.graphics.Path().apply { moveTo(0f, 0f); lineTo(fadeIn, 0f); lineTo(0f, size.height); close() }, shade)
        }
        if (fadeOut > 0) {
            drawPath(
                androidx.compose.ui.graphics.Path().apply { moveTo(size.width, 0f); lineTo(size.width - fadeOut, 0f); lineTo(size.width, size.height); close() },
                shade,
            )
        }
    }
}

/**
 * Le morceau choisi (planche S1b) : sa ligne de volume, qu'on tire vers le haut ou le bas par sa pastille « n % », et
 * ses deux fondus, qu'on tire par leurs pastilles vers l'intérieur.
 */
@Composable
private fun VolumeLine(editor: MontageEditor, piece: StudioSoundPiece, target: MontageSelection, shown: Double) {
    val width = ((editor.pps * shown).toFloat().dp - 2.dp).coerceAtLeast(8.dp)
    val y = SOUND * (1 - piece.volume / 100f)
    val fadeIn = (editor.pps * piece.fadeIn).toFloat().dp
    val fadeOut = (editor.pps * piece.fadeOut).toFloat().dp
    Box(
        Modifier.offset(x = fadeIn, y = (y - 1.dp).coerceIn(0.dp, SOUND - 2.dp))
            .width((width - fadeIn - fadeOut).coerceAtLeast(2.dp)).height(2.dp).background(FADER_YELLOW),
    )
    val id = piece.id
    Box(
        Modifier.offset(x = ((width - 44.dp) / 2).coerceAtLeast(0.dp), y = (y - 11.dp).coerceIn(0.dp, SOUND - 22.dp))
            .size(44.dp, 22.dp).background(FADER_YELLOW, CircleShape)
            .pointerInput(id) {
                montageDrag(editor, horizontal = false, onStart = { editor.begin(target) }) { moved -> editor.dragVolume(id, moved.y) }
            }
            .semantics { contentDescription = tr("Volume du morceau, %1\$s %%", piece.volume) },
        contentAlignment = Alignment.Center,
    ) {
        BasicText(localPercent(piece.volume / 100.0), style = DinizTextStyles.ui((DinizFontSize.label.value - 1).sp, FontWeight.Bold).copy(color = StudioBlack))
    }
    FadeKnob(editor, id, target, fadeIn, width, leading = true)
    FadeKnob(editor, id, target, width - fadeOut, width, leading = false)
}

/** Une pastille de fondu, en haut du morceau ; gardée à l'écart des poignées des bords pour qu'on les tire toujours. */
@Composable
private fun FadeKnob(editor: MontageEditor, id: String, target: MontageSelection, x: Dp, width: Dp, leading: Boolean) {
    val centre = if (width > 48.dp) x.coerceIn(24.dp, width - 24.dp) else width / 2
    Box(
        Modifier.offset(x = centre - 14.dp).size(28.dp, 20.dp)
            .pointerInput(id, leading) {
                montageDrag(editor, horizontal = false, onStart = { editor.begin(target) }) { moved ->
                    editor.dragFade(id, (moved.x / editor.ppsPx).toDouble(), leading)
                }
            }
            .semantics { contentDescription = if (leading) tr("Fondu d'entrée") else tr("Fondu de sortie") },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(12.dp).background(Color.White, CircleShape))
    }
}

@Composable
private fun LayerBlock(editor: MontageEditor, layer: StudioLayer, frames: MontageFrames) {
    val item = editor.session.item(layer.itemKey)
    val target = MontageSelection.Layer(layer.id)
    val selected = editor.selection == target
    val active = selected && editor.mode == null
    val span = layer.end - layer.start
    Block(
        editor, layer.start, span, LAYER_COLOR, selected, if (item?.isVideo == true) Icons.Outlined.Videocam else Icons.Outlined.Image, clock(span),
        tr("Élément par-dessus, de %1\$s à %2\$s", clock(layer.start), clock(layer.end)),
        onClick = { editor.select(target) },
        modifier = Modifier.slide(editor, target, active),
        onLeading = ({ dt: Double -> editor.moveEdge(target, dt, leading = true) }).takeIf { active },
        onTrailing = ({ dt: Double -> editor.moveEdge(target, dt, leading = false) }).takeIf { active },
        background = { Filmstrip(item, span * editor.pps, TRACK, editor.pps, frames, item?.edit?.trimStart ?: 0.0, 1.0, opaque = false) },
    )
}

@Composable
private fun TextBlock(editor: MontageEditor, text: TextLayer) {
    val target = MontageSelection.Text(text.id)
    val selected = editor.selection == target
    val active = selected && editor.mode == null
    val end = if (text.end > 0) text.end else editor.total
    Block(
        editor, text.start, end - text.start, TEXT_COLOR, selected, Icons.Outlined.TextFields, text.text,
        tr("Texte « %1\$s », de %2\$s à %3\$s", text.text, clock(text.start), clock(end)),
        onClick = { editor.select(target) },
        modifier = Modifier.slide(editor, target, active),
        onLeading = ({ dt: Double -> editor.moveEdge(target, dt, leading = true) }).takeIf { active },
        onTrailing = ({ dt: Double -> editor.moveEdge(target, dt, leading = false) }).takeIf { active },
    )
}

@Composable
private fun SoundBlock(editor: MontageEditor, piece: StudioSoundPiece) {
    val session = editor.session
    val target = MontageSelection.Sound(piece.id)
    val selected = editor.selection == target
    val active = selected && editor.mode == null
    val shown = max(min(piece.length, editor.total - piece.start), 0.1)
    val settings = session.lane(piece.lane)
    val color = laneColor(piece.lane).copy(alpha = if (settings.muted) 0.35f else 0.9f)
    Block(
        editor, piece.start, shown, color, selected,
        if (piece.volume == 0 || settings.muted) Icons.AutoMirrored.Outlined.VolumeOff else Icons.Outlined.MusicNote, session.soundName(piece),
        tr("Son « %1\$s », de %2\$s à %3\$s", session.soundName(piece), clock(piece.start), clock(piece.end)),
        onClick = { editor.select(target) },
        modifier = Modifier.slideSound(editor, target, active),
        height = SOUND,
        shiftY = editor.laneShift?.takeIf { it.first == piece.id }?.let { (SOUND + GAP) * it.second } ?: 0.dp,
        onLeading = ({ dt: Double -> editor.moveEdge(target, dt, leading = true) }).takeIf { active },
        onTrailing = ({ dt: Double -> editor.moveEdge(target, dt, leading = false) }).takeIf { active },
        labelTop = true,
        background = {
            // La vraie onde ne se lit que sur un fichier du téléphone (un son rouvert est d'abord téléchargé).
            Waveform(session.soundFiles[piece.fileId]?.file?.path, piece.offset, editor.pps)
            FadeRamps(piece, editor.pps)
        },
        overlay = { if (active) VolumeLine(editor, piece, target, shown) },
    )
}

// ─── Les outils ───

/** Ce qui est choisi, en une ligne au-dessus de ses outils (planche M1b) ; « ✓ OK » le désélectionne. */
@Composable
private fun SelectionBar(editor: MontageEditor) {
    val session = editor.session
    val title = when (val chosen = editor.selection) {
        is MontageSelection.Clip -> session.clips.indexOfFirst { it.id == chosen.id }.takeIf { it >= 0 }?.let { index ->
            tr("Prise %1\$s · %2\$s", index + 1, preciseClock(session.duration(session.clips[index])))
        }
        is MontageSelection.Layer -> session.layers.firstOrNull { it.id == chosen.id }?.let { tr("Par-dessus · %1\$s", preciseClock(it.end - it.start)) }
        is MontageSelection.Text -> session.montageTexts.firstOrNull { it.id == chosen.id }?.let { tr("Texte « %1\$s »", it.text) }
        is MontageSelection.Sound -> session.sounds.firstOrNull { it.id == chosen.id }?.let {
            tr("Son « %1\$s » · %2\$s", session.soundName(it), preciseClock(it.length))
        }
        null -> null
    }.orEmpty()
    Row(Modifier.fillMaxWidth().padding(horizontal = DinizSpacing.lg), verticalAlignment = Alignment.CenterVertically) {
        BasicText(
            title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.6f)),
        )
        Row(
            Modifier.heightIn(min = 32.dp).clickable(role = Role.Button) { editor.select(null) }.padding(start = DinizSpacing.sm),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Image(rememberVectorPainter(Icons.Outlined.Check), null, colorFilter = ColorFilter.tint(Color.White), modifier = Modifier.size(16.dp))
            BasicText("OK", style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = Color.White))
        }
    }
}

private data class MontageTool(val title: String, val icon: ImageVector, val onClick: () -> Unit)

@Composable
private fun Tools(editor: MontageEditor, cut: () -> Unit, onPickSound: () -> Unit) {
    val session = editor.session
    val scissors = MontageTool(tr("Couper"), Icons.Outlined.ContentCut, cut)
    val tools = when (val chosen = editor.selection) {
        is MontageSelection.Clip -> {
            val index = session.clips.indexOfFirst { it.id == chosen.id }
            if (index < 0) emptyList() else buildList {
                val video = session.item(session.clips[index].itemKey)?.isVideo == true
                add(scissors)
                add(MontageTool(tr("Rogner"), Icons.Outlined.Crop) { editor.enter(MontageMode.TRIM) })
                if (video) {
                    add(MontageTool(tr("Vitesse"), Icons.Outlined.Speed) { editor.enter(MontageMode.SPEED) })
                    add(MontageTool(tr("Volume"), Icons.AutoMirrored.Outlined.VolumeUp) { editor.enter(MontageMode.VOLUME) })
                } else {
                    add(MontageTool(tr("Durée"), Icons.Outlined.Timer) { editor.enter(MontageMode.DURATION) })
                }
                add(MontageTool(tr("Dupliquer"), Icons.Outlined.ContentCopy) { editor.duplicateClip(index) })
                add(MontageTool(tr("Retirer"), Icons.Outlined.Delete) { editor.removeClip(chosen.id) })
            }
        }
        is MontageSelection.Layer -> listOf(
            scissors,
            MontageTool(tr("Placer"), Icons.Outlined.OpenWith) { editor.enter(MontageMode.PLACE) },
            MontageTool(tr("Dupliquer"), Icons.Outlined.ContentCopy) { editor.duplicateLayer(chosen.id) },
            MontageTool(tr("Retirer"), Icons.Outlined.Delete) { editor.remove { session.layers.removeAll { it.id == chosen.id } } },
        )
        is MontageSelection.Text -> listOf(
            MontageTool(tr("Écrire"), Icons.Outlined.Edit) { editor.startWriting(chosen.id) },
            scissors,
            MontageTool(tr("Style"), Icons.Outlined.TextFields) { editor.enter(MontageMode.STYLE) },
            MontageTool(tr("Placer"), Icons.Outlined.OpenWith) { editor.enter(MontageMode.PLACE) },
            MontageTool(tr("Dupliquer"), Icons.Outlined.ContentCopy) { editor.duplicateText(chosen.id) },
            MontageTool(tr("Retirer"), Icons.Outlined.Delete) { editor.remove { session.montageTexts = session.montageTexts.filterNot { it.id == chosen.id } } },
        )
        is MontageSelection.Sound -> if (editor.soundOnly) listOf(
            scissors,
            MontageTool(tr("Passage"), Icons.Outlined.GraphicEq) { editor.enter(MontageMode.PASSAGE) },
            MontageTool(tr("Volume"), Icons.AutoMirrored.Outlined.VolumeUp) { editor.enter(MontageMode.VOLUME) },
            MontageTool(tr("Ici"), Icons.Outlined.FirstPage) {
                session.checkpoint()
                editor.updateSound(chosen.id) { it.copy(start = editor.playhead.within(0.0, editor.latestStart(chosen.id))) }
                session.fitMontageToFilm()
                session.settleSoundFades()
                session.scheduleSave()
            },
            MontageTool(tr("Dupliquer"), Icons.Outlined.ContentCopy) { editor.duplicateSound(chosen.id) },
            MontageTool(tr("Retirer"), Icons.Outlined.Delete) {
                editor.remove {
                    session.sounds = session.sounds.filterNot { it.id == chosen.id }
                    // Un morceau qui n'en croise plus un autre retrouve ses fondus choisis.
                    session.settleSoundFades()
                }
            },
        ) else listOf(
            scissors,
            MontageTool(tr("Volume"), Icons.AutoMirrored.Outlined.VolumeUp) { editor.enter(MontageMode.VOLUME) },
            MontageTool(tr("Ici"), Icons.Outlined.FirstPage) {
                session.checkpoint()
                editor.updateSound(chosen.id) { it.copy(start = editor.playhead.within(0.0, editor.latestStart(chosen.id))) }
                session.fitMontageToFilm()
                session.settleSoundFades()
                session.scheduleSave()
            },
            MontageTool(tr("Dupliquer"), Icons.Outlined.ContentCopy) { editor.duplicateSound(chosen.id) },
            MontageTool(tr("Retirer"), Icons.Outlined.Delete) {
                editor.remove {
                    session.sounds = session.sounds.filterNot { it.id == chosen.id }
                    // Un morceau qui n'en croise plus un autre retrouve ses fondus choisis.
                    session.settleSoundFades()
                }
            },
        )
        // Un morceau dure jusqu'à la fin de son dernier son ; la musique des photos, le temps choisi.
        null -> if (editor.soundOnly) listOfNotNull(
            scissors,
            MontageTool(tr("Son"), Icons.Outlined.Add) { if (!editor.soundsFull()) editor.pickingLibrary = true },
            MontageTool(tr("Mixeur"), Icons.Outlined.Tune) { editor.playing = false; editor.mixing = true },
            if (editor.isSong) null else MontageTool(tr("Durée"), Icons.Outlined.Timer) { editor.enter(MontageMode.LENGTH) },
        ) else listOfNotNull(
            scissors,
            MontageTool(tr("Texte"), Icons.Outlined.TextFields) { editor.startWriting() },
            MontageTool(tr("Son"), Icons.Outlined.MusicNote) { if (!editor.soundsFull()) editor.pickingLibrary = true },
            // Des pistes Son, ou le son des prises vidéo : de quoi régler dans le mixeur.
            if (session.sounds.isEmpty() && !session.hasClipSound) null else MontageTool(tr("Mixeur"), Icons.Outlined.Tune) { editor.playing = false; editor.mixing = true },
        )
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = DinizSpacing.sm), horizontalArrangement = Arrangement.SpaceEvenly) {
        tools.forEach { tool ->
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.weight(1f).heightIn(min = 50.dp).clickable(role = Role.Button, onClick = tool.onClick).padding(vertical = 4.dp),
            ) {
                Image(rememberVectorPainter(tool.icon), null, colorFilter = ColorFilter.tint(Color.White), modifier = Modifier.size(20.dp))
                BasicText(
                    tool.title, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    style = DinizTextStyles.ui(DinizFontSize.label, FontWeight.Medium).copy(color = Color.White), modifier = Modifier.padding(horizontal = 3.dp),
                    // Comme l'iPhone : dans une langue aux mots longs, le mot rétrécit un peu plutôt que de se couper.
                    autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = DinizFontSize.label * 0.7f, maxFontSize = DinizFontSize.label, stepSize = 0.25.sp),
                )
            }
        }
    }
}

// ─── Les outils en mode ───

@Composable
private fun ModePanel(editor: MontageEditor, mode: MontageMode, frames: MontageFrames, palette: List<String>, cut: () -> Unit) {
    val session = editor.session
    val chosen = editor.selection
    Column(
        Modifier.fillMaxWidth().padding(horizontal = DinizSpacing.sm).background(Color.White.copy(alpha = 0.07f), RoundedCornerShape(16.dp)).padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val clipIndex = (chosen as? MontageSelection.Clip)?.let { c -> session.clips.indexOfFirst { it.id == c.id } } ?: -1
        val soundIndex = (chosen as? MontageSelection.Sound)?.let { c -> session.sounds.indexOfFirst { it.id == c.id } } ?: -1
        when {
            mode == MontageMode.TRIM && clipIndex >= 0 -> TrimPanel(editor, clipIndex, frames, cut)
            mode == MontageMode.DURATION && clipIndex >= 0 -> DurationPanel(editor, clipIndex)
            mode == MontageMode.SPEED && clipIndex >= 0 -> SpeedPanel(editor, clipIndex)
            mode == MontageMode.VOLUME && clipIndex >= 0 -> {
                val edit = session.clips[clipIndex].edit
                VolumeControls(
                    edit.volume, edit.fadeIn, edit.fadeOut,
                    setVolume = { v -> session.clips[clipIndex] = session.clips[clipIndex].let { it.copy(edit = it.edit.copy(volume = v)) } },
                    setFadeIn = { v -> session.clips[clipIndex] = session.clips[clipIndex].let { it.copy(edit = it.edit.copy(fadeIn = v)) } },
                    setFadeOut = { v -> session.clips[clipIndex] = session.clips[clipIndex].let { it.copy(edit = it.edit.copy(fadeOut = v)) } },
                )
            }
            mode == MontageMode.VOLUME && soundIndex >= 0 -> {
                val piece = session.sounds[soundIndex]
                VolumeControls(
                    piece.volume, piece.fadeIn, piece.fadeOut,
                    setVolume = { v -> editor.updateSound(piece.id) { it.copy(volume = v) } },
                    // Un fondu choisi à la main : le croisement avec un morceau de la même piste peut l'allonger.
                    setFadeIn = { v -> session.chooseFade(piece.id, fadeIn = v) },
                    setFadeOut = { v -> session.chooseFade(piece.id, fadeOut = v) },
                )
            }
            mode == MontageMode.PASSAGE && soundIndex >= 0 -> PassagePanel(editor, soundIndex)
            mode == MontageMode.LENGTH -> LengthPanel(editor)
            mode == MontageMode.PLACE && (chosen is MontageSelection.Layer || chosen is MontageSelection.Text) ->
                if (editor.fine) FinePanel(editor) else PlacePanel(editor)
            mode == MontageMode.STYLE && chosen is MontageSelection.Text -> TextPanel(
                session.montageTexts, max(editor.total, 0.5), palette, tr("ton montage"), chosen.id,
                onSelect = { id -> if (id == null) editor.commitMode() },
                onChange = { session.montageTexts = it },
                onAdd = {},
                showsDuration = false,
            )
            else -> Unit
        }
    }
}

/** Rogner : la prise en gros plan autour de la tête de lecture, le temps au centième, des pas d'une image ou d'une seconde. */
@Composable
private fun TrimPanel(editor: MontageEditor, index: Int, frames: MontageFrames, cut: () -> Unit) {
    val session = editor.session
    val start = session.startOf(index)
    val length = session.duration(session.clips[index])
    val inside = editor.playhead > start + 0.05 && editor.playhead < start + length - 0.05
    Row(Modifier.clip(RoundedCornerShape(6.dp)), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        listOf(-0.6, -0.3, 0.0, 0.3, 0.6).forEach { offset ->
            Box(Modifier.size(54.dp, 42.dp).clipToBounds()) {
                FrameAt(editor.session, editor.total, frames, editor.playhead + offset, ContentScale.Crop, Modifier.fillMaxSize())
                if (offset == 0.0) Box(Modifier.align(Alignment.Center).width(2.dp).fillMaxHeight().background(Color.White))
            }
        }
    }
    BasicText(preciseClock(editor.playhead), style = DinizTextStyles.ui(DinizFontSize.workTitle, FontWeight.SemiBold).copy(color = Color.White))
    Row(Modifier.fillMaxWidth().padding(horizontal = DinizSpacing.md), horizontalArrangement = Arrangement.SpaceEvenly) {
        Step("1 s", Icons.Outlined.KeyboardDoubleArrowLeft, tr("Reculer d'une seconde")) { editor.playhead = max(editor.playhead - 1, start) }
        Step(tr("1 image"), Icons.AutoMirrored.Outlined.KeyboardArrowLeft, tr("Reculer d'une image")) { editor.playhead = max(editor.playhead - 1.0 / 30, start) }
        Step(tr("1 image"), Icons.AutoMirrored.Outlined.KeyboardArrowRight, tr("Avancer d'une image")) { editor.playhead = min(editor.playhead + 1.0 / 30, start + length) }
        Step("1 s", Icons.Outlined.KeyboardDoubleArrowRight, tr("Avancer d'une seconde")) { editor.playhead = min(editor.playhead + 1, start + length) }
    }
    Row(Modifier.alpha(if (inside) 1f else 0.4f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextChip(tr("Garder l'avant"), false) { if (inside) editor.trim(index, keepAfter = false) }
        TextChip(tr("Couper ici"), true) { if (inside) cut() }
        TextChip(tr("Garder l'après"), false) { if (inside) editor.trim(index, keepAfter = true) }
    }
    BasicText(
        if (inside) tr("Fais glisser la frise jusqu'à l'image voulue.") else tr("Place la tête de lecture dans la prise."),
        style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.55f)),
    )
}

@Composable
private fun Step(title: String, icon: ImageVector, description: String, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.heightIn(min = 40.dp).clickable(role = Role.Button, onClickLabel = description, onClick = onClick).padding(horizontal = 10.dp, vertical = 2.dp)
            .semantics { contentDescription = description },
    ) {
        Image(rememberVectorPainter(icon), null, colorFilter = ColorFilter.tint(Color.White), modifier = Modifier.size(20.dp))
        BasicText(title, style = DinizTextStyles.ui(DinizFontSize.label, FontWeight.Medium).copy(color = Color.White))
    }
}

/** Durée d'une photo : une molette au dixième, des durées toutes prêtes, la même pour toutes les photos. */
/** Passage : quelle partie du fichier joue ce morceau de piste ; la fenêtre glisse sur le fichier entier. */
@Composable
private fun PassagePanel(editor: MontageEditor, index: Int) {
    val session = editor.session
    val piece = session.sounds[index]
    val file = session.soundFileDuration(piece)
    BasicText("${clock(piece.offset)} → ${clock(piece.offset + piece.length)}", style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = Color.White))
    if (file > piece.length) {
        Band(file, piece.length, piece.offset, onChange = { v -> editor.updateSound(piece.id) { it.copy(offset = v) } }, onRelease = {})
        BasicText(tr("Fais glisser la fenêtre sur le morceau entier"), style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.55f)))
    } else {
        BasicText(
            if (file > 0) tr("Le morceau entier joue déjà.") else tr("La durée de ce son n'est pas connue."),
            style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.55f)),
        )
    }
}

/** La durée du son, à la seconde près (jusqu'à une minute sur des photos, un quart d'heure pour un morceau). */
@Composable
private fun LengthPanel(editor: MontageEditor) {
    val session = editor.session
    val value = session.mixLength
    val display = String.format(Locale.getDefault(), "%.1f s", value)
    BasicText(display, style = DinizTextStyles.ui(28.sp, FontWeight.SemiBold).copy(color = Color.White))
    // Raccourcir seulement : jamais au-delà du son le plus long.
    val longest = editor.longest
    Wheel(tr("Durée"), value, 0.5, 1.0..max(longest, 1.0), display, showsTitle = false) { v ->
        session.mixLength = v
        session.mixLengthPinned = v < longest - 0.05
        editor.playhead = min(editor.playhead, v)
    }
    if (value < longest - 0.05) {
        TextChip(tr("Jusqu'à la fin du son le plus long · %1\$s", clock(longest)), false) {
            session.mixLength = longest
            session.mixLengthPinned = false
        }
    }
}

@Composable
private fun DurationPanel(editor: MontageEditor, index: Int) {
    val session = editor.session
    val value = session.clips[index].photoDuration
    BasicText(String.format(Locale.getDefault(), "%.1f s", value), style = DinizTextStyles.ui(28.sp, FontWeight.SemiBold).copy(color = Color.White))
    Wheel(tr("Durée"), value, 0.1, 0.5..30.0, String.format(Locale.getDefault(), "%.1f s", value), showsTitle = false) { v ->
        session.clips[index] = session.clips[index].copy(photoDuration = v)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(1.0, 2.0, 3.0, 5.0).forEach { preset ->
            TextChip("${preset.toInt()} s", value == preset) { session.clips[index] = session.clips[index].copy(photoDuration = preset) }
        }
        TextChip(tr("Toutes les photos"), false) {
            session.clips.indices.forEach { k ->
                if (session.item(session.clips[k].itemKey)?.isVideo == false) session.clips[k] = session.clips[k].copy(photoDuration = value)
            }
        }
    }
}

@Composable
private fun SpeedPanel(editor: MontageEditor, index: Int) {
    val session = editor.session
    val speed = session.clips[index].edit.speed
    BasicText(speedLabel(speed), style = DinizTextStyles.ui(28.sp, FontWeight.SemiBold).copy(color = Color.White))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(0.5, 1.0, 1.5, 2.0).forEach { value ->
            TextChip(speedLabel(value), speed == value) { session.clips[index] = session.clips[index].let { it.copy(edit = it.edit.copy(speed = value)) } }
        }
    }
    BasicText(
        tr("La prise dure %1\$s.", preciseClock(session.duration(session.clips[index]))),
        style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.6f)),
    )
}

/** Volume et fondus : d'une prise vidéo (son d'origine) ou d'un morceau de son. */
@Composable
private fun VolumeControls(volume: Int, fadeIn: Double, fadeOut: Double, setVolume: (Int) -> Unit, setFadeIn: (Double) -> Unit, setFadeOut: (Double) -> Unit) {
    StudioSlider(
        tr("Volume"), volume.toFloat(), { v -> setVolume((v / 5).roundToInt() * 5) },
        modifier = Modifier.padding(horizontal = DinizSpacing.lg), valueLabel = localPercent(volume / 100.0),
    )
    FadeRow(tr("Entrée"), tr("Fondu d'entrée"), fadeIn, setFadeIn)
    FadeRow(tr("Sortie"), tr("Fondu de sortie"), fadeOut, setFadeOut)
}

@Composable
private fun FadeRow(title: String, label: String, value: Double, onPick: (Double) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = DinizSpacing.lg).semantics { contentDescription = label },
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(title, style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.Medium).copy(color = Color.White.copy(alpha = 0.7f)), modifier = Modifier.width(50.dp))
        listOf(0.0, 0.5, 1.0, 2.0).forEach { option ->
            TextChip(if (option == 0.0) tr("Sans fondu") else String.format(Locale.getDefault(), if (option % 1 == 0.0) "%.0f s" else "%.1f s", option), value == option) { onPick(option) }
        }
    }
}

/** Placer : on manipule l'élément sur l'aperçu (cadre, repères) ; ici, les gestes tout faits, et « Précis ». */
@Composable
private fun PlacePanel(editor: MontageEditor) {
    val isLayer = editor.selection is MontageSelection.Layer
    BasicText(
        tr("Glisse, pince ou tourne sur l'aperçu ; le rond du cadre tourne, le coin agrandit."),
        style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.6f)),
        modifier = Modifier.padding(horizontal = DinizSpacing.lg),
    )
    Row(Modifier.fillMaxWidth()) {
        PlaceAction(tr("Centrer"), Icons.Outlined.FilterCenterFocus) { editor.setPlacement { it.copy(x = 0.5, y = 0.5) } }
        PlaceAction(tr("Droit"), Icons.Outlined.RotateLeft) { editor.setPlacement { it.copy(rotation = 0.0) } }
        if (isLayer) PlaceAction(tr("Plein cadre"), Icons.Outlined.Fullscreen) { editor.setPlacement { it.copy(x = 0.5, y = 0.5, scale = 1.0, rotation = 0.0) } }
        PlaceAction(tr("Précis"), Icons.Outlined.Tune) { editor.fine = true }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.PlaceAction(title: String, icon: ImageVector, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.weight(1f).heightIn(min = 50.dp).clickable(role = Role.Button, onClick = onClick).padding(vertical = 4.dp),
    ) {
        Image(rememberVectorPainter(icon), null, colorFilter = ColorFilter.tint(Color.White), modifier = Modifier.size(20.dp))
        BasicText(title, style = DinizTextStyles.ui(DinizFontSize.label, FontWeight.Medium).copy(color = Color.White))
    }
}

/** Précis : une molette par réglage (un cran = 1 % ou 0,5°), les − et + pour le pas le plus fin. */
@Composable
private fun FinePanel(editor: MontageEditor) {
    val placed = editor.placement ?: return
    val isText = editor.selection is MontageSelection.Text
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(horizontal = DinizSpacing.lg)) {
        Wheel(tr("Gauche"), placed.x * 100, 1.0, 0.0..100.0, localPercent(placed.x)) { v -> editor.setPlacement { it.copy(x = v / 100) } }
        Wheel(tr("Haut"), placed.y * 100, 1.0, 0.0..100.0, localPercent(placed.y)) { v -> editor.setPlacement { it.copy(y = v / 100) } }
        Wheel(
            tr("Taille"), placed.scale * 100, if (isText) 0.5 else 1.0, if (isText) 2.0..40.0 else 5.0..100.0,
            if (isText) localNumber((placed.scale * 100).roundToInt()) else localPercent(placed.scale),
        ) { v -> editor.setPlacement { it.copy(scale = v / 100) } }
        Wheel(tr("Angle"), placed.rotation, 0.5, -180.0..180.0, String.format(Locale.getDefault(), "%.1f°", placed.rotation)) { v ->
            editor.setPlacement { it.copy(rotation = v) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextChip(if (editor.snaps) tr("Aimanter : oui") else tr("Aimanter : non"), editor.snaps) { editor.snaps = !editor.snaps }
            Spacer(Modifier.weight(1f))
            StudioAction(tr("Tout remettre")) { editor.placementBefore?.let { before -> editor.setPlacement { before } } }
        }
    }
}

/** Une molette : on la fait glisser (un cran = un pas), − et + pour un pas exact, la valeur à droite. */
@Composable
internal fun Wheel(
    title: String, value: Double, step: Double, range: ClosedFloatingPointRange<Double>, display: String, showsTitle: Boolean = true,
    onChange: (Double) -> Unit,
) {
    val latest by rememberUpdatedState(value)
    val change by rememberUpdatedState(onChange)
    fun clamp(v: Double) = (Math.round(v / step) * step).coerceIn(range.start, range.endInclusive)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = if (showsTitle) 0.dp else DinizSpacing.md).semantics { contentDescription = "$title, $display" },
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showsTitle) BasicText(title, style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.75f)), modifier = Modifier.width(50.dp))
        Nudge(Icons.Outlined.Remove, tr("Moins")) { change(clamp(latest - step)) }
        Canvas(
            Modifier.weight(1f).height(26.dp).pointerInput(step) {
                var base = 0.0
                var moved = 0f
                detectHorizontalDragGestures(onDragStart = {
                    base = latest
                    moved = 0f
                }) { c, amount ->
                    c.consume()
                    moved += amount
                    change(clamp(base + Math.round(-moved / 7.dp.toPx()) * step))
                }
            },
        ) {
            val spacing = 7.dp.toPx()
            val shift = ((value / step) % 1).toFloat() * spacing
            var x = size.width / 2 - shift
            var k = floor(value / step).toInt()
            while (x > 0) {
                x -= spacing
                k--
            }
            while (x < size.width) {
                val major = k % 5 == 0
                val h = if (major) 16.dp.toPx() else 9.dp.toPx()
                drawRect(Color.White.copy(alpha = if (major) 0.6f else 0.28f), topLeft = Offset(x, (size.height - h) / 2), size = androidx.compose.ui.geometry.Size(1.dp.toPx(), h))
                x += spacing
                k++
            }
            drawRect(Color.White, topLeft = Offset(size.width / 2 - 1.dp.toPx(), 0f), size = androidx.compose.ui.geometry.Size(2.dp.toPx(), size.height))
        }
        Nudge(Icons.Outlined.Add, tr("Plus")) { change(clamp(latest + step)) }
        BasicText(display, style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.SemiBold).copy(color = Color.White), modifier = Modifier.width(54.dp))
    }
}

@Composable
private fun Nudge(icon: ImageVector, description: String, onClick: () -> Unit) {
    Image(
        rememberVectorPainter(icon), description, colorFilter = ColorFilter.tint(Color.White),
        modifier = Modifier.size(26.dp).background(Color.White.copy(alpha = 0.12f), RoundedCornerShape(6.dp))
            .clickable(role = Role.Button, onClick = onClick).padding(5.dp),
    )
}

private fun speedLabel(speed: Double) = localSpeed(if (speed in listOf(0.5, 1.5, 2.0)) speed else 1.0)

private fun clock(seconds: Double): String {
    val s = seconds.toInt().coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

/** « 0:09,63 » : le temps au centième, pour les réglages fins. */
private fun preciseClock(seconds: Double): String {
    val value = seconds.coerceAtLeast(0.0)
    val minutes = value.toInt() / 60
    return String.format(Locale.getDefault(), "%d:%05.2f", minutes, value - minutes * 60)
}

// ─── Le mixeur ───

/**
 * Le mixeur (planche S3) : une ligne par piste Son, de la couleur de la piste dans la frise. Huit pistes au plus, qui se
 * comparent d'un coup d'œil : le curseur de volume, « M » (muette), « S » (seule, pour l'écouter à part, jamais gardé) et
 * « Baisse » (elle s'efface quand une autre piste ou les prises parlent). Chaque réglage part dans le brouillon et laisse
 * une seule trace dans « Annuler » (un geste de curseur entier compris).
 */
@Composable
private fun StudioMixerSheet(session: StudioSession, solo: Int?, onSolo: (Int?) -> Unit, onClose: () -> Unit) {
    val top = session.sounds.maxOfOrNull { it.lane } ?: 0
    // La création est toujours sombre : sa feuille aussi.
    app.diniz.core.designsystem.theme.DinizTheme(darkTheme = true) {
        app.diniz.core.designsystem.component.DinizBottomPanel(
            onDismiss = onClose, scrollable = true, layer = app.diniz.core.designsystem.component.DinizLayer.WORK,
        ) {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                BasicText(
                    tr("Mixeur"), style = DinizTextStyles.ui((DinizFontSize.bodyLarge.value + 2).sp, FontWeight.SemiBold).copy(color = Color.White),
                    modifier = Modifier.weight(1f),
                )
                BasicText(
                    "OK", style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = Color.White),
                    modifier = Modifier.heightIn(min = 44.dp).clickable(role = Role.Button, onClick = onClose).padding(vertical = 12.dp, horizontal = 4.dp),
                )
            }
            BasicText(
                tr("Le volume d'une piste s'ajoute à celui de ses morceaux. « S » fait écouter une piste seule : la publication garde tout."),
                style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.55f)),
                modifier = Modifier.padding(top = 4.dp, bottom = DinizSpacing.sm),
            )
            // Le son des prises, en tête, quand le montage a une vidéo.
            if (session.hasClipSound) {
                MixerRow(
                    session, tr("Son de la vidéo"), Color.White, session.clipLane, MontageRules.VIDEO_LANE, solo, onSolo,
                    change = session::setClipLane,
                )
            }
            for (lane in 0..top) {
                MixerRow(
                    session, session.sounds.firstOrNull { it.lane == lane }?.let { session.soundName(it) } ?: tr("Piste %1\$s", lane + 1),
                    laneColor(lane), session.lane(lane), lane, solo, onSolo,
                ) { change -> session.setLane(lane, change) }
            }
        }
    }
}

/**
 * Une ligne du mixeur : une piste Son, ou le son de la vidéo. [soloKey] : sa clé « Seule » ; [change] règle la ligne (et
 * enregistre). M et Baisse laissent chacun une trace dans « Annuler », le curseur une seule par geste.
 */
@Composable
private fun MixerRow(
    session: StudioSession,
    name: String,
    color: Color,
    settings: app.diniz.core.domain.Montage.SoundLane,
    soloKey: Int,
    solo: Int?,
    onSolo: (Int?) -> Unit,
    change: ((app.diniz.core.domain.Montage.SoundLane) -> app.diniz.core.domain.Montage.SoundLane) -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(10.dp).background(color, CircleShape))
            BasicText(
                name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = Color.White),
            )
            MixerChip("M", settings.muted, Color.White, tr("Muette")) {
                session.checkpoint()
                change { it.copy(muted = !it.muted) }
            }
            MixerChip("S", solo == soloKey, FADER_YELLOW, tr("Seule")) { onSolo(if (solo == soloKey) null else soloKey) }
            MixerChip(tr("Baisse"), settings.ducked, Color.White, tr("Baisse sous les autres pistes")) {
                session.checkpoint()
                change { it.copy(ducked = !it.ducked) }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StudioFader(settings.volume.toFloat(), color, settings.muted, Modifier.weight(1f).height(26.dp)) { value, isFirst ->
                // Un seul point d'annulation par geste : au premier toucher.
                if (isFirst) session.checkpoint()
                change { it.copy(volume = value.roundToInt()) }
            }
            BasicText(
                localPercent(settings.volume / 100.0), maxLines = 1,
                style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.SemiBold).copy(color = Color.White, textAlign = androidx.compose.ui.text.style.TextAlign.End),
                modifier = Modifier.width(44.dp),
            )
        }
    }
    Box(Modifier.fillMaxWidth().height(0.5.dp).background(Color.White.copy(alpha = 0.08f)))
}

@Composable
private fun MixerChip(title: String, on: Boolean, tint: Color, label: String, onClick: () -> Unit) {
    Box(
        Modifier.heightIn(min = 28.dp).widthIn(min = 30.dp)
            .background(if (on) tint else Color.Transparent, RoundedCornerShape(7.dp))
            .border(1.dp, Color.White.copy(alpha = if (on) 0f else 0.35f), RoundedCornerShape(7.dp))
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics {
                contentDescription = label
                selected = on
            }
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(title, style = DinizTextStyles.ui(DinizFontSize.label, FontWeight.Bold).copy(color = if (on) StudioBlack else Color.White.copy(alpha = 0.8f)))
    }
}

/**
 * Un curseur de 0 à 100, à l'horizontale, au doigt (toucher ou glisser) ; [onChange] dit si c'est le début du geste (pour
 * « Annuler »).
 */
@Composable
private fun StudioFader(value: Float, color: Color, dimmed: Boolean, modifier: Modifier, onChange: (Float, Boolean) -> Unit) {
    val change by rememberUpdatedState(onChange)
    val current by rememberUpdatedState(value)
    Canvas(
        modifier
            .semantics {
                contentDescription = tr("Volume de la piste")
                stateDescription = localPercent(current.roundToInt() / 100.0)
                progressBarRangeInfo = androidx.compose.ui.semantics.ProgressBarRangeInfo(current, 0f..100f)
                setProgress { target ->
                    change(target.coerceIn(0f, 100f), true)
                    true
                }
            }
            .pointerInput(Unit) {
                val knob = 22.dp.toPx()
                fun level(x: Float) = ((x - knob / 2) / (size.width - knob) * 100).coerceIn(0f, 100f)
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    change(level(down.position.x), true)
                    do {
                        val event = awaitPointerEvent()
                        event.changes.forEach { moved ->
                            if (moved.pressed) {
                                moved.consume()
                                change(level(moved.position.x), false)
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
    ) {
        val knob = 22.dp.toPx()
        val bar = 8.dp.toPx()
        val y = size.height / 2
        val span = size.width - knob
        drawRoundRect(Color.White.copy(alpha = 0.08f), Offset(0f, y - bar / 2), Size(size.width, bar), CornerRadius(bar / 2))
        drawRoundRect(
            color.copy(alpha = if (dimmed) 0.35f else 1f), Offset(0f, y - bar / 2),
            Size(max(span * value / 100 + knob / 2, bar), bar), CornerRadius(bar / 2),
        )
        drawCircle(Color.White, radius = knob / 2, center = Offset(span * value / 100 + knob / 2, y))
    }
}

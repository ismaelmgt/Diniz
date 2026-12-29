package app.diniz.core.designsystem.studio

import androidx.compose.foundation.Canvas
import app.diniz.core.domain.tr
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.RotateRight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizTextStyles
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * La place d'un élément posé sur une image : son centre (en proportion du cadre), sa taille (largeur d'un élément, taille
 * des lettres d'un texte, en proportion de la largeur) et son angle (en degrés, dans le sens des aiguilles).
 */
internal data class StudioPlacement(val x: Double, val y: Double, val scale: Double, val rotation: Double)

/** Un élément qu'on manipule : son identifiant, sa place, et les tailles permises. */
internal data class ManipItem(val id: String, val placement: StudioPlacement, val scaleRange: ClosedFloatingPointRange<Double>)

private enum class Grip { BODY, DELETE, RESIZE, ROTATE }

/** Ce que montre l'aperçu pendant un geste : les repères du centre, la corbeille, l'angle. */
private data class DragFeedback(
    val dragging: Boolean = false,
    val overTrash: Boolean = false,
    val centeredX: Boolean = false,
    val centeredY: Boolean = false,
    val angle: Double? = null,
    /** « Taille maximale » ou « Taille minimale » : la limite atteinte en pinçant. */
    val limit: String? = null,
)

/** La limite atteinte en pinçant jusqu'à [wanted], ou `null`. */
private fun sizeLimit(wanted: Double, range: ClosedFloatingPointRange<Double>): String? = when {
    wanted >= range.endInclusive -> tr("Taille maximale")
    wanted <= range.start -> tr("Taille minimale")
    else -> null
}

/**
 * Des éléments qu'on manipule au doigt sur l'aperçu, comme dans une story : glisser (ils s'aimantent au centre, une
 * corbeille apparaît en bas pour les jeter), pincer et tourner à deux doigts. Choisi, un élément porte un cadre : le rond
 * du haut le tourne, le coin du bas l'agrandit, la croix le retire ; le toucher encore le modifie ([onTapSelected]).
 * Tous les gestes se lisent ici, dans l'espace de l'aperçu (indépendant de l'angle de chaque élément) ; rien ne change
 * avant la fin du geste : la place finale part d'un coup ([onCommit]).
 *
 * [rect] : le cadre de l'image dans l'aperçu, en pixels ; [enabled] faux : on regarde seulement.
 */
@Composable
internal fun ManipulationCanvas(
    items: List<ManipItem>,
    rect: Rect,
    selected: String?,
    enabled: Boolean,
    snaps: Boolean,
    onSelect: (String?) -> Unit,
    onTapSelected: (String) -> Unit,
    onCommit: (String, StudioPlacement) -> Unit,
    onDelete: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** Un toucher hors des éléments, rien n'étant choisi : sa position en proportion de l'image ; `null` : rien. */
    onTapEmpty: ((x: Double, y: Double) -> Unit)? = null,
    /**
     * Comme dans une story : ni cadre ni poignées, un toucher modifie tout de suite ([onTapSelected]) ; à côté des
     * éléments, rien n'est pris (l'image dessous garde ses gestes).
     */
    story: Boolean = false,
    content: @Composable (id: String, scale: Double) -> Unit,
) {
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val sizes = remember { mutableStateMapOf<String, IntSize>() }
    var live by remember { mutableStateOf<Pair<String, StudioPlacement>?>(null) }
    var feedback by remember { mutableStateOf(DragFeedback()) }
    val latestItems by rememberUpdatedState(items)
    val latestSelected by rememberUpdatedState(selected)
    val latestRect by rememberUpdatedState(rect)
    val latestSnaps by rememberUpdatedState(snaps)
    val select by rememberUpdatedState(onSelect)
    val tapSelected by rememberUpdatedState(onTapSelected)
    val commit by rememberUpdatedState(onCommit)
    val delete by rememberUpdatedState(onDelete)
    val tapEmpty by rememberUpdatedState(onTapEmpty)
    // Sans cadre, une marge plus large pour attraper et pincer un petit texte.
    val pad = with(density) { (if (story) 14.dp else 8.dp).toPx() }
    val gripOut = with(density) { 16.dp.toPx() }
    val knobOut = with(density) { 44.dp.toPx() }
    val gripReach = with(density) { 22.dp.toPx() }
    val trashReach = with(density) { 44.dp.toPx() }
    val trashLift = with(density) { 40.dp.toPx() }

    fun placementOf(id: String): StudioPlacement? = live?.takeIf { it.first == id }?.second ?: latestItems.firstOrNull { it.id == id }?.placement
    fun centre(p: StudioPlacement, r: Rect) = Offset((r.left + p.x * r.width).toFloat(), (r.top + p.y * r.height).toFloat())
    fun rotated(v: Offset, degrees: Double): Offset {
        val a = Math.toRadians(degrees)
        return Offset((v.x * cos(a) - v.y * sin(a)).toFloat(), (v.x * sin(a) + v.y * cos(a)).toFloat())
    }
    fun gripPosition(id: String, grip: Grip): Offset? {
        val p = placementOf(id) ?: return null
        val s = sizes[id] ?: return null
        val local = when (grip) {
            Grip.DELETE -> Offset(-s.width / 2f - gripOut, -s.height / 2f - gripOut)
            Grip.RESIZE -> Offset(s.width / 2f + gripOut, s.height / 2f + gripOut)
            Grip.ROTATE -> Offset(0f, -s.height / 2f - knobOut)
            Grip.BODY -> Offset.Zero
        }
        return centre(p, latestRect) + rotated(local, p.rotation)
    }
    fun snapAngle(degrees: Double): Double {
        var value = degrees % 360
        if (value > 180) value -= 360
        if (value < -180) value += 360
        if (!latestSnaps) return value
        return listOf(-180.0, -90.0, 0.0, 90.0, 180.0).firstOrNull { abs(value - it) < 4 } ?: value
    }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val canvasW = constraints.maxWidth.toFloat()
        val canvasH = constraints.maxHeight.toFloat()
        val trashCentre = Offset(canvasW / 2, canvasH - trashLift)
        Box(
            Modifier.fillMaxSize().then(
                if (!enabled) Modifier else Modifier.pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val start = down.position
                        val r = latestRect
                        // Ce qui est sous le doigt : d'abord les poignées de l'élément choisi, puis les éléments, du dessus.
                        var target: Pair<String, Grip>? = null
                        latestSelected?.takeIf { !story }?.let { id ->
                            for (grip in listOf(Grip.DELETE, Grip.RESIZE, Grip.ROTATE)) {
                                val at = gripPosition(id, grip) ?: continue
                                if ((at - start).getDistance() < gripReach) {
                                    target = id to grip
                                    break
                                }
                            }
                        }
                        if (target == null) {
                            for (item in latestItems.asReversed()) {
                                val s = sizes[item.id] ?: continue
                                val local = rotated(start - centre(item.placement, r), -item.placement.rotation)
                                if (abs(local.x) <= s.width / 2f + pad && abs(local.y) <= s.height / 2f + pad) {
                                    target = item.id to Grip.BODY
                                    break
                                }
                            }
                        }
                        val hit = target
                        if (hit == null && story) {
                            // À côté des éléments : à deux doigts, n'importe où, on pince et on tourne l'élément choisi
                            // (le dernier touché, sinon le dernier posé) ; un doigt seul n'est pas pris (l'image garde
                            // ses gestes).
                            val base = (latestSelected ?: latestItems.lastOrNull()?.id)?.let { id -> latestItems.firstOrNull { it.id == id } }
                            var current = base?.placement
                            var pinched = false
                            var lastLimit: String? = null
                            do {
                                val event = awaitPointerEvent()
                                val now = current
                                if (base != null && now != null && event.changes.count { it.pressed } >= 2) {
                                    if (!pinched) select(base.id)
                                    pinched = true
                                    val wanted = now.scale * event.calculateZoom()
                                    val next = now.copy(scale = wanted.coerceIn(base.scaleRange), rotation = snapAngle(now.rotation + event.calculateRotation()))
                                    current = next
                                    live = base.id to next
                                    val limit = sizeLimit(wanted, base.scaleRange)
                                    if (limit != null && limit != lastLimit) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    lastLimit = limit
                                    feedback = DragFeedback(angle = next.rotation, limit = limit)
                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                }
                            } while (event.changes.any { it.pressed })
                            val final = current
                            if (pinched && base != null && final != null) {
                                live = null
                                feedback = DragFeedback()
                                if (final != base.placement) commit(base.id, final)
                            }
                            return@awaitEachGesture
                        }
                        if (hit == null) {
                            // À côté : un toucher désélectionne ; le reste (glisser une page…) n'est pas pris.
                            var moved = false
                            do {
                                val event = awaitPointerEvent()
                                if (event.changes.any { (it.position - start).getDistance() > viewConfiguration.touchSlop }) moved = true
                            } while (event.changes.any { it.pressed })
                            if (!moved && !story) {
                                val write = tapEmpty
                                when {
                                    latestSelected != null -> select(null)
                                    write != null && r.width > 0f && r.height > 0f && r.contains(start) ->
                                        write(((start.x - r.left) / r.width).toDouble().coerceIn(0.1, 0.9), ((start.y - r.top) / r.height).toDouble().coerceIn(0.08, 0.92))
                                }
                            }
                            return@awaitEachGesture
                        }
                        down.consume()
                        val (id, grip) = hit
                        val wasSelected = latestSelected == id
                        if (!wasSelected && grip == Grip.BODY) select(id)
                        val base = latestItems.firstOrNull { it.id == id } ?: return@awaitEachGesture
                        var current = base.placement
                        var rawX = current.x
                        var rawY = current.y
                        var moved = false
                        var overTrash = false
                        val reach = (start - centre(current, r)).getDistance().coerceAtLeast(1f)
                        do {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.size >= 2 && grip == Grip.BODY) {
                                // À deux doigts : pincer, tourner, et glisser ensemble.
                                val pan = event.calculatePan()
                                val wanted = current.scale * event.calculateZoom()
                                current = current.copy(
                                    scale = wanted.coerceIn(base.scaleRange),
                                    rotation = snapAngle(current.rotation + event.calculateRotation()),
                                )
                                rawX += pan.x / r.width
                                rawY += pan.y / r.height
                                current = current.copy(x = rawX.coerceIn(0.0, 1.0), y = rawY.coerceIn(0.0, 1.0))
                                moved = true
                                val limit = sizeLimit(wanted, base.scaleRange)
                                if (limit != null && limit != feedback.limit) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                feedback = DragFeedback(angle = current.rotation, limit = limit)
                            } else if (pressed.size == 1) {
                                val change = pressed.first()
                                val pos = change.position
                                if (!moved && (pos - start).getDistance() < viewConfiguration.touchSlop) continue
                                moved = true
                                when (grip) {
                                    Grip.BODY -> {
                                        val delta = change.position - change.previousPosition
                                        rawX += delta.x / r.width
                                        rawY += delta.y / r.height
                                        val centeredX = latestSnaps && abs(rawX - 0.5) < 0.015
                                        val centeredY = latestSnaps && abs(rawY - 0.5) < 0.015
                                        current = current.copy(
                                            x = (if (centeredX) 0.5 else rawX).coerceIn(0.0, 1.0),
                                            y = (if (centeredY) 0.5 else rawY).coerceIn(0.0, 1.0),
                                        )
                                        val nowOver = (pos - trashCentre).getDistance() < trashReach
                                        if (nowOver && !overTrash) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        if ((centeredX && !feedback.centeredX) || (centeredY && !feedback.centeredY)) {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                        overTrash = nowOver
                                        feedback = DragFeedback(dragging = true, overTrash = nowOver, centeredX = centeredX, centeredY = centeredY)
                                    }
                                    Grip.RESIZE -> {
                                        val distance = (pos - centre(current, r)).getDistance()
                                        current = current.copy(scale = (base.placement.scale * distance / reach).coerceIn(base.scaleRange))
                                    }
                                    Grip.ROTATE -> {
                                        val v = pos - centre(current, r)
                                        current = current.copy(rotation = snapAngle(Math.toDegrees(atan2(v.y, v.x).toDouble()) + 90))
                                        feedback = DragFeedback(angle = current.rotation)
                                    }
                                    Grip.DELETE -> Unit
                                }
                            }
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                            if (moved) live = id to current
                        } while (event.changes.any { it.pressed })
                        live = null
                        feedback = DragFeedback()
                        when {
                            grip == Grip.DELETE -> delete(id)
                            !moved && grip == Grip.BODY && (wasSelected || story) -> tapSelected(id)
                            moved && overTrash -> delete(id)
                            moved && current != base.placement -> commit(id, current)
                        }
                    }
                },
            ),
        ) {
            items.forEach { item ->
                val shown = live?.takeIf { it.first == item.id }?.second ?: item.placement
                CentredAt(centre(shown, rect)) {
                    Box(Modifier.graphicsLayer { rotationZ = shown.rotation.toFloat() }.onSizeChanged { sizes[item.id] = it }) {
                        content(item.id, shown.scale)
                    }
                }
            }
            // Le cadre de l'élément choisi et ses poignées.
            val chosen = selected?.takeIf { enabled && !story }?.let { id -> items.firstOrNull { it.id == id } }
            val chosenSize = chosen?.let { sizes[it.id] }
            if (chosen != null && chosenSize != null) {
                val shown = live?.takeIf { it.first == chosen.id }?.second ?: chosen.placement
                val c = centre(shown, rect)
                Canvas(Modifier.fillMaxSize()) {
                    rotate(shown.rotation.toFloat(), pivot = c) {
                        drawRoundRect(
                            Color.White.copy(alpha = 0.95f),
                            topLeft = Offset(c.x - chosenSize.width / 2f - pad, c.y - chosenSize.height / 2f - pad),
                            size = Size(chosenSize.width + 2 * pad, chosenSize.height + 2 * pad),
                            cornerRadius = CornerRadius(4.dp.toPx()),
                            style = Stroke(1.5.dp.toPx()),
                        )
                        drawLine(
                            Color.White, Offset(c.x, c.y - chosenSize.height / 2f - pad),
                            Offset(c.x, c.y - chosenSize.height / 2f - knobOut + 12.dp.toPx()), 1.5.dp.toPx(),
                        )
                    }
                }
                gripPosition(chosen.id, Grip.DELETE)?.let { Grip(it, Icons.Outlined.Close, filled = true) }
                gripPosition(chosen.id, Grip.RESIZE)?.let { Grip(it, Icons.Outlined.OpenInFull, filled = false) }
                gripPosition(chosen.id, Grip.ROTATE)?.let { Grip(it, Icons.Outlined.RotateRight, filled = false) }
            }
            // Pendant un geste : les repères du centre, l'angle, la corbeille.
            if (feedback.centeredX) {
                Box(Modifier.offset { IntOffset(rect.center.x.roundToInt(), rect.top.roundToInt()) }.size(1.dp, with(density) { rect.height.toDp() }).background(Color.White.copy(alpha = 0.9f)))
            }
            if (feedback.centeredY) {
                Box(Modifier.offset { IntOffset(rect.left.roundToInt(), rect.center.y.roundToInt()) }.size(with(density) { rect.width.toDp() }, 1.dp).background(Color.White.copy(alpha = 0.9f)))
            }
            feedback.angle?.let { angle ->
                BasicText(
                    feedback.limit ?: "${angle.roundToInt()}°",
                    style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.SemiBold).copy(color = StudioBlack),
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 10.dp).background(Color.White, CircleShape)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
            if (feedback.dragging) {
                val side = if (feedback.overTrash) 56.dp else 44.dp
                val half = with(density) { (side / 2).toPx() }
                Box(
                    Modifier.offset { IntOffset((trashCentre.x - half).roundToInt(), (trashCentre.y - half).roundToInt()) }
                        .size(side)
                        .background(if (feedback.overTrash) Color.White else Color.Black.copy(alpha = 0.45f), CircleShape)
                        .border(1.5.dp, Color.White, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        rememberVectorPainter(Icons.Outlined.Delete), tr("Corbeille"),
                        colorFilter = ColorFilter.tint(if (feedback.overTrash) StudioBlack else Color.White),
                        modifier = Modifier.size(if (feedback.overTrash) 22.dp else 18.dp),
                    )
                }
            }
        }
    }
}

/** Pose son contenu centré sur un point de l'aperçu, quelle que soit sa taille. */
@Composable
private fun CentredAt(point: Offset, content: @Composable () -> Unit) {
    Layout(content, Modifier.fillMaxSize()) { measurables, constraints ->
        val placeables = measurables.map { it.measure(Constraints()) }
        layout(constraints.maxWidth, constraints.maxHeight) {
            placeables.forEach { it.place((point.x - it.width / 2f).roundToInt(), (point.y - it.height / 2f).roundToInt()) }
        }
    }
}

/** Une poignée ronde du cadre, dessinée à sa place (les gestes se lisent sur l'aperçu entier). */
@Composable
private fun Grip(at: Offset, icon: ImageVector, filled: Boolean) {
    val half = with(LocalDensity.current) { 12.dp.toPx() }
    Box(
        Modifier.offset { IntOffset((at.x - half).roundToInt(), (at.y - half).roundToInt()) }.size(24.dp)
            .background(if (filled) Color.White else StudioBlack, CircleShape)
            .border(1.5.dp, Color.White, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Image(rememberVectorPainter(icon), null, colorFilter = ColorFilter.tint(if (filled) StudioBlack else Color.White), modifier = Modifier.size(13.dp))
    }
}

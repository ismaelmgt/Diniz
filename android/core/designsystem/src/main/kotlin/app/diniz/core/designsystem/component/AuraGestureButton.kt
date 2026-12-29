package app.diniz.core.designsystem.component

import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import app.diniz.core.domain.tr
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.diniz.core.designsystem.theme.DinizGradient
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.domain.MyWorkAura
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val HOLD_MS = 320L
private const val DEFAULT_CAP = 5
/** Distance du doigt pour un cran. */
private val STEP = 22.dp
/** Demi-largeur du 0 : on y reste retenu, de part et d'autre. */
private val ZERO_HOLD = 34.dp

/** La valeur sous le doigt : depuis [start], [dragUp] px vers le haut (négatif vers le bas), entre [floor] et [cap]. */
internal fun auraValue(start: Int, dragUp: Float, step: Float, zeroHold: Float, cap: Int, floor: Int = -cap): Int {
    fun position(v: Int): Float = if (v == 0) 0f else kotlin.math.sign(v.toFloat()) * (zeroHold + (kotlin.math.abs(v) - 0.5f) * step)
    val x = position(start) + dragUp
    if (kotlin.math.abs(x) <= zeroHold) return 0
    val magnitude = minOf(cap, kotlin.math.ceil((kotlin.math.abs(x) - zeroHold) / step).toInt())
    return if (x > 0) magnitude else maxOf(floor, -magnitude)
}

/**
 * Bouton Aura : les cinq crans autour du bouton gardent mon don sur cette œuvre : verts en positif, rouges en négatif,
 * et le négatif se remplit à l'envers (le miroir), l'éclat du bouton en creux.
 * Un toucher ajoute 1 point dans le sens déjà choisi. Un appui long passe en réglage : glisser vers le haut monte,
 * vers le bas descend, de −5 à +5, en passant par 0. Le 0 retient le doigt un peu plus longtemps (une vibration franche) :
 * relâcher là reprend le don. En duel, les 5 points se partagent entre les deux œuvres : rien ne se retire, le geste s'arrête à 0.
 * [mine] `null` sans compte ou avant chargement : on laisse donner, le serveur répondra.
 * [onCommit] reçoit la valeur voulue sur l'œuvre (−5 à +5 ; 0 reprend le don) ; [onFull] : toucher sur une œuvre déjà pleine.
 */
@Composable
fun AuraGestureButton(
    mine: MyWorkAura?,
    onCommit: (Int) -> Unit,
    onFull: (MyWorkAura) -> Unit,
    modifier: Modifier = Modifier,
    /** La valeur sous le doigt pendant le réglage, puis `null` au lâcher (en duel, l'autre œuvre grise ses crans au fur et à mesure). */
    onAdjust: ((Int?) -> Unit)? = null,
) {
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val commit by rememberUpdatedState(onCommit)
    val full by rememberUpdatedState(onFull)
    val adjust by rememberUpdatedState(onAdjust)
    val current by rememberUpdatedState(mine)
    var adjusting by remember { mutableStateOf(false) }
    var value by remember { mutableIntStateOf(0) }

    val given = mine?.points ?: 0
    val cap = mine?.cap ?: DEFAULT_CAP
    // Sur mon œuvre, le bouton est éteint : visible, mais il ne réagit pas.
    val own = mine?.isOwn == true
    val shown = if (adjusting) value else given
    val scale by animateFloatAsState(if (adjusting) 1.12f else 1f, label = "réglage") // i18n: nom d'animation
    val green = Brush.linearGradient(DinizGradient.positive)
    val red = Brush.linearGradient(DinizGradient.negative)

    fun tap() {
        val known = current
        val start = known?.points ?: 0
        if (known?.isDuel == true) {
            // En duel, un toucher donne toujours : 1 point de plus.
            if (maxOf(start, 0) < known.cap) commit(maxOf(start, 0) + 1) else full(known)
            return
        }
        if (kotlin.math.abs(start) < (known?.cap ?: DEFAULT_CAP)) commit(start + if (start < 0) -1 else 1) else known?.let(full)
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(44.dp)
            .alpha(if (own) 0.4f else 1f)
            .semantics {
                // Comme l'iPhone : le nom du bouton, puis sa valeur (le don en cours).
                if (own) {
                    contentDescription = tr("Ton œuvre")
                    stateDescription = tr("L'aura vient des autres")
                    return@semantics
                }
                contentDescription = tr("Aura donnée à cette œuvre")
                stateDescription = when {
                    given == 0 -> tr("Rien donné")
                    given > 0 -> tr("plus %1\$d sur %2\$d", given, cap)
                    else -> tr("moins %1\$d sur %2\$d", kotlin.math.abs(given), cap)
                }
                onClick { tap(); true }
                customActions = listOf(
                    CustomAccessibilityAction(tr("Un point de plus")) { if (given < cap) commit(given + 1); true },
                    CustomAccessibilityAction(tr("Un point de moins")) { if (given > (mine?.floor ?: -cap)) commit(given - 1); true },
                )
            }
            .pointerInput(own) {
                if (own) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val start = current?.points ?: 0
                    val capNow = current?.cap ?: DEFAULT_CAP
                    val floorNow = current?.floor ?: -DEFAULT_CAP
                    value = start
                    fun enter() {
                        if (adjusting) return
                        adjusting = true
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
                    val holding: Job = scope.launch {
                        delay(HOLD_MS)
                        enter()
                    }
                    do {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        val dy = change.position.y - down.position.y
                        // Un glissé franc entre en réglage sans attendre.
                        if (!adjusting && kotlin.math.abs(dy) > 12.dp.toPx()) {
                            holding.cancel()
                            enter()
                        }
                        if (adjusting) {
                            val next = auraValue(start, -dy, STEP.toPx(), ZERO_HOLD.toPx(), capNow, floorNow)
                            if (next != value) {
                                value = next
                                adjust?.invoke(next)
                                // Une vibration par cran ; plus franche sur le 0 (le rappel du geste) et sur ±5.
                                haptics.performHapticFeedback(
                                    if (next == 0 || kotlin.math.abs(next) == capNow) HapticFeedbackType.LongPress
                                    else HapticFeedbackType.TextHandleMove,
                                )
                            }
                        }
                        change.consume()
                    } while (change.pressed)
                    holding.cancel()
                    if (adjusting) {
                        adjusting = false
                        adjust?.invoke(null)
                        if (value != start) commit(value)
                    } else {
                        tap()
                    }
                }
            },
    ) {
        // Comme l'iPhone : toujours les cinq crans (ou plus si le plafond le demande). En duel, ceux hors de portée
        // (les points déjà mis sur l'autre œuvre) restent dessinés, presque éteints : le geste s'y arrête.
        val notches = maxOf(cap, DEFAULT_CAP)
        val levels = List(notches) { index ->
            // Le négatif se remplit à l'envers depuis le haut : les derniers crans d'abord.
            val lit = if (shown < 0) index >= notches - kotlin.math.abs(shown) else index < shown
            // Hors de portée : du côté où le don ne peut plus aller (au bout du sens choisi).
            val locked = if (shown < 0) index < notches - cap else index >= cap
            val litLevel by animateFloatAsState(if (lit) 1f else 0f, tween(150), label = "cran") // i18n: nom d'animation
            val dimLevel by animateFloatAsState(if (locked && !lit) 0.07f else 0.26f, tween(200), label = "portée") // i18n: nom d'animation
            litLevel to dimLevel
        }
        Canvas(modifier = Modifier.size(44.dp).scale(scale)) {
            val stroke = 2.4.dp.toPx()
            val inset = stroke / 2
            val span = 360f / notches
            val brush = if (shown < 0) red else green
            levels.forEachIndexed { index, (litLevel, dimLevel) ->
                fun arc(paint: Brush, alpha: Float) = drawArc(
                    brush = paint,
                    alpha = alpha,
                    startAngle = -90f + index * span + span * 0.14f,
                    sweepAngle = span * 0.72f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - stroke, size.height - stroke),
                    style = Stroke(stroke, cap = StrokeCap.Round),
                )
                if (litLevel < 1f) arc(SolidColor(Color.White), dimLevel * (1f - litLevel))
                if (litLevel > 0f) arc(brush, litLevel)
            }
        }
        if (shown < 0) {
            // Le miroir : l'éclat se vide, sur un fond sombre cerclé de blanc.
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(36.dp)
                    .scale(scale)
                    .background(Color.Black.copy(alpha = 0.78f), CircleShape)
                    .border(1.5.dp, Color.White.copy(alpha = 0.9f), CircleShape),
            ) { AuraSparkle(size = 17.dp, outline = 1.3.dp) }
        } else {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(36.dp)
                    .scale(scale)
                    .alpha(0.85f)
                    .background(Brush.linearGradient(DinizGradient.aube), CircleShape),
            ) { AuraSparkle(size = 17.dp) }
        }
        BasicText(
            if (shown == 0) "0" else "${if (shown < 0) "−" else "+"} ${kotlin.math.abs(shown)}",
            style = DinizTextStyles.ui(34.sp, FontWeight.Bold).copy(color = Color.White, shadow = Shadow(Color.Black.copy(alpha = 0.5f), blurRadius = 12f)),
            maxLines = 1,
            softWrap = false,
            // La bulle déborde du bouton (44 dp) : sans cela, « + 3 » serait coupé en « + ».
            modifier = Modifier
                .wrapContentSize(unbounded = true)
                .offset(y = (-56).dp)
                .alpha(if (adjusting) 1f else 0f),
        )
    }
}

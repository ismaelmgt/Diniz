package app.diniz.core.designsystem.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Les sens d'un glissé qui ferment une page plein écran (jamais vers le haut). */
enum class ShrinkDirection { RIGHT, LEFT, DOWN }

/**
 * Jusqu'où un déplacement mène la fermeture, de 0 à 1 ([span] : la longueur d'un geste entier) : seul compte un
 * mouvement franc (l'axe dominant au moins 1,5 fois l'autre) dans un sens permis ; vers le haut, ou de biais, jamais.
 */
internal fun shrinkReach(t: Offset, directions: Set<ShrinkDirection>, span: Float): Float {
    val along = when {
        abs(t.x) > abs(t.y) * 1.5f -> when {
            t.x > 0f -> if (ShrinkDirection.RIGHT in directions) t.x else 0f
            else -> if (ShrinkDirection.LEFT in directions) -t.x else 0f
        }
        t.y > abs(t.x) * 1.5f -> if (ShrinkDirection.DOWN in directions) t.y else 0f
        else -> 0f
    }
    return (along.coerceAtLeast(0f) / span).coerceIn(0f, 1f)
}

/**
 * Fermer une œuvre ouverte en plein écran, partout de la même façon : un glissé franc vers la droite ([directions]
 * ajoute d'autres sens : une story ferme aussi vers la gauche et vers le bas), la page suit le
 * doigt (de côté comme en hauteur) en rétrécissant, coins arrondis ; relâchée assez loin, elle finit de rétrécir et se
 * ferme. [canStart] dit si le glissé peut fermer depuis ce point (en dp, depuis le coin haut gauche de la page) : un
 * carrousel ne ferme que depuis le bord gauche ; dans un fil, le bord gauche remonte d'abord à l'œuvre d'avant.
 *
 * Le glissé, une fois reconnu, garde le doigt pour lui jusqu'au lâcher : les boutons de la page sous le doigt (le nom
 * de l'artiste, une carte du portefeuille) ne le prennent pas pour un toucher.
 */
@Composable
fun Modifier.shrinkToClose(
    directions: Set<ShrinkDirection> = setOf(ShrinkDirection.RIGHT),
    canStart: (DpOffset) -> Boolean = { true },
    onClose: () -> Unit,
): Modifier {
    val scope = rememberCoroutineScope()
    val drag = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    val density = LocalDensity.current
    // L'avancée du geste se mesure sur 320 : au-delà de 0,35, le lâcher ferme.
    val span = with(density) { 320.dp.toPx() }
    // Le bas de l'écran appartient à la barre de lecture : y glisser fait avancer la vidéo, jamais fermer.
    val bottomGuard = with(density) { 110.dp.toPx() }
    val allowed by rememberUpdatedState(canStart)
    val close by rememberUpdatedState(onClose)
    val ways by rememberUpdatedState(directions)
    return this
        .graphicsLayer {
            val progress = shrinkReach(drag.value, ways, span)
            val scale = 1f - 0.45f * progress
            scaleX = scale
            scaleY = scale
            translationX = drag.value.x * 0.5f
            translationY = drag.value.y * 0.5f
            alpha = 1f - 0.6f * progress
            shape = RoundedCornerShape((44 * progress).dp)
            clip = true
        }
        .pointerInput(Unit) {
            awaitEachGesture {
                // La passe initiale : la page voit le doigt avant son carrousel ou son fil, et peut le garder.
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                if (down.position.y > size.height - bottomGuard) return@awaitEachGesture
                val start = with(density) { DpOffset(down.position.x.toDp(), down.position.y.toDp()) }
                val slop = viewConfiguration.touchSlop
                // Un glissé franc dans un sens qui ferme, depuis un point d'où l'on peut fermer ; sinon le doigt reste libre.
                while (true) {
                    val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
                        ?: return@awaitEachGesture
                    if (!change.pressed || change.isConsumed) return@awaitEachGesture
                    val moved = change.position - down.position
                    if (moved.getDistance() > slop) {
                        if (shrinkReach(moved, ways, span) > 0f && allowed(start)) {
                            change.consume()
                            break
                        }
                        return@awaitEachGesture
                    }
                }
                val velocity = VelocityTracker()
                velocity.addPosition(down.uptimeMillis, down.position)
                var last = Offset.Zero
                while (true) {
                    val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                    // Le lâcher aussi est gardé : aucun bouton dessous ne le prend pour un toucher.
                    change.consume()
                    if (!change.pressed) break
                    velocity.addPosition(change.uptimeMillis, change.position)
                    last = change.position - down.position
                    scope.launch { drag.snapTo(last) }
                }
                // Lâchée assez loin, ou lancée assez fort : elle finit de rétrécir et se ferme.
                val speed = velocity.calculateVelocity()
                val predicted = last + Offset(speed.x, speed.y) * 0.25f
                val reached = shrinkReach(last, ways, span)
                scope.launch {
                    if (reached > 0.35f || shrinkReach(predicted, ways, span) >= 1f) {
                        drag.animateTo(if (reached > 0f) last / reached else last, tween(180))
                        close()
                    } else {
                        drag.animateTo(Offset.Zero)
                    }
                }
            }
        }
}

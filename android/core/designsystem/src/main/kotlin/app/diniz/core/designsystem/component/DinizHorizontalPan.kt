package app.diniz.core.designsystem.component

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import kotlin.math.abs

/**
 * Un glissé horizontal posé dans ce qui défile à la verticale (une ligne qu'on écarte, une page qu'on referme), comme
 * DinizHorizontalPan sur l'iPhone : il ne démarre que sur un mouvement franchement horizontal (|dx| > 1,5 |dy|), et
 * laisse sinon tout le geste au défilement, qui n'est jamais bloqué, même parti de lui.
 *
 * @param accepts au premier mouvement net : le sens physique (vers la droite ou non, jamais retourné par la langue) et
 *   l'endroit où le doigt s'est posé (repère de la fenêtre) ; faux, le glissé ne démarre pas (une zone qui défile
 *   elle-même, un sens qui ne sert à rien ici).
 * @param onDrag chaque pas, en px (négatif vers la gauche).
 * @param onRelease la vitesse au lâcher, en px/s (négative vers la gauche) ; 0 si le geste est annulé.
 */
fun Modifier.dinizHorizontalPan(
    enabled: Boolean = true,
    accepts: (towardsRight: Boolean, downInWindow: Offset) -> Boolean,
    onDrag: (Float) -> Unit,
    onRelease: (Float) -> Unit,
): Modifier = if (!enabled) this else composed {
    val accept by rememberUpdatedState(accepts)
    val drag by rememberUpdatedState(onDrag)
    val release by rememberUpdatedState(onRelease)
    val place = remember { arrayOfNulls<LayoutCoordinates>(1) }
    onGloballyPositioned { place[0] = it }.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val inWindow = place[0]?.takeIf { it.isAttached }?.localToWindow(down.position) ?: down.position
            var total = Offset.Zero
            // Jusqu'au premier mouvement net : à qui revient le geste.
            while (true) {
                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                if (!change.pressed || change.isConsumed) return@awaitEachGesture
                total += change.positionChange()
                if (total.getDistance() > viewConfiguration.touchSlop) {
                    if (abs(total.x) <= abs(total.y) * 1.5f || !accept(total.x > 0f, inWindow)) return@awaitEachGesture
                    change.consume()
                    drag(total.x)
                    break
                }
            }
            val tracker = VelocityTracker()
            tracker.addPosition(down.uptimeMillis, down.position)
            while (true) {
                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                if (change == null) {
                    release(0f)
                    return@awaitEachGesture
                }
                tracker.addPosition(change.uptimeMillis, change.position)
                if (!change.pressed) {
                    release(tracker.calculateVelocity().x)
                    return@awaitEachGesture
                }
                val dx = change.positionChange().x
                change.consume()
                if (dx != 0f) drag(dx)
            }
        }
    }
}

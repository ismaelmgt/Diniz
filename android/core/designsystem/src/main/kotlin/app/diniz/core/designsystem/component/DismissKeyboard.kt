package app.diniz.core.designsystem.component

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/** Partout : un glissé franc vers le bas referme le clavier (le geste continue de faire défiler l'écran). */
fun Modifier.dismissKeyboardOnSwipeDown(): Modifier = composed {
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val threshold = with(LocalDensity.current) { 40.dp.toPx() }
    pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break
                val dy = change.position.y - down.position.y
                if (dy > threshold && dy > abs(change.position.x - down.position.x) * 1.5f) {
                    keyboard?.hide()
                    focus.clearFocus()
                    break
                }
            }
        }
    }
}

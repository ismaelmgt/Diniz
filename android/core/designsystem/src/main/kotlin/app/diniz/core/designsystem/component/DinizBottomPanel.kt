package app.diniz.core.designsystem.component

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTheme
import kotlinx.coroutines.launch

/**
 * Panneau qui monte du bas et recouvre tout l'écran, barre d'onglets comprise (comme une feuille iOS) :
 * grands coins arrondis et poignée. Toucher le voile, « retour » ou un glissé vers le bas le ferme.
 *
 * Comme sur l'iPhone : un glissé vers le bas referme d'abord le clavier ; tant qu'il est ouvert, ce glissé ne ferme pas
 * le panneau (ce qu'on vient d'écrire reste). Le panneau s'arrête sous la barre d'état ; [scrollable] fait défiler un
 * contenu plus haut que l'écran (à laisser éteint quand le contenu défile déjà lui-même).
 *
 * [layer] dit quand il se referme de lui-même au retour dans l'app (DinizResume) : un menu, un choix ou une confirmation
 * après une minute dehors ; ce qu'on écrit ([DinizLayer.WORK]) jamais.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DinizBottomPanel(
    onDismiss: () -> Unit,
    scrollable: Boolean = false,
    layer: DinizLayer = DinizLayer.TRANSIENT,
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        DinizLayerEffect(layer, onDismiss)
        val density = LocalDensity.current
        val scope = rememberCoroutineScope()
        val dismiss by rememberUpdatedState(onDismiss)
        val keyboardUp by rememberUpdatedState(WindowInsets.isImeVisible)
        var offset by remember { mutableFloatStateOf(0f) }
        var height by remember { mutableIntStateOf(0) }
        val closeAt = with(density) { 110.dp.toPx() }
        val flingAt = with(density) { 900.dp.toPx() }

        fun settle(velocity: Float) {
            val close = offset > closeAt || (velocity > flingAt && offset > 0f)
            scope.launch {
                if (close) {
                    animate(offset, height.toFloat().coerceAtLeast(offset), animationSpec = tween(180)) { v, _ -> offset = v }
                    dismiss()
                } else {
                    animate(offset, 0f, animationSpec = spring()) { v, _ -> offset = v }
                }
            }
        }

        val dragState = rememberDraggableState { delta -> offset = (offset + delta).coerceAtLeast(0f) }
        // Un contenu qui défile : arrivé en haut, le glissé vers le bas emporte le panneau ; remonter le ramène d'abord.
        val follow = remember {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (available.y < 0f && offset > 0f) {
                        val used = available.y.coerceAtLeast(-offset)
                        offset += used
                        return Offset(0f, used)
                    }
                    return Offset.Zero
                }

                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                    if (available.y > 0f && source == NestedScrollSource.UserInput && !keyboardUp) {
                        offset += available.y
                        return Offset(0f, available.y)
                    }
                    return Offset.Zero
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    if (offset > 0f) {
                        settle(available.y)
                        return available
                    }
                    return Velocity.Zero
                }
            }
        }

        BoxWithConstraints(
            contentAlignment = Alignment.BottomCenter,
            modifier = Modifier
                .fillMaxSize()
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
        ) {
            val top = with(density) { WindowInsets.statusBars.getTop(this).toDp() }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxHeight - top - 10.dp)
                    .graphicsLayer { translationY = offset }
                    .onSizeChanged { height = it.height }
                    .background(DinizTheme.colors.background, RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
                    .dismissKeyboardOnSwipeDown()
                    .nestedScroll(follow)
                    .draggable(
                        state = dragState,
                        orientation = Orientation.Vertical,
                        enabled = !keyboardUp,
                        onDragStopped = { velocity -> settle(velocity) },
                    )
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(start = DinizSpacing.xl, end = DinizSpacing.xl, bottom = DinizSpacing.xl),
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(vertical = DinizSpacing.sm)
                        .size(width = 36.dp, height = 5.dp)
                        .background(DinizTheme.colors.border, RoundedCornerShape(3.dp)),
                )
                if (scrollable) {
                    Column(Modifier.verticalScroll(rememberScrollState())) { content() }
                } else {
                    content()
                }
            }
        }
    }
}

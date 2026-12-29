package app.diniz.core.designsystem.component

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.tr
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Tirer vers le bas pour recharger, comme `.refreshable` sur l'iPhone : depuis le haut d'une liste (ou de la première
 * œuvre d'un fil), un tiré fait descendre une roue ; lâchée assez bas, elle tourne et [onRefresh] part. La roue reste le
 * temps de [refreshing] (au moins un instant, pour qu'on la voie). [content] doit défiler (liste, pager, défilement).
 * [indicatorTop] : où la roue s'arrête (sous un en-tête posé par-dessus, par exemple), [light] pour un fond sombre.
 */
@Composable
fun DinizRefreshBox(
    refreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    indicatorTop: Dp = 12.dp,
    light: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val refresh by rememberUpdatedState(onRefresh)
    val loading by rememberUpdatedState(refreshing)
    val trigger = with(density) { 72.dp.toPx() }
    val rest = with(density) { 48.dp.toPx() }
    var pull by remember { mutableFloatStateOf(0f) }
    var spinning by remember { mutableStateOf(false) }

    // Le rechargement lancé : la roue tourne au moins un instant, puis jusqu'à la fin du chargement, et remonte.
    LaunchedEffect(spinning) {
        if (!spinning) return@LaunchedEffect
        delay(600)
        snapshotFlow { loading }.first { !it }
        animate(pull, 0f, animationSpec = tween(220)) { v, _ -> pull = v }
        spinning = false
    }

    val connection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                // On remonte pendant le tiré : la roue remonte d'abord.
                if (available.y < 0f && pull > 0f && !spinning && source == NestedScrollSource.UserInput) {
                    val used = available.y.coerceAtLeast(-pull)
                    pull += used
                    return Offset(0f, used)
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                // Le contenu est déjà en haut : ce qui reste du geste tire la roue, avec de la résistance.
                if (available.y > 0f && !spinning && source == NestedScrollSource.UserInput) {
                    pull = (pull + available.y * 0.5f).coerceAtMost(trigger * 1.6f)
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (spinning || pull <= 0f) return Velocity.Zero
                if (pull >= trigger) {
                    spinning = true
                    refresh()
                    scope.launch { animate(pull, rest, animationSpec = spring()) { v, _ -> pull = v } }
                } else {
                    scope.launch { animate(pull, 0f, animationSpec = spring()) { v, _ -> pull = v } }
                }
                return available
            }
        }
    }

    Box(modifier.nestedScroll(connection)) {
        // Le contenu descend avec le doigt et laisse la place à la roue (comme l'iPhone).
        Box(Modifier.graphicsLayer { translationY = pull }, content = content)
        if (pull > 0f || spinning) {
            val progress = (pull / trigger).coerceIn(0f, 1f)
            val tint = if (light) Color.White else DinizTheme.colors.textSecondary
            val turn by rememberInfiniteTransition(label = "roue").animateFloat(
                initialValue = 0f, targetValue = 360f,
                animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart), label = "tour",
            )
            Canvas(
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = indicatorTop)
                    .size(24.dp)
                    .graphicsLayer {
                        translationY = pull - rest
                        alpha = if (spinning) 1f else progress
                        rotationZ = if (spinning) turn else progress * 270f
                    }
                    .semantics { contentDescription = tr("Chargement…") },
            ) {
                drawArc(
                    color = tint,
                    startAngle = -90f,
                    sweepAngle = if (spinning) 280f else 300f * progress,
                    useCenter = false,
                    style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round),
                )
            }
        }
    }
}

/** La même chose quand le rechargement est une fonction qu'on attend ([refresh]) : la roue tourne jusqu'à sa fin. */
@Composable
fun DinizRefreshBox(
    refresh: suspend () -> Unit,
    modifier: Modifier = Modifier,
    indicatorTop: Dp = 12.dp,
    light: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val scope = rememberCoroutineScope()
    val action by rememberUpdatedState(refresh)
    var busy by remember { mutableStateOf(false) }
    DinizRefreshBox(
        refreshing = busy,
        onRefresh = {
            busy = true
            scope.launch {
                try {
                    action()
                } finally {
                    busy = false
                }
            }
        },
        modifier = modifier,
        indicatorTop = indicatorTop,
        light = light,
        content = content,
    )
}

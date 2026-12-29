package app.diniz.core.designsystem.studio

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import app.diniz.core.domain.tr
import androidx.compose.ui.semantics.customActions
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import kotlin.math.abs
import kotlin.math.roundToInt

internal val StudioBlack = Color(0xFF0A0A0B)

/** La barre du haut de la création : des mots, jamais de bouton ; l'action principale à droite, en gras. */
@Composable
internal fun StudioBar(leading: String, title: String, trailing: String?, enabled: Boolean = true, onLeading: () -> Unit, onTrailing: () -> Unit = {}) {
    StudioBarLayout(
        leading = {
            BasicText(
                leading, style = DinizTextStyles.ui(if (leading == "‹") 24.sp else DinizFontSize.bodyLarge).copy(color = Color.White.copy(alpha = 0.8f)),
                modifier = Modifier.widthIn(min = 44.dp).clickable(role = Role.Button, onClick = onLeading).padding(vertical = 10.dp),
            )
        },
        title = title,
    ) {
        if (trailing != null) BasicText(
            trailing, style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = Color.White.copy(alpha = if (enabled) 1f else 0.35f)),
            // Touchable bien au-delà des lettres (« OK » est court) ; le mot reste calé sur le bord.
            modifier = Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onTrailing).padding(vertical = 12.dp, horizontal = StudioBarTouch),
        )
    }
}

/** Autour de l'action de droite : la marge qui se touche mais ne se voit pas. */
internal val StudioBarTouch = 16.dp

/**
 * Les mots de côté en entier, le titre au centre de l'écran tant qu'il tient ; trop long (le nom d'un morceau), il glisse
 * dans la place qui reste entre les deux, puis se coupe. Il ne passe jamais par-dessus.
 * [trailing] garde une marge de [StudioBarTouch] à gauche et à droite.
 */
@Composable
internal fun StudioBarLayout(leading: @Composable () -> Unit, title: String, trailing: @Composable () -> Unit) {
    androidx.compose.ui.layout.Layout(
        contents = listOf(
            leading,
            {
                BasicText(
                    title, style = DinizTextStyles.ui(16.sp, FontWeight.SemiBold).copy(color = Color.White),
                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            },
            trailing,
        ),
        modifier = Modifier.fillMaxWidth().height(48.dp).padding(horizontal = DinizSpacing.lg),
    ) { (sideLeft, center, sideRight), constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val around = StudioBarTouch.roundToPx()
        val gap = DinizSpacing.md.roundToPx()
        val left = sideLeft.first().measure(loose)
        val right = sideRight.firstOrNull()?.measure(loose)
        val start = left.width + gap
        val end = width - (right?.let { it.width - 2 * around } ?: 0) - gap
        val middle = center.first().measure(loose.copy(maxWidth = (end - start).coerceAtLeast(0)))
        layout(width, height) {
            left.place(0, (height - left.height) / 2)
            middle.place(((width - middle.width) / 2).coerceIn(start, maxOf(start, end - middle.width)), (height - middle.height) / 2)
            right?.place(width - right.width + around, (height - right.height) / 2)
        }
    }
}

/** Un choix en mots : le choisi en blanc, souligné ; les autres en retrait. */
@Composable
internal fun <T> StudioWords(
    options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit, modifier: Modifier = Modifier,
    textSize: TextUnit = DinizFontSize.bodyLarge, spacing: Int = 22, underlineRow: Boolean = true,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(spacing.dp),
        modifier = modifier.horizontalScroll(rememberScrollState()).drawBehind {
            if (underlineRow) drawLine(Color.White.copy(alpha = 0.12f), Offset(0f, size.height - 1f), Offset(size.width, size.height - 1f), 1f)
        },
    ) {
        options.forEach { option ->
            val on = option == selected
            BasicText(
                label(option),
                style = DinizTextStyles.ui(textSize, if (on) FontWeight.SemiBold else FontWeight.Normal).copy(color = Color.White.copy(alpha = if (on) 1f else 0.55f)),
                modifier = Modifier
                    .semantics { this.selected = on }
                    .clickable(role = Role.Tab) { onSelect(option) }
                    .drawBehind { if (on) drawRect(Color.White, Offset(0f, this.size.height - 2.dp.toPx()), Size(this.size.width, 2.dp.toPx())) }
                    .padding(vertical = 8.dp),
            )
        }
    }
}

@Composable
internal fun StudioLabel(text: String, modifier: Modifier = Modifier) = BasicText(
    text.uppercase(), style = DinizTextStyles.ui(DinizFontSize.label, FontWeight.Medium).copy(color = Color.White.copy(alpha = 0.45f), letterSpacing = 1.6.sp),
    modifier = modifier,
)

/** Où en est l'envoi d'un original : un anneau qui se remplit, une coche quand il est reçu. */
@Composable
internal fun StudioRing(progress: Float, size: Int = 16, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size.dp).semantics { contentDescription = if (progress >= 1f) tr("Envoyé") else tr("Envoi %1\$s %%", (progress * 100).roundToInt()) }) {
        if (progress >= 1f) {
            drawCircle(Color.White)
            val s = this.size.width
            drawLine(Color.Black, Offset(s * 0.28f, s * 0.52f), Offset(s * 0.44f, s * 0.68f), 2.2f, StrokeCap.Round)
            drawLine(Color.Black, Offset(s * 0.44f, s * 0.68f), Offset(s * 0.74f, s * 0.36f), 2.2f, StrokeCap.Round)
        } else {
            drawCircle(Color.Black.copy(alpha = 0.55f))
            drawCircle(Color.White.copy(alpha = 0.35f), style = Stroke(2.dp.toPx()))
            drawArc(Color.White, -90f, 360f * progress.coerceAtLeast(0.02f), false, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
        }
    }
}

/** Un curseur fin : la part remplie en blanc, une pastille ; la valeur à droite. */
@Composable
internal fun StudioSlider(title: String, value: Float, onChange: (Float) -> Unit, modifier: Modifier = Modifier, valueLabel: String? = null) {
    val current by rememberUpdatedState(onChange)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = modifier.fillMaxWidth()) {
        BasicText(title, style = DinizTextStyles.ui(DinizFontSize.body).copy(color = Color.White.copy(alpha = 0.7f)))
        Canvas(
            Modifier.weight(1f).height(26.dp)
                .semantics { contentDescription = "$title ${value.roundToInt()}" }
                .pointerInput(Unit) {
                    detectTapGestures { current((it.x / size.width * 100f).coerceIn(0f, 100f)) }
                }
                .pointerInput(Unit) {
                    detectDragGestures { change, _ -> current((change.position.x / size.width * 100f).coerceIn(0f, 100f)) }
                },
        ) {
            val y = size.height / 2
            val x = size.width * value / 100f
            drawLine(Color.White.copy(alpha = 0.2f), Offset(0f, y), Offset(size.width, y), 2.dp.toPx(), StrokeCap.Round)
            drawLine(Color.White, Offset(0f, y), Offset(x, y), 2.dp.toPx(), StrokeCap.Round)
            drawCircle(Color.Black.copy(alpha = 0.4f), 9.dp.toPx(), Offset(x, y + 1.dp.toPx()))
            drawCircle(Color.White, 8.dp.toPx(), Offset(x, y))
        }
        BasicText(valueLabel ?: "${value.roundToInt()}", style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = Color.White), modifier = Modifier.width(if (valueLabel == null) 32.dp else 48.dp))
    }
}

/** Une règle centrée sur zéro : la valeur au-dessus, le trait plein du zéro jusqu'à elle ; on la fait glisser. */
@Composable
internal fun StudioRuler(value: Float, range: ClosedFloatingPointRange<Float>, unit: String = "", onChange: (Float) -> Unit) {
    val current by rememberUpdatedState(onChange)
    val latest by rememberUpdatedState(value)
    var start by remember { mutableFloatStateOf(0f) }
    val rounded = value.roundToInt()
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp)) {
        BasicText(
            "${if (rounded > 0) "+" else if (rounded < 0) "−" else ""}${abs(rounded)}$unit",
            style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = Color.White),
        )
        Canvas(
            Modifier.fillMaxWidth().height(24.dp).padding(top = 6.dp)
                .semantics { contentDescription = tr("Valeur %1\$s", rounded) }
                .pointerInput(range) {
                    detectDragGestures(onDragStart = { start = latest }) { change, _ ->
                        val span = range.endInclusive - range.start
                        val next = start + (change.position.x - change.previousPosition.x) / size.width * span
                        start = next.coerceIn(range.start, range.endInclusive)
                        current(start.roundToInt().toFloat())
                    }
                }
                .pointerInput(Unit) { detectTapGestures(onDoubleTap = { current(0f) }) },
        ) {
            val span = range.endInclusive - range.start
            val f = (value - range.start) / span
            val zero = (0f - range.start) / span
            for (k in 0..40) {
                val x = size.width * k / 40f
                val tall = k % 5 == 0
                drawLine(
                    Color.White.copy(alpha = if (k == 20) 1f else if (tall) 0.45f else 0.25f),
                    Offset(x, if (tall) 0f else 4.dp.toPx()), Offset(x, if (tall) 14.dp.toPx() else 12.dp.toPx()), 1f,
                )
            }
            drawLine(Color.White, Offset(minOf(f, zero) * size.width, 7.dp.toPx()), Offset(maxOf(f, zero) * size.width, 7.dp.toPx()), 2.dp.toPx())
            drawLine(Color.White, Offset(f * size.width, -3.dp.toPx()), Offset(f * size.width, 17.dp.toPx()), 2.dp.toPx(), StrokeCap.Round)
        }
    }
}

/** Une ligne d'option : l'intitulé, le détail en retrait, un chevron. */
@Composable
internal fun StudioRow(title: String, detail: String, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)
            .drawBehind { drawLine(Color.White.copy(alpha = 0.08f), Offset(0f, 0f), Offset(size.width, 0f), 1f) }
            .padding(horizontal = DinizSpacing.lg, vertical = 12.dp),
    ) {
        BasicText(title, style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = Color.White))
        Box(Modifier.weight(1f))
        BasicText(
            detail, maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = DinizTextStyles.ui(DinizFontSize.body).copy(color = Color.White.copy(alpha = 0.55f)), modifier = Modifier.widthIn(max = 200.dp),
        )
        BasicText("  ›", style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = Color.White.copy(alpha = 0.4f)))
    }
}

/** Une action en mot : blanche et grasse quand elle est la principale, en retrait sinon. */
@Composable
internal fun StudioAction(title: String, primary: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) = Box(
    // Touchable sur 44 dp de haut et au moins 48 de large, pas seulement sur ses lettres.
    modifier.clickable(role = Role.Button, onClick = onClick).defaultMinSize(minWidth = 48.dp, minHeight = 44.dp),
    contentAlignment = Alignment.Center,
) {
    BasicText(
        title,
        style = DinizTextStyles.ui(DinizFontSize.body, if (primary) FontWeight.SemiBold else FontWeight.Normal).copy(color = Color.White.copy(alpha = if (primary) 1f else 0.75f)),
    )
}

@Composable
internal fun StudioNumber(n: Int, size: Int = 17) = Box(Modifier.size(size.dp).background(Color.White, CircleShape), contentAlignment = Alignment.Center) {
    BasicText("$n", style = DinizTextStyles.ui((size * 0.6f).sp, FontWeight.Bold).copy(color = Color.Black))
}

internal fun clockOf(ms: Long): String {
    val seconds = (ms / 1000.0).roundToInt().coerceAtLeast(0)
    return "%d:%02d".format(seconds / 60, seconds % 60)
}

/**
 * Une vignette du carrousel qu'on déplace : un appui long la soulève, on la fait glisser, et au lâcher elle prend la
 * place sous elle ([step] : la largeur d'une vignette et de son écart).
 */
@Composable
internal fun Modifier.reorderable(index: Int, count: Int, step: androidx.compose.ui.unit.Dp, onMove: (Int, Int) -> Unit): Modifier {
    var offset by remember { mutableFloatStateOf(0f) }
    var lifted by remember { mutableStateOf(false) }
    val currentIndex by rememberUpdatedState(index)
    val currentCount by rememberUpdatedState(count)
    val move by rememberUpdatedState(onMove)
    val stepPx = with(androidx.compose.ui.platform.LocalDensity.current) { step.toPx() }
    return this
        .zIndex(if (lifted) 1f else 0f)
        .graphicsLayer {
            translationX = offset
            val scale = if (lifted) 1.15f else 1f
            scaleX = scale
            scaleY = scale
            shadowElevation = if (lifted) 16f else 0f
        }
        .pointerInput(Unit) {
            detectDragGesturesAfterLongPress(
                onDragStart = { lifted = true },
                onDragEnd = {
                    val target = (currentIndex + (offset / stepPx).roundToInt()).coerceIn(0, currentCount - 1)
                    lifted = false
                    offset = 0f
                    if (target != currentIndex) move(currentIndex, target)
                },
                onDragCancel = {
                    lifted = false
                    offset = 0f
                },
            ) { change, amount ->
                change.consume()
                offset += amount.x
            }
        }
        .semantics {
            customActions = listOfNotNull(
                androidx.compose.ui.semantics.CustomAccessibilityAction(tr("Avancer d'une place")) { move(currentIndex, (currentIndex - 1).coerceAtLeast(0)); true }
                    .takeIf { currentIndex > 0 },
                androidx.compose.ui.semantics.CustomAccessibilityAction(tr("Reculer d'une place")) { move(currentIndex, (currentIndex + 1).coerceAtMost(currentCount - 1)); true }
                    .takeIf { currentIndex < currentCount - 1 },
            )
        }
}


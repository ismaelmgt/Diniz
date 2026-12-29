package app.diniz.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.domain.TextLayer
import app.diniz.core.domain.TextStyle
import app.diniz.core.domain.TextFont
import app.diniz.core.designsystem.theme.DinizFonts
import androidx.compose.ui.unit.TextUnit
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/**
 * Un texte écrit par-dessus une image, à la taille de l'image affichée : les mêmes proportions que le rendu du serveur
 * (taille des lettres en proportion de la largeur), pour que l'aperçu et l'œuvre publiée se ressemblent.
 */
@Composable
fun TextLayerView(layer: TextLayer, width: Dp, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val sizePx = with(density) { (layer.size * width.toPx()).toFloat().coerceAtLeast(8f) }
    val fontSize = with(density) { sizePx.toSp() }
    val padH = with(density) { (sizePx * if (layer.style == TextStyle.BANDEAU) 0.45f else 0.15f).toDp() }
    val padV = with(density) { (sizePx * if (layer.style == TextStyle.BANDEAU) 0.3f else 0.1f).toDp() }
    val radius = with(density) { (sizePx * 0.3f).toDp() }
    val ink = parseHexColor(layer.color) ?: Color.White
    val base = textLayerStyle(layer.fontKey, fontSize)
    BasicText(
        layer.text,
        style = base.copy(
            color = if (layer.style == TextStyle.BANDEAU) readableOn(layer.color) else ink,
            textAlign = textAlignOf(layer.align),
            lineHeight = fontSize * 1.2f,
        ),
        modifier = modifier
            .rotate(layer.rotation.toFloat())
            .then(if (layer.style == TextStyle.BANDEAU) Modifier.background(ink, RoundedCornerShape(radius)) else Modifier)
            .padding(horizontal = padH, vertical = padV),
    )
}

/** La police d'un texte par-dessus, à cette taille : les mêmes fichiers que le serveur. */
fun textLayerStyle(font: TextFont, size: TextUnit): androidx.compose.ui.text.TextStyle = when (font) {
    TextFont.TITRE -> DinizTextStyles.oeuvre(size)
    TextFont.AUTO, TextFont.SIMPLE -> DinizTextStyles.ui(size, FontWeight.SemiBold)
    TextFont.MACHINE -> androidx.compose.ui.text.TextStyle(fontFamily = DinizFonts.machine, fontSize = size)
    TextFont.AFFICHE -> androidx.compose.ui.text.TextStyle(fontFamily = DinizFonts.affiche, fontSize = size)
    TextFont.MANUSCRIT -> androidx.compose.ui.text.TextStyle(fontFamily = DinizFonts.manuscrit, fontSize = size)
    TextFont.ELEGANT -> androidx.compose.ui.text.TextStyle(fontFamily = DinizFonts.elegant, fontSize = size)
    TextFont.ARRONDI -> androidx.compose.ui.text.TextStyle(fontFamily = DinizFonts.arrondi, fontSize = size)
}

fun textAlignOf(align: app.diniz.core.domain.TextAlign): TextAlign = when (align) {
    app.diniz.core.domain.TextAlign.CENTER -> TextAlign.Center
    app.diniz.core.domain.TextAlign.LEFT -> TextAlign.Start
    app.diniz.core.domain.TextAlign.RIGHT -> TextAlign.End
}

/** Le noir ou le blanc, le plus lisible sur ce fond (la même règle que le serveur). */
fun readableOn(hex: String): Color {
    val c = parseHexColor(hex) ?: return Color.White
    val luminance = 0.299 * c.red * 255 + 0.587 * c.green * 255 + 0.114 * c.blue * 255
    return if (luminance > 150) Color(0xFF0A0A0B) else Color.White
}

/** Le cadre où l'image est dessinée dans une boîte : entière (`fills` faux) ou remplissant la boîte. */
fun displayedRect(aspect: Double, boxWidth: Float, boxHeight: Float, fills: Boolean): Rect {
    if (aspect <= 0 || boxWidth <= 0 || boxHeight <= 0) return Rect(0f, 0f, boxWidth, boxHeight)
    val boxAspect = boxWidth / boxHeight
    val widthLed = if (fills) aspect < boxAspect else aspect > boxAspect
    val w = if (widthLed) boxWidth else (boxHeight * aspect).toFloat()
    val h = if (widthLed) (boxWidth / aspect).toFloat() else boxHeight
    return Rect((boxWidth - w) / 2, (boxHeight - h) / 2, (boxWidth + w) / 2, (boxHeight + h) / 2)
}

/**
 * Pose chaque enfant centré sur son point (en proportion du cadre `rect`) : les textes et les éléments par-dessus
 * gardent leur place quelle que soit leur taille.
 */
@Composable
fun CenteredOn(rect: Rect, points: List<Pair<Double, Double>>, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier.fillMaxSize()) { measurables, constraints ->
        val placeables = measurables.map { it.measure(Constraints()) }
        layout(constraints.maxWidth, constraints.maxHeight) {
            placeables.forEachIndexed { i, p ->
                val (x, y) = points.getOrElse(i) { 0.5 to 0.5 }
                val cx = rect.left + x * rect.width
                val cy = rect.top + y * rect.height
                p.place((cx - p.width / 2.0).roundToInt(), (cy - p.height / 2.0).roundToInt())
            }
        }
    }
}

/**
 * Les textes d'une photo qui n'apparaissent qu'un temps : dessinés pendant qu'on la regarde, chacun à son moment (le
 * temps compte depuis que la photo est à l'écran).
 */
@Composable
fun TimedTextsOverlay(texts: List<TextLayer>, aspect: Double, fills: Boolean, isActive: Boolean, modifier: Modifier = Modifier) {
    var elapsed by remember { mutableDoubleStateOf(-1.0) }
    LaunchedEffect(isActive) {
        elapsed = -1.0
        if (!isActive) return@LaunchedEffect
        val start = System.nanoTime()
        while (true) {
            elapsed = (System.nanoTime() - start) / 1e9
            delay(100)
        }
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val rect = with(density) { displayedRect(aspect, maxWidth.toPx(), maxHeight.toPx(), fills) }
        val shown = texts.filter { it.isVisible(elapsed) }
        val width = with(density) { rect.width.toDp() }
        CenteredOn(rect, shown.map { it.x to it.y }) { shown.forEach { TextLayerView(it, width) } }
    }
}

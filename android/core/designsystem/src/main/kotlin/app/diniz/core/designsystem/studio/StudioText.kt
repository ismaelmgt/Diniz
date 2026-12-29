package app.diniz.core.designsystem.studio

import app.diniz.core.designsystem.component.DinizLayer
import app.diniz.core.designsystem.component.DinizLayerEffect
import android.graphics.Bitmap
import app.diniz.core.domain.tr
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.material.icons.outlined.FormatAlignCenter
import androidx.compose.material.icons.automirrored.outlined.FormatAlignRight
import androidx.compose.material.icons.automirrored.outlined.FormatAlignLeft
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.Image
import app.diniz.core.designsystem.component.textAlignOf
import app.diniz.core.designsystem.component.textLayerStyle
import app.diniz.core.domain.TextAlign
import app.diniz.core.domain.TextFont
import androidx.compose.ui.graphics.Brush
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import app.diniz.core.designsystem.component.dismissKeyboardOnSwipeDown
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.diniz.core.designsystem.component.CenteredOn
import app.diniz.core.designsystem.component.TextLayerView
import app.diniz.core.designsystem.component.displayedRect
import app.diniz.core.designsystem.component.parseHexColor
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.domain.PublicationAspect
import app.diniz.core.domain.TextLayer
import app.diniz.core.domain.TextStyle
import java.util.Locale

/** Le rapport largeur / hauteur de l'image publiée : celui du cadrage, sinon du format, sinon du média. */
internal fun contentAspect(item: StudioItem, aspect: PublicationAspect): Double {
    var w = item.width.toDouble()
    var h = item.height.toDouble()
    if (item.edit.quarterTurns % 2 == 1) w = h.also { h = w }
    if (w <= 0 || h <= 0) return 4.0 / 5.0
    val crop = item.edit.crop
    if (crop.x != 0.0 || crop.y != 0.0 || crop.w != 1.0 || crop.h != 1.0) return w * crop.w / (h * crop.h)
    return aspect.ratio ?: (w / h)
}

/** Combien de temps peut durer un texte : la vidéo gardée, ou dix secondes de regard sur une photo. */
internal fun textSpan(item: StudioItem): Double {
    if (!item.isVideo) return 10.0
    val end = if (item.edit.trimEnd > 0) item.edit.trimEnd else item.durationMs / 1000.0
    return ((end - item.edit.trimStart) / item.edit.speed).coerceAtLeast(0.5)
}

/** Blanc, noir, puis trois couleurs tirées de l'image. */
internal fun textPalette(image: Bitmap?): List<String> {
    val colors = mutableListOf("#FFFFFF", "#0A0A0B")
    val small = image?.let { Bitmap.createScaledBitmap(it, 6, 6, true) } ?: return colors
    val candidates = (0 until 36).map { small.getPixel(it % 6, it / 6) }.map { Triple((it shr 16) and 0xFF, (it shr 8) and 0xFF, it and 0xFF) }
    val picked = mutableListOf<Triple<Int, Int, Int>>()
    // Les plus vives d'abord, puis assez différentes les unes des autres.
    for (c in candidates.sortedByDescending { maxOf(it.first, it.second, it.third) - minOf(it.first, it.second, it.third) }) {
        if (picked.all { kotlin.math.abs(it.first - c.first) + kotlin.math.abs(it.second - c.second) + kotlin.math.abs(it.third - c.third) > 90 }) picked += c
        if (picked.size == 3) break
    }
    colors += picked.map { String.format(Locale.ROOT, "#%02X%02X%02X", it.first, it.second, it.third) }
    return colors
}

/** Une gamme toujours là, après le blanc, le noir et les couleurs de l'image. */
internal val TEXT_RANGE = listOf(
    "#F2E8DC", "#E8603A", "#F4A261", "#E9C46A", "#C1121F", "#E58FB8",
    "#9B5FD6", "#4F7CAC", "#2A9D8F", "#6B705C", "#8D6E63", "#5C5C5C",
)

/** La taille des lettres d'un texte, en proportion de la largeur de l'image : ni illisible, ni plus large que l'image. */
internal val TEXT_SIZES = 0.03..0.3

/** Les couleurs proposées : celles de l'image (s'il y en a), puis la gamme, sans doublon. */
internal fun textColors(palette: List<String>): List<String> = (palette + TEXT_RANGE).distinct()

/** « #RRGGBB » d'une teinte (0…360) et d'une clarté (0…1), à saturation franche (la même règle que sur iOS). */
internal fun hexOf(hue: Float, lightness: Float): String {
    val rgb = android.graphics.Color.HSVToColor(floatArrayOf(hue.coerceIn(0f, 360f), if (lightness > 0.85f) 0.35f else 0.85f, (lightness * 1.1f).coerceIn(0.15f, 1f)))
    return String.format(Locale.ROOT, "#%02X%02X%02X", (rgb shr 16) and 0xFF, (rgb shr 8) and 0xFF, rgb and 0xFF)
}

/** Les couleurs d'un texte : une rangée qui défile, puis « Autre » qui ouvre une teinte et une clarté au choix. */
@Composable
internal fun ColorRow(colors: List<String>, selection: String, onPick: (String) -> Unit) {
    var custom by remember { mutableStateOf(false) }
    var hue by remember { mutableFloatStateOf(20f) }
    var lightness by remember { mutableFloatStateOf(80f) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            colors.forEach { hex ->
                val on = selection == hex && !custom
                Box(
                    Modifier.size(28.dp).background(parseHexColor(hex) ?: Color.White, CircleShape)
                        .border(if (on) 2.5.dp else 1.dp, Color.White.copy(alpha = if (on) 1f else 0.35f), CircleShape)
                        .clickable(role = Role.Button, onClickLabel = tr("Couleur %1\$s", hex)) { custom = false; onPick(hex) },
                )
            }
            Box(
                Modifier.size(28.dp)
                    .background(Brush.sweepGradient(listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)), CircleShape)
                    .border(if (custom) 2.5.dp else 1.dp, Color.White.copy(alpha = if (custom) 1f else 0.35f), CircleShape)
                    .clickable(role = Role.Button, onClickLabel = tr("Autre couleur")) { custom = !custom },
            )
        }
        if (custom) {
            StudioSlider(tr("Teinte"), hue / 3.6f, { hue = it * 3.6f; onPick(hexOf(hue, lightness / 100f)) }, valueLabel = "")
            StudioSlider(tr("Clarté"), lightness, { lightness = it; onPick(hexOf(hue, lightness / 100f)) }, valueLabel = "")
        }
    }
}

/**
 * Les textes sur l'aperçu, visibles dans tous les outils. Dans l'outil Texte, on les manipule au doigt comme dans une
 * story : glisser (repères au centre, corbeille en bas), pincer, tourner ; le texte choisi porte un cadre (tourner,
 * agrandir, retirer) ; le toucher encore le réécrit. [time] (montage) : seulement ceux visibles à cet instant.
 */
@Composable
internal fun TextCanvas(
    texts: List<TextLayer>,
    contentAspect: Double,
    editing: Boolean,
    selection: String?,
    onSelect: (String?) -> Unit,
    onChange: (List<TextLayer>) -> Unit,
    onEdit: (String) -> Unit,
    time: Double? = null,
    snaps: Boolean = true,
    /** Toucher l'image hors des textes : en écrire un nouveau à cet endroit ; `null` : ce toucher désélectionne seulement. */
    onWriteAt: ((x: Double, y: Double) -> Unit)? = null,
    /** Comme dans une story : sans cadre ni poignées, toucher un texte le réécrit. */
    story: Boolean = false,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val rect = with(density) { displayedRect(contentAspect, maxWidth.toPx(), maxHeight.toPx(), fills = false) }
        val width = with(density) { rect.width.toDp() }
        val shown = texts.filter { time == null || it.isVisible(time) || it.id == selection }
        ManipulationCanvas(
            items = shown.map { ManipItem(it.id, StudioPlacement(it.x, it.y, it.size, it.rotation), if (story) TEXT_SIZES else 0.02..0.4) },
            rect = rect, selected = selection, enabled = editing, snaps = snaps,
            onSelect = onSelect,
            onTapSelected = onEdit,
            onCommit = { id, placed ->
                onChange(texts.map { if (it.id == id) it.copy(x = placed.x, y = placed.y, size = placed.scale, rotation = placed.rotation) else it })
            },
            onDelete = { id ->
                onChange(texts.filterNot { it.id == id })
                if (selection == id) onSelect(null)
            },
            onTapEmpty = onWriteAt,
            story = story,
        ) { id, scale ->
            texts.firstOrNull { it.id == id }?.let { layer -> TextLayerView(layer.copy(size = scale, rotation = 0.0), width) }
        }
    }
}

/** Les polices, chacune écrite dans sa police : une rangée qui défile. */
@Composable
internal fun FontRow(font: TextFont, inset: androidx.compose.ui.unit.Dp = DinizSpacing.lg, onPick: (TextFont) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = inset),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TextFont.choices.forEach { option ->
            val on = option == font
            Box(
                Modifier.heightIn(min = 34.dp).background(if (on) Color.White else Color.White.copy(alpha = 0.14f), CircleShape)
                    .clickable(role = Role.Button, onClickLabel = tr("Police %1\$s", option.label)) { onPick(option) }
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(option.label, style = textLayerStyle(option, 15.sp).copy(color = if (on) StudioBlack else Color.White))
            }
        }
    }
}

private fun alignIcon(align: TextAlign) = when (align) {
    TextAlign.CENTER -> Icons.Outlined.FormatAlignCenter
    TextAlign.LEFT -> Icons.AutoMirrored.Outlined.FormatAlignLeft
    TextAlign.RIGHT -> Icons.AutoMirrored.Outlined.FormatAlignRight
}

private fun alignLabel(align: TextAlign) = when (align) {
    TextAlign.CENTER -> tr("Centré")
    TextAlign.LEFT -> tr("À gauche")
    TextAlign.RIGHT -> tr("À droite")
}

/** Le bas de l'outil Texte : ajouter, puis pour le texte choisi sa police, son fond, son alignement, sa couleur, sa durée. */
@Composable
internal fun TextPanel(
    texts: List<TextLayer>,
    span: Double,
    palette: List<String>,
    subject: String,
    selection: String?,
    onSelect: (String?) -> Unit,
    onChange: (List<TextLayer>) -> Unit,
    onAdd: () -> Unit,
    showsDuration: Boolean = true,
) {
    val layer = texts.firstOrNull { it.id == selection }
    fun change(edit: (TextLayer) -> TextLayer) = onChange(texts.map { if (it.id == selection) edit(it) else it })
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = DinizSpacing.lg)) {
        if (layer == null) {
            StudioAction(if (texts.isEmpty()) tr("Écrire sur %1\$s", subject) else tr("Écrire un autre texte"), primary = true, onClick = onAdd)
            return@Column
        }
        FontRow(layer.fontKey, inset = 0.dp) { font -> change { it.copy(font = font, style = if (it.hasBackground) it.style else if (font == TextFont.TITRE) TextStyle.TITRE else TextStyle.SIMPLE) } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextChip(tr("Fond"), layer.hasBackground) {
                change { it.copy(style = if (it.hasBackground) (if (it.fontKey == TextFont.TITRE) TextStyle.TITRE else TextStyle.SIMPLE) else TextStyle.BANDEAU) }
            }
            TextAlign.entries.forEach { align ->
                val on = layer.align == align
                Box(
                    Modifier.size(34.dp, 30.dp).background(if (on) Color.White else Color.White.copy(alpha = 0.12f), CircleShape)
                        .clickable(role = Role.Button, onClickLabel = alignLabel(align)) { change { it.copy(align = align) } },
                    contentAlignment = Alignment.Center,
                ) {
                    Image(rememberVectorPainter(alignIcon(align)), null, colorFilter = ColorFilter.tint(if (on) StudioBlack else Color.White), modifier = Modifier.size(16.dp))
                }
            }
            Spacer(Modifier.weight(1f))
            StudioAction(tr("Retirer")) { onChange(texts.filterNot { it.id == selection }); onSelect(null) }
        }
        ColorRow(textColors(palette), layer.color) { hex -> change { it.copy(color = hex) } }
        if (showsDuration) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextChip(tr("Tout du long"), layer.isLasting) { change { it.copy(start = 0.0, end = 0.0) } }
                TextChip(tr("Un moment"), !layer.isLasting) { if (layer.isLasting) change { it.copy(start = 0.0, end = minOf(3.0, span)) } }
                Spacer(Modifier.weight(1f))
                if (!layer.isLasting) {
                    BasicText(
                        "${seconds(layer.start)} → ${seconds(if (layer.end > 0) layer.end else span)}",
                        style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.SemiBold).copy(color = Color.White),
                    )
                }
            }
            if (!layer.isLasting) {
                SecondsSlider(tr("Apparaît"), layer.start, maxOf(span - 0.2, 0.1)) { v ->
                    change { it.copy(start = v, end = if (it.end > 0 && it.end < v + 0.2) minOf(v + 0.2, span) else it.end) }
                }
                SecondsSlider(tr("Disparaît"), if (layer.end > 0) layer.end else span, span) { v -> change { it.copy(end = maxOf(v, it.start + 0.2)) } }
            }
        }
    }
}

@Composable
internal fun TextChip(title: String, on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.heightIn(min = 30.dp).background(if (on) Color.White else Color.White.copy(alpha = 0.12f), CircleShape)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(title, style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.SemiBold).copy(color = if (on) StudioBlack else Color.White))
    }
}

/** Un curseur de 0 à [max] secondes, au dixième. */
@Composable
private fun SecondsSlider(title: String, value: Double, max: Double, onChange: (Double) -> Unit) {
    val current by rememberUpdatedState(onChange)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        BasicText(title, style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.75f)), modifier = Modifier.width(64.dp))
        Canvas(
            Modifier.weight(1f).height(26.dp)
                .semantics { contentDescription = "$title ${seconds(value)}" }
                .pointerInput(max) { detectTapGestures { current(((it.x / size.width) * max).coerceIn(0.0, max).roundTenth()) } }
                .pointerInput(max) { detectDragGestures { change, _ -> current(((change.position.x / size.width) * max).coerceIn(0.0, max).roundTenth()) } },
        ) {
            val y = size.height / 2
            val x = (size.width * (value / max).coerceIn(0.0, 1.0)).toFloat()
            drawLine(Color.White.copy(alpha = 0.2f), Offset(0f, y), Offset(size.width, y), 2.dp.toPx(), StrokeCap.Round)
            drawLine(Color.White, Offset(0f, y), Offset(x, y), 2.dp.toPx(), StrokeCap.Round)
            drawCircle(Color.White, 8.dp.toPx(), Offset(x, y))
        }
    }
}

private fun Double.roundTenth() = Math.round(this * 10) / 10.0

internal fun seconds(value: Double) = String.format(Locale.getDefault(), "%.1f s", value)

/** Ce que l'écran d'écriture rend : le texte et son allure. */
internal data class TextEditResult(
    val text: String,
    val style: TextStyle,
    val color: String,
    val font: TextFont,
    val align: TextAlign,
    val size: Double,
)

/** Ce qui se règle au-dessus du clavier. */
private enum class TextSetting(val label: String) { FONT(tr("Police")), COLOR(tr("Couleur")), BACKGROUND(tr("Fond")) }

/**
 * Écrire ou réécrire un texte, comme dans une story : la photo floutée derrière ([backdrop]), le texte au milieu tel
 * qu'il sera. Une seule rangée au-dessus du clavier : Police · Couleur · Fond ; la taille et l'angle se règlent ensuite
 * au doigt sur la photo. Un glissé vers le bas referme le clavier ; « Annuler » (null) ne change rien.
 */
@Composable
internal fun TextEditorDialog(initial: TextLayer, palette: List<String>, backdrop: Bitmap? = null, onDone: (TextEditResult?) -> Unit) {
    var text by remember { mutableStateOf(initial.text) }
    var font by remember { mutableStateOf(initial.fontKey) }
    var background by remember { mutableStateOf(initial.hasBackground) }
    var color by remember { mutableStateOf(initial.color) }
    var setting by remember { mutableStateOf(TextSetting.FONT) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    fun done() {
        val style = if (background) TextStyle.BANDEAU else if (font == TextFont.TITRE) TextStyle.TITRE else TextStyle.SIMPLE
        onDone(TextEditResult(text, style, color, font, initial.align, initial.size))
    }
    Dialog(onDismissRequest = { onDone(null) }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        // Un texte qu'on écrit : jamais refermé de lui-même.
        DinizLayerEffect(DinizLayer.WORK) { onDone(null) }
        BoxWithConstraints(Modifier.fillMaxSize().background(StudioBlack)) {
            val screenWidth = maxWidth
            // Un fond opaque : la photo floutée et assombrie ; l'écran d'en dessous ne se voit plus.
            backdrop?.let {
                Image(it.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().blur(28.dp).alpha(0.9f))
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)))
            }
            Column(
                Modifier.fillMaxSize().dismissKeyboardOnSwipeDown()
                    .statusBarsPadding().navigationBarsPadding().imePadding().padding(vertical = DinizSpacing.sm),
            ) {
                Row(Modifier.fillMaxWidth().padding(horizontal = DinizSpacing.lg).height(52.dp), verticalAlignment = Alignment.CenterVertically) {
                    StudioAction(tr("Annuler")) { onDone(null) }
                    Spacer(Modifier.weight(1f))
                    StudioAction("OK", primary = true) { done() }
                }
                Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = DinizSpacing.lg), contentAlignment = Alignment.Center) {
                    val ink = parseHexColor(color) ?: Color.White
                    val shown = if (background) app.diniz.core.designsystem.component.readableOn(color) else ink
                    val points = (initial.size.toFloat() * screenWidth.value).coerceIn(18f, 72f).sp
                    val base = textLayerStyle(font, points)
                    BasicTextField(
                        text, { text = it },
                        textStyle = base.copy(color = shown, textAlign = textAlignOf(initial.align)),
                        cursorBrush = SolidColor(shown),
                        decorationBox = { inner ->
                            Box(
                                Modifier.then(
                                    if (background) Modifier.background(ink, RoundedCornerShape(10.dp)).padding(horizontal = 16.dp, vertical = 10.dp) else Modifier,
                                ),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (text.isEmpty()) BasicText(tr("Écris ici"), style = base.copy(color = shown.copy(alpha = 0.45f), textAlign = textAlignOf(initial.align)))
                                inner()
                            }
                        },
                        modifier = Modifier.focusRequester(focus).semantics { contentDescription = tr("Ton texte") },
                    )
                }
                // Au-dessus du clavier : le réglage choisi, puis Police · Couleur · Fond.
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                    Box(Modifier.fillMaxWidth().heightIn(min = 34.dp), contentAlignment = Alignment.CenterStart) {
                        when (setting) {
                            TextSetting.FONT -> FontRow(font) { font = it }
                            TextSetting.COLOR -> Box(Modifier.padding(horizontal = DinizSpacing.lg)) { ColorRow(textColors(palette), color) { color = it } }
                            TextSetting.BACKGROUND -> Row(Modifier.padding(horizontal = DinizSpacing.lg), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextChip(tr("Sans fond"), !background) { background = false }
                                TextChip(tr("Fond plein"), background) { background = true }
                            }
                        }
                    }
                    StudioWords(
                        TextSetting.entries.toList(), setting, { it.label }, { setting = it },
                        Modifier.padding(horizontal = DinizSpacing.lg), textSize = DinizFontSize.body, underlineRow = false,
                    )
                }
            }
        }
    }
}

/** « Aa » sur l'aperçu, à côté de la note : écrire un nouveau texte, au milieu. */
@Composable
internal fun TextAddButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.size(44.dp).clickable(role = Role.Button, onClickLabel = tr("Écrire un texte"), onClick = onClick), contentAlignment = Alignment.Center) {
        Box(Modifier.size(34.dp).background(Color.Black.copy(alpha = 0.45f), CircleShape), contentAlignment = Alignment.Center) {
            BasicText("Aa", style = DinizTextStyles.ui(14.sp, FontWeight.Bold).copy(color = Color.White))
        }
    }
}


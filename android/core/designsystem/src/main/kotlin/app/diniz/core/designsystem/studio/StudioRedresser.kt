package app.diniz.core.designsystem.studio

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.domain.FilterPreset
import app.diniz.core.domain.MediaEdit
import app.diniz.core.domain.PublicationAspect
import app.diniz.core.domain.tr
import kotlin.math.hypot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Rien de trouvé : un cadre un peu en retrait des bords, à placer au doigt ; il ne change rien à l'image tant qu'on n'y touche pas. */
private val INSET_CORNERS = listOf(0.1, 0.1, 0.9, 0.1, 0.9, 0.9, 0.1, 0.9)

/**
 * Redresser une œuvre photographiée (C7) : l'image d'origine en entier, le contour de l'œuvre et ses 4 coins, trouvés
 * tout seuls puis ajustables au doigt ; en bas à droite, l'œuvre ramenée à plat (« Après »). Les coins sont gardés en
 * proportions de l'image d'origine, haut-gauche, haut-droit, bas-droit, bas-gauche : le serveur fait le même calcul.
 * [withFrame] : la toile seule (le contour intérieur) ou avec son cadre (le contour extérieur).
 */
@Composable
internal fun StudioRedresser(session: StudioSession, item: StudioItem, filters: List<FilterPreset>, withFrame: Boolean) {
    val source = item.preview ?: return
    var found by remember(item.key) { mutableStateOf<List<List<Double>>?>(null) }
    var after by remember(item.key) { mutableStateOf<Bitmap?>(null) }
    var dragging by remember { mutableStateOf<Int?>(null) }
    val latest by rememberUpdatedState(item.edit)
    // Les contours, cherchés une fois par photo ; sans coins encore, le contour choisi est posé.
    LaunchedEffect(item.key) {
        val contours = withContext(Dispatchers.Default) { StudioLook.contours(source) }
        found = contours
        if (item.edit.corners.isEmpty() && contours.isNotEmpty()) session.edit(item) { it.copy(corners = pick(contours, withFrame)) }
    }
    // « La toile seule · Avec le cadre » : l'autre contour trouvé.
    LaunchedEffect(withFrame) {
        val contours = found ?: return@LaunchedEffect
        if (contours.isNotEmpty()) session.edit(item) { it.copy(corners = pick(contours, withFrame)) }
    }
    // L'œuvre ramenée à plat, recalculée quand on lâche un coin.
    LaunchedEffect(item.edit.corners, item.edit.neutral, dragging) {
        if (dragging != null) return@LaunchedEffect
        val edit = item.edit
        after = if (edit.corners.size != 8) null else withContext(Dispatchers.Default) {
            val small = Bitmap.createScaledBitmap(source, 400, (400f * source.height / source.width).toInt().coerceAtLeast(1), true)
            StudioLook.render(small, MediaEdit(corners = edit.corners, neutral = edit.neutral), PublicationAspect.ORIGINAL, filters)
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF2F2C29))) {
        val boxW = constraints.maxWidth.toFloat()
        val boxH = constraints.maxHeight.toFloat()
        val scale = minOf(boxW / source.width, boxH / source.height)
        val fw = source.width * scale
        val fh = source.height * scale
        val left = (boxW - fw) / 2
        val top = (boxH - fh) / 2
        val corners = placed(item.edit.corners, found)
        fun point(index: Int) = Offset(left + (corners[index * 2] * fw).toFloat(), top + (corners[index * 2 + 1] * fh).toFloat())
        Canvas(
            Modifier.fillMaxSize()
                .semantics { contentDescription = tr("Les 4 coins de l'œuvre") }
                .pointerInput(item.key, boxW, boxH) {
                    val reach = 36.dp.toPx()
                    detectDragGestures(
                        onDragStart = { at ->
                            val c = placed(latest.corners, found)
                            if (c.size != 8) return@detectDragGestures
                            val nearest = (0 until 4).minBy { k -> hypot(left + c[k * 2] * fw - at.x, top + c[k * 2 + 1] * fh - at.y) }
                            val distance = hypot(left + c[nearest * 2] * fw - at.x, top + c[nearest * 2 + 1] * fh - at.y)
                            dragging = if (distance <= reach) nearest else null
                        },
                        onDragEnd = { if (dragging != null) session.scheduleSave(); dragging = null },
                        onDragCancel = { dragging = null },
                    ) { change, _ ->
                        val index = dragging ?: return@detectDragGestures
                        change.consume()
                        val x = ((change.position.x - left) / fw).toDouble().coerceIn(0.0, 1.0)
                        val y = ((change.position.y - top) / fh).toDouble().coerceIn(0.0, 1.0)
                        item.edit = item.edit.copy(corners = placed(item.edit.corners, found).toMutableList().also { it[index * 2] = x; it[index * 2 + 1] = y })
                    }
                },
        ) {
            drawImage(source.asImageBitmap(), dstOffset = androidx.compose.ui.unit.IntOffset(left.toInt(), top.toInt()), dstSize = IntSize(fw.toInt(), fh.toInt()))
            if (corners.size == 8) {
                val path = Path().apply {
                    moveTo(point(0).x, point(0).y)
                    for (k in 1..3) lineTo(point(k).x, point(k).y)
                    close()
                }
                drawPath(path, Color.White, style = Stroke(1.5.dp.toPx()))
                for (k in 0..3) {
                    val p = point(k)
                    drawCircle(Color.White.copy(alpha = 0.18f), 11.dp.toPx(), p)
                    drawCircle(Color.White, 11.dp.toPx(), p, style = Stroke(2.dp.toPx()))
                    drawCircle(Color.White, 2.5.dp.toPx(), p)
                }
            }
        }
        BasicText(
            if (found.isNullOrEmpty()) tr("Place les coins de l'œuvre au doigt") else tr("Coins trouvés tout seuls · ajuste-les au doigt"),
            style = DinizTextStyles.ui(12.sp).copy(color = Color.White),
            modifier = Modifier.padding(12.dp).background(Color.Black.copy(alpha = 0.55f), CircleShape).padding(horizontal = 10.dp, vertical = 4.dp),
        )
        after?.let { flat ->
            Column(Modifier.align(Alignment.BottomEnd).padding(12.dp), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                BasicText(tr("Après"), style = DinizTextStyles.ui(DinizFontSize.label).copy(color = Color.White))
                Image(
                    flat.asImageBitmap(), tr("L'œuvre ramenée à plat"), contentScale = ContentScale.Fit,
                    modifier = Modifier.sizeIn(maxWidth = 84.dp, maxHeight = 105.dp).border(2.dp, StudioBlack),
                )
            }
        }
    }
}

private fun pick(contours: List<List<Double>>, withFrame: Boolean): List<Double> = if (withFrame) contours.first() else contours.last()

/** Les coins montrés : ceux de l'image, ou le contour à placer quand la recherche n'a rien trouvé. */
private fun placed(corners: List<Double>, found: List<List<Double>>?): List<Double> =
    if (corners.isEmpty() && found != null && found.isEmpty()) INSET_CORNERS else corners

/** Redresser (C7) : ce qui est gardé, et la lumière de la pièce. */
@Composable
internal fun RedressPanel(session: StudioSession, item: StudioItem, withFrame: Boolean, onFrame: (Boolean) -> Unit) {
    Column(Modifier.padding(horizontal = DinizSpacing.lg), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        StudioLabel(tr("Ce qui est gardé"))
        StudioWords(listOf(false, true), withFrame, { if (it) tr("Avec le cadre") else tr("La toile seule") }, onFrame, textSize = 13.5.sp, spacing = 22)
        StudioLabel(tr("La lumière de la pièce"))
        StudioWords(
            listOf(false, true), item.edit.neutral, { if (it) tr("Neutraliser le reflet jaune") else tr("Garder") },
            { on -> session.edit(item) { it.copy(neutral = on) } }, textSize = 13.5.sp, spacing = 22,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicText(
                tr("Pour une peinture, un dessin, une affiche photographiés de biais : l'œuvre retrouve sa forme droite et ses couleurs."),
                style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.55f)), modifier = Modifier.weight(1f),
            )
            if (item.edit.corners.isNotEmpty()) StudioAction(tr("Sans")) { session.edit(item) { it.copy(corners = emptyList()) } }
        }
    }
}

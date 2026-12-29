package app.diniz.core.designsystem.studio

import android.graphics.Bitmap
import app.diniz.core.domain.tr
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.domain.Habillage
import coil3.compose.AsyncImage
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/** Un morceau publié seul, habillé : dessiné par l'app de qui écoute (net à toutes les tailles, rien n'est figé). */
@Composable
fun HabillageView(habillage: Habillage, cover: Bitmap?, coverUrl: String?, title: String, playing: Boolean, modifier: Modifier = Modifier) {
    when (habillage) {
        Habillage.PLATINE -> Turntable(cover, coverUrl, title, playing, modifier)
        Habillage.MAGNETO -> ReelToReel(cover, coverUrl, title, playing, modifier)
        Habillage.POCHETTE -> Sleeve(cover, coverUrl, title, playing, modifier)
        Habillage.ONDE -> Wave(cover, coverUrl, playing, modifier)
    }
}

/** La photo d'un morceau : l'image choisie, sinon celle du serveur (sa photo ou l'étiquette à son titre), sinon le titre. */
@Composable
private fun Cover(cover: Bitmap?, coverUrl: String?, title: String, modifier: Modifier) {
    Box(modifier.background(Color(0xFF15110E)), contentAlignment = Alignment.Center) {
        when {
            cover != null -> Image(cover.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            coverUrl != null -> AsyncImage(coverUrl, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            !title.lineSequence().firstOrNull().isNullOrBlank() ->
                BasicText(title.lineSequence().first(), style = DinizTextStyles.oeuvre(12.sp).copy(color = Color(0xFFF2E8DC), textAlign = TextAlign.Center))
            // Sans titre encore : une pochette nue, un rond découpé comme les pochettes de disque sans illustration.
            else -> Canvas(Modifier.fillMaxSize()) {
                val side = minOf(size.width, size.height)
                drawCircle(Color.White.copy(alpha = 0.14f), radius = side * 0.18f, style = androidx.compose.ui.graphics.drawscope.Stroke(width = maxOf(side * 0.012f, 1f)))
                drawCircle(Color.White.copy(alpha = 0.1f), radius = side * 0.02f)
            }
        }
    }
}

/** L'angle d'un disque qui tourne (un tour en `period` secondes), figé quand il s'arrête. */
@Composable
private fun spinAngle(spinning: Boolean, period: Float): Float {
    var angle by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(spinning) {
        if (!spinning) return@LaunchedEffect
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                if (last != 0L) angle = (angle + (now - last) / 1e9f / period * 360f) % 360f
                last = now
            }
        }
    }
    return angle
}

// ─── Le tourne-disque ───

/**
 * Le tourne-disque validé : socle mat, plateau d'aluminium brossé et ses points, vinyle aux sillons fins, la photo en
 * étiquette au centre (elle tourne avec le disque), bras droit, tête dans son axe, contrepoids dans l'axe du bras.
 */
@Composable
fun Turntable(cover: Bitmap?, coverUrl: String?, title: String, spinning: Boolean, modifier: Modifier = Modifier) {
    val angle = spinAngle(spinning, 1.8f)
    BoxWithConstraints(modifier.aspectRatio(1f / 0.76f).semantics { contentDescription = if (spinning) tr("Tourne-disque, le disque tourne") else "Tourne-disque" }) {
        val density = LocalDensity.current
        val w = with(density) { maxWidth.toPx() }
        val h = w * 0.76f
        val cx = w * 0.405f
        val cy = h * 0.5f
        val r = h * 0.445f
        val rv = r * 0.945f
        val rl = rv * 0.36f
        Canvas(Modifier.fillMaxSize().shadow(18.dp, RoundedCornerShape(maxWidth * 0.034f))) { drawDeck(w, h, cx, cy, r, rv, rl, angle) }
        // L'étiquette : la photo, qui tourne avec le vinyle
        with(density) {
            Cover(
                cover, coverUrl, title,
                Modifier.offset((cx - rl).toDp(), (cy - rl).toDp()).size((2 * rl).toDp()).rotate(angle).clip(CircleShape),
            )
        }
        Canvas(Modifier.fillMaxSize()) { drawLabelAndArm(w, h, cx, cy, rv, rl) }
    }
}

private fun DrawScope.drawDeck(w: Float, h: Float, cx: Float, cy: Float, r: Float, rv: Float, rl: Float, angle: Float) {
    val s = w / 600f
    // Le socle
    drawRoundRect(
        Brush.radialGradient(listOf(Color(0xFF1E1E21), Color(0xFF131315), Color(0xFF0B0B0C)), Offset(w * 0.3f, h * 0.2f), w * 0.9f),
        cornerRadius = CornerRadius(0.034f * w),
    )
    drawRoundRect(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.07f), Color.Transparent), Offset.Zero, Offset(w * 0.3f, h * 0.3f)), cornerRadius = CornerRadius(0.034f * w))
    drawRoundRect(Color.White.copy(alpha = 0.08f), cornerRadius = CornerRadius(0.034f * w), style = Stroke(1f))
    // L'ombre du plateau, le plateau d'aluminium et ses points
    drawCircle(Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.65f), Color.Transparent), Offset(cx + 0.02f * r, cy + 0.04f * r), r * 1.08f), r * 1.08f, Offset(cx + 0.02f * r, cy + 0.04f * r))
    drawCircle(
        Brush.sweepGradient(listOf(0xFF84868B, 0xFFE9EAEC, 0xFF9C9EA3, 0xFFF3F3F5, 0xFF7D7F84, 0xFFD9DADD, 0xFF888A8F, 0xFFEEF0F2, 0xFF84868B).map { Color(it) }, Offset(cx, cy)),
        r, Offset(cx, cy),
    )
    drawCircle(Color.White.copy(alpha = 0.35f), r, Offset(cx, cy), style = Stroke(s))
    for (k in 0 until 120) {
        val a = k * 2 * Math.PI / 120
        val d = r - 3.2f * s
        drawCircle(Color(0xFF141416).copy(alpha = 0.55f), (if (k % 2 == 0) 0.8f else 1.1f) * s, Offset(cx + d * cos(a).toFloat(), cy + d * sin(a).toFloat()))
    }
    drawCircle(Color(0xFF0E0E0F), r * 0.965f, Offset(cx, cy))
    // Le vinyle (ses sillons sont concentriques : on ne voit tourner que l'étiquette)
    rotate(angle, Offset(cx, cy)) {
        drawCircle(Color(0xFF0A0A0B), rv, Offset(cx, cy))
        var radius = rl * 1.32f
        val step = maxOf(1.5f * s, 1.1f)
        while (radius < rv - 7 * s) {
            drawCircle(Color.White.copy(alpha = 0.045f), radius, Offset(cx, cy), style = Stroke(maxOf(0.45f * s, 0.35f)))
            radius += step
        }
        drawCircle(Color(0xFF0D0D0E), rv - 3.5f * s, Offset(cx, cy), style = Stroke(7 * s))
        drawCircle(Color(0xFF0E0E0F), rl * 1.16f, Offset(cx, cy), style = Stroke(rl * 0.32f))
        drawCircle(Color.White.copy(alpha = 0.05f), rv * 0.8f, Offset(cx, cy), style = Stroke(1.6f * s))
        drawCircle(Color.White.copy(alpha = 0.05f), rv * 0.63f, Offset(cx, cy), style = Stroke(1.6f * s))
    }
    // Le reflet ne tourne pas
    val sheen = Brush.sweepGradient(
        0f to Color.Transparent, 0.044f to Color.White.copy(alpha = 0.16f), 0.094f to Color.White.copy(alpha = 0.03f), 0.139f to Color.Transparent,
        0.5f to Color.Transparent, 0.544f to Color.White.copy(alpha = 0.11f), 0.594f to Color.White.copy(alpha = 0.02f), 0.639f to Color.Transparent,
        1f to Color.Transparent, center = Offset(cx, cy),
    )
    rotate(300f, Offset(cx, cy)) { drawCircle(sheen, (rv + rl * 1.3f) / 2, Offset(cx, cy), style = Stroke(rv - rl * 1.3f)) }
}

private fun DrawScope.drawLabelAndArm(w: Float, h: Float, cx: Float, cy: Float, rv: Float, rl: Float) {
    val s = w / 600f
    // Le liseré et le reflet de l'étiquette, l'axe
    drawCircle(Color.White.copy(alpha = 0.18f), rl * 0.88f, Offset(cx, cy), style = Stroke(maxOf(0.6f * s, 0.4f)))
    drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.16f), Color.Transparent), Offset(cx - rl * 0.3f, cy - rl * 0.4f), rl), rl, Offset(cx, cy))
    drawCircle(Color.Black.copy(alpha = 0.6f), rl, Offset(cx, cy), style = Stroke(maxOf(1.2f * s, 0.5f)))
    drawCircle(Brush.radialGradient(listOf(Color.White, Color(0xFFA5A7AC), Color(0xFF4F5156)), Offset(cx - 1.2f * s, cy - 1.6f * s), 4 * s), 4 * s, Offset(cx, cy))
    // Le bras : la pointe vers 5 h aux quatre cinquièmes du rayon, la tête dans l'axe du tube
    val px = w * 0.835f
    val py = h * 0.2f
    val sx = cx + rv * 0.8f * cos(Math.toRadians(56.0)).toFloat()
    val sy = cy + rv * 0.8f * sin(Math.toRadians(56.0)).toFloat()
    val ang = atan2(sy - py, sx - px)
    val hx = sx - 36.6f * s * cos(ang)
    val hy = sy - 36.6f * s * sin(ang)
    val length = hypot(hx - px, hy - py)
    val deg = Math.toDegrees(ang.toDouble()).toFloat()
    val steel = listOf(0xFF4A4C51, 0xFFBFC1C5, 0xFFFAFAFB, 0xFFABADB2, 0xFFE4E5E8, 0xFF4F5156).map { Color(it) }
    val stops = floatArrayOf(0f, 0.16f, 0.3f, 0.5f, 0.76f, 1f)
    fun steelBrush(top: Float, bottom: Float) = Brush.verticalGradient(*stops.zip(steel).toTypedArray(), startY = top, endY = bottom)
    // Contrepoids, derrière le roulement, dans l'axe du bras
    translate(px, py) {
        rotate(deg + 180f, Offset.Zero) {
            scale(s, s, Offset.Zero) {
                drawRoundRect(steelBrush(-2.3f, 2.3f), Offset(16f, -2.3f), Size(50f, 4.6f), CornerRadius(2.3f))
                drawRoundRect(Color(0xFF141416), Offset(28.6f, -9f), Size(3.4f, 18f), CornerRadius(1.4f))
                drawRoundRect(steelBrush(-11.5f, 11.5f), Offset(32.4f, -11.5f), Size(5.6f, 23f), CornerRadius(1f))
                for (k in 0 until 8) drawLine(Color.Black.copy(alpha = 0.3f), Offset(32.9f + k * 0.62f, -11.5f), Offset(32.9f + k * 0.62f, 11.5f), 0.3f)
                drawRoundRect(steelBrush(-14f, 14f), Offset(38.6f, -14f), Size(23.4f, 28f), CornerRadius(2.6f))
                drawRoundRect(Color.White.copy(alpha = 0.5f), Offset(38.6f, -14f), Size(1.4f, 28f), CornerRadius(0.7f))
                drawRoundRect(Color.Black.copy(alpha = 0.3f), Offset(60.6f, -14f), Size(1.4f, 28f), CornerRadius(0.7f))
                drawRoundRect(steelBrush(-6f, 6f), Offset(62f, -6f), Size(2.6f, 12f), CornerRadius(1.1f))
            }
        }
    }
    // Le roulement
    drawCircle(Brush.radialGradient(listOf(Color(0xFFF7F7F8), Color(0xFFA9ABB0), Color(0xFF55575C)), Offset(px - 6 * s, py - 9 * s), 34 * s), 27 * s, Offset(px, py))
    drawCircle(Color.Black.copy(alpha = 0.35f), 18 * s, Offset(px, py), style = Stroke(s))
    drawCircle(Color(0xFF1B1B1E), 10 * s, Offset(px, py))
    drawCircle(Color(0xFFC9CBCF), 10 * s, Offset(px, py), style = Stroke(2 * s))
    // Le tube effilé, son ombre
    translate(px + 3 * s, py + 5 * s) {
        rotate(deg, Offset.Zero) {
            drawPath(taper(length, 5.6f * s, 3.6f * s), Color.Black.copy(alpha = 0.35f))
        }
    }
    translate(px, py) {
        rotate(deg, Offset.Zero) {
            drawPath(taper(length, 5.6f * s, 3.6f * s), Color(0xFF232427))
            drawPath(taper(length, 4.4f * s, 2.6f * s), steelBrush(-4.4f * s, 4.4f * s))
        }
    }
    // La tête de lecture : coquille effilée, cellule noire et ses vis, la pointe discrète, un lève-bras court
    translate(hx, hy) {
        rotate(deg, Offset.Zero) {
            scale(s, s, Offset.Zero) {
                drawRoundRect(Color(0xFFB5B7BB), Offset(-7f, -3.4f), Size(10f, 6.8f), CornerRadius(1.6f))
                val shell = Path().apply {
                    moveTo(2f, -4.4f); lineTo(10f, -8.4f); lineTo(32.5f, -8.4f); quadraticTo(36f, -8.4f, 36f, -5f); lineTo(36f, 5f)
                    quadraticTo(36f, 8.4f, 32.5f, 8.4f); lineTo(10f, 8.4f); lineTo(2f, 4.4f); close()
                }
                drawPath(shell, Brush.linearGradient(listOf(Color(0xFFFBFBFC), Color(0xFFA7A9AE), Color(0xFFE3E4E7), Color(0xFF6E7075)), Offset(2f, -8.4f), Offset(36f, 8.4f)))
                drawPath(shell, Color.Black.copy(alpha = 0.4f), style = Stroke(0.6f))
                drawRoundRect(Brush.verticalGradient(listOf(Color(0xFF26262A), Color(0xFF0B0B0C)), -6.2f, 6.2f), Offset(12.5f, -6.2f), Size(20f, 12.4f), CornerRadius(1.8f))
                drawCircle(Color(0xFFC9CBCF), 1.05f, Offset(17f, -3.6f))
                drawCircle(Color(0xFFC9CBCF), 1.05f, Offset(17f, 3.6f))
                drawCircle(Color.White.copy(alpha = 0.85f), 0.5f, Offset(36.6f, 0f))
                drawPath(Path().apply { moveTo(30.5f, -8.4f); cubicTo(31.2f, -9.6f, 32.2f, -10.2f, 33.6f, -10.2f) }, Color(0xFFC9CBCF), style = Stroke(1.3f, cap = StrokeCap.Round))
            }
        }
    }
    // Les repères discrets
    drawCircle(Brush.radialGradient(listOf(Color(0xFF3A3A3E), Color(0xFF141416)), Offset(0.045f * w + 6 * s, h * 0.95f - 10 * s), 10 * s), 8 * s, Offset(0.045f * w + 8 * s, h * 0.95f - 8 * s))
    drawCircle(Color(0xFFF6F6F7), 2.5f * s, Offset(w - 0.06f * w - 2.5f * s, h - 0.065f * h - 2.5f * s))
}

private fun taper(length: Float, start: Float, end: Float) = Path().apply {
    moveTo(0f, -start); lineTo(length, -end); lineTo(length, end); lineTo(0f, start); close()
}

// ─── Les trois autres habillages ───

/** Le magnéto à bandes : deux bobines qui tournent, la bande tendue, la photo au centre. */
@Composable
private fun ReelToReel(cover: Bitmap?, coverUrl: String?, title: String, spinning: Boolean, modifier: Modifier) {
    val angle = spinAngle(spinning, 2.6f)
    BoxWithConstraints(modifier.aspectRatio(1f / 0.76f).semantics { contentDescription = tr("Magnéto à bandes") }) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val reel = min(w * 0.42f, h * 0.62f)
            drawRoundRect(Brush.verticalGradient(listOf(Color(0xFF26262A), Color(0xFF111113))), cornerRadius = CornerRadius(w * 0.04f))
            drawLine(Color(0xFF3A2A20), Offset(w * 0.27f, h * 0.4f + reel * 0.42f), Offset(w * 0.5f, h * 0.86f), 2f)
            drawLine(Color(0xFF3A2A20), Offset(w * 0.73f, h * 0.4f + reel * 0.42f), Offset(w * 0.5f, h * 0.86f), 2f)
            for ((x, extra) in listOf(w * 0.27f to 0f, w * 0.73f to 40f)) {
                val c = Offset(x, h * 0.4f)
                drawCircle(Color(0xFF2A1E17), reel * 0.39f, c)
                drawCircle(Color(0xFFC9CBCF), reel * 0.485f, c, style = Stroke(reel * 0.03f))
                rotate(angle + extra, c) {
                    for (k in 0 until 3) rotate(k * 120f, c) {
                        drawLine(Color(0xFFC9CBCF), c, Offset(c.x, c.y - reel * 0.4f), reel * 0.05f, StrokeCap.Round)
                    }
                }
                drawCircle(Color(0xFFE4E5E8), reel * 0.06f, c)
            }
        }
        val side = maxWidth * 0.16f
        Cover(cover, coverUrl, title, Modifier.align(Alignment.BottomCenter).offset(y = -maxHeight * 0.07f).size(side).clip(RoundedCornerShape(4.dp)))
    }
}

/** La pochette : la photo en carré, le disque qui sort à moitié et tourne. */
@Composable
private fun Sleeve(cover: Bitmap?, coverUrl: String?, title: String, spinning: Boolean, modifier: Modifier) {
    val angle = spinAngle(spinning, 1.8f)
    BoxWithConstraints(modifier.aspectRatio(1f / 0.76f).semantics { contentDescription = tr("Pochette") }, contentAlignment = Alignment.Center) {
        val side = minOf(maxWidth * 0.66f, maxHeight * 0.92f)
        Box(Modifier.offset(x = side * 0.3f).size(side * 0.94f).rotate(angle), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                drawCircle(Color(0xFF0A0A0B))
                for (k in 0 until 14) drawCircle(Color.White.copy(alpha = 0.05f), size.minDimension / 2 * (0.92f - k * 0.045f), style = Stroke(0.6f))
            }
            Cover(cover, coverUrl, title, Modifier.size(side * 0.34f).clip(CircleShape))
        }
        Cover(cover, coverUrl, title, Modifier.offset(x = -side * 0.12f).size(side).shadow(14.dp, RoundedCornerShape(3.dp)).clip(RoundedCornerShape(3.dp)))
    }
}

/** L'onde : la photo assombrie, des barres qui suivent la musique. */
@Composable
private fun Wave(cover: Bitmap?, coverUrl: String?, playing: Boolean, modifier: Modifier) {
    val transition = rememberInfiniteTransition(label = "onde")
    val t by transition.animateFloat(0f, 100f, infiniteRepeatable(tween(60_000, easing = LinearEasing), RepeatMode.Restart), label = "temps")
    Box(modifier.aspectRatio(1f).clip(RoundedCornerShape(6.dp)).semantics { contentDescription = tr("Onde") }) {
        Cover(cover, coverUrl, "", Modifier.fillMaxSize())
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Color.Black.copy(alpha = 0.45f))
            val time = if (playing) t else 0f
            // Les barres se règlent sur la taille de l'onde : la vignette du choix les montre toutes.
            val bars = 22
            val slot = size.width * 0.8f / bars
            val gap = slot * 0.55f
            val bar = slot * 0.45f
            val total = bars * bar + (bars - 1) * gap
            for (k in 0 until bars) {
                val level = 0.25f + 0.75f * kotlin.math.abs(sin(time * 3.1f + k * 0.7f) * cos(time * 1.7f + k * 0.31f))
                val height = size.height * 0.5f * level
                val x = (size.width - total) / 2 + k * (bar + gap)
                drawRoundRect(Color.White.copy(alpha = 0.92f), Offset(x, (size.height - height) / 2), Size(bar, height), CornerRadius(bar / 2))
            }
        }
    }
}

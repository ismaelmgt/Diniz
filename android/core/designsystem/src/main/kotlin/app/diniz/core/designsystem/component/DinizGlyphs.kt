package app.diniz.core.designsystem.component

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

/**
 * Les signes dessinés à la main, comme sur l'iPhone (InfiniteIcon.swift) : en trait, noirs,
 * à teinter par qui les pose (ColorFilter.tint). Jamais retournés en arabe : rien ne bouge.
 */
object DinizGlyphs {
    /**
     * Le signe de l'Infinite : un infini d'un seul trait, ses deux boucles entières ; au croisement du centre, un des
     * deux passages s'interrompt (0,3 rad de part et d'autre), comme s'il passait sous l'autre. 29 × 15, trait 2,1.
     */
    val Infinite: ImageVector by lazy {
        val width = 29f
        val height = width * 0.52f
        val line = 2.1f
        // La courbe dans le cadre réduit du trait, centrée dans l'image (comme le .frame de l'iPhone).
        val w = width - line
        val h = height - line
        val midX = width / 2
        val midY = height / 2
        val a = w / 2
        val lift = h / (a * 0.71f)
        fun x(t: Double) = (midX + a * cos(t) / (1 + sin(t) * sin(t))).toFloat()
        fun y(t: Double) = (midY + a * sin(t) * cos(t) / (1 + sin(t) * sin(t)) * lift).toFloat()
        val gap = 0.3
        val start = 1.5 * Math.PI + gap
        val end = 1.5 * Math.PI + 2 * Math.PI - gap
        ImageVector.Builder("Infinite", width.dp, height.dp, width, height).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = line,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(x(start), y(start))
                for (step in 1..120) {
                    val t = start + (end - start) * step / 120
                    lineTo(x(t), y(t))
                }
            }
        }.build()
    }
}

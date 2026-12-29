package app.diniz.core.designsystem.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import app.diniz.core.designsystem.theme.DinizGradient

/** Le petit logo aura : étoile à quatre branches. Même tracé sur iOS et Android. */
@Composable
fun AuraSparkle(size: Dp, modifier: Modifier = Modifier, brush: Brush = SolidColor(Color.White), outline: Dp? = null) {
    Canvas(modifier = modifier.size(size)) {
        val c = Offset(this.size.width / 2, this.size.height / 2)
        val r = this.size.minDimension / 2
        val k = r * 0.28f * 0.3f
        val path = Path().apply {
            moveTo(c.x, c.y - r)
            quadraticTo(c.x + k, c.y - k, c.x + r, c.y)
            quadraticTo(c.x + k, c.y + k, c.x, c.y + r)
            quadraticTo(c.x - k, c.y + k, c.x - r, c.y)
            quadraticTo(c.x - k, c.y - k, c.x, c.y - r)
            close()
        }
        // Contour seul : l'éclat « en creux » du don négatif.
        if (outline != null) drawPath(path, brush, style = Stroke(width = outline.toPx(), join = StrokeJoin.Round)) else drawPath(path, brush)
    }
}

/** Dégradé Aube, de haut-gauche à bas-droite. */
val AubeBrush: Brush = Brush.linearGradient(DinizGradient.aube)

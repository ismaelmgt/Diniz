package app.diniz.core.designsystem.theme

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/**
 * Styles de texte de la charte. La couleur est appliquée par l'appelant via DinizTheme.colors.
 *
 * Le sens de lecture suit le texte (`TextDirection.Content`) : un nom latin dans l'app en arabe reste « Salomé V. » (et
 * non « .Salomé V »), un texte arabe se lit de droite à gauche. La place, elle, ne bouge pas : les styles d'interface
 * partent de la gauche (`TextAlign.Left`), comme en français, même en arabe. Un paragraphe (bio, message, explication)
 * ou un champ prend `.paragraph()` : il s'aligne du côté où son texte commence.
 */
object DinizTextStyles {
    fun ui(size: TextUnit, weight: FontWeight = FontWeight.Normal) =
        TextStyle(fontFamily = DinizFonts.ui, fontSize = size, fontWeight = weight, textAlign = TextAlign.Left, textDirection = TextDirection.Content)

    val label = TextStyle(
        fontFamily = DinizFonts.ui,
        fontSize = DinizFontSize.label,
        fontWeight = FontWeight.Medium,
        letterSpacing = 2.sp,
        textAlign = TextAlign.Left,
        textDirection = TextDirection.Content,
    )

    val display = TextStyle(
        fontFamily = DinizFonts.ui,
        fontSize = DinizFontSize.display,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-1.5).sp,
        textAlign = TextAlign.Left,
        textDirection = TextDirection.Content,
    )

    fun oeuvre(size: TextUnit = DinizFontSize.workTitle) =
        TextStyle(fontFamily = DinizFonts.oeuvre, fontSize = size, textAlign = TextAlign.Left, textDirection = TextDirection.Content)
}

/** Un paragraphe ou un champ : il s'aligne du côté où son texte commence (à droite pour l'arabe), sans rien déplacer. */
fun TextStyle.paragraph(): TextStyle = copy(textAlign = TextAlign.Start)

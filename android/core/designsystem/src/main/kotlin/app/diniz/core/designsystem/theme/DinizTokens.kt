// Fichier généré par tools/gen_tokens.py depuis design/tokens.json — ne pas modifier.

package app.diniz.core.designsystem.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Immutable
data class DinizColors(
    val background: Color,
    val surface: Color,
    val surfaceRaised: Color,
    val border: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val onPrimary: Color,
    val aura: Color,
    val auraText: Color,
    val auraTextOnMedia: Color,
    val onAura: Color,
    val live: Color,
    val onLive: Color,
)

val DinizLightColors = DinizColors(
    background = Color(0xFFFAFAF9),
    surface = Color(0xFFFFFFFF),
    surfaceRaised = Color(0xFFECECE8),
    border = Color(0xFFE4E4E0),
    textPrimary = Color(0xFF0A0A0B),
    textSecondary = Color(0xFF52525B),
    textMuted = Color(0xFF6B6B73),
    onPrimary = Color(0xFFFAFAF9),
    aura = Color(0xFF5B3FD1),
    auraText = Color(0xFF5B3FD1),
    auraTextOnMedia = Color(0xFFB8A4FF),
    onAura = Color(0xFFFFFFFF),
    live = Color(0xFFA32D2D),
    onLive = Color(0xFFFCEBEB),
)

val DinizDarkColors = DinizColors(
    background = Color(0xFF0A0A0B),
    surface = Color(0xFF141416),
    surfaceRaised = Color(0xFF1F1F23),
    border = Color(0xFF2A2A2F),
    textPrimary = Color(0xFFF4F4F5),
    textSecondary = Color(0xFFA1A1AA),
    textMuted = Color(0xFF71717A),
    onPrimary = Color(0xFF0A0A0B),
    aura = Color(0xFF9B7BFF),
    auraText = Color(0xFFB8A4FF),
    auraTextOnMedia = Color(0xFFB8A4FF),
    onAura = Color(0xFF0A0A0B),
    live = Color(0xFFA32D2D),
    onLive = Color(0xFFFCEBEB),
)

object DinizGradient {
    /** Logo, icône d'app et bouton Aura sans texte. Aucun autre élément de l'interface. */
    val aube = listOf(Color(0xFF3B2A9E), Color(0xFF9B5FD6), Color(0xFFE58FB8))
    /** Bouton Aura avec libellé : variante plus profonde, texte blanc lisible (contraste ≥ 5:1). */
    val aubeTexte = listOf(Color(0xFF3B2A9E), Color(0xFF6A3FC0), Color(0xFFA04E9A))
    /** Mon don positif sur une œuvre : les crans du bouton Aura et la barre de la fiche ; dans l'écho, l'écusson « + ». */
    val positive = listOf(Color(0xFF5BE7A9), Color(0xFF0E9F6E))
    /** Mon don négatif sur une œuvre : les crans du bouton Aura (à l'envers) et la barre de la fiche ; dans l'écho, l'écusson « − ». */
    val negative = listOf(Color(0xFFFF8A8A), Color(0xFFD62F45))
}

object DinizFontFamilyName {
    const val ui = "Inter Tight"
    const val oeuvre = "Instrument Serif"
}

object DinizSpacing {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 20.dp
    val xxl = 28.dp
}

object DinizRadius {
    val sm = 8.dp
    val md = 12.dp
    val pill = 22.dp
}

object DinizFontSize {
    val label = 11.sp
    val caption = 12.sp
    val body = 13.sp
    val bodyLarge = 15.sp
    val workTitle = 19.sp
    val title = 28.sp
    val display = 44.sp
    val figure = 56.sp
}

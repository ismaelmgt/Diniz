package app.diniz.core.designsystem.theme

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import app.diniz.core.designsystem.R

/** Polices de la charte (ADR 0002). */
object DinizFonts {
    /** Interface, chiffres, titres d'écran. */
    val ui = FontFamily(
        Font(R.font.inter_tight_regular, FontWeight.Normal),
        Font(R.font.inter_tight_medium, FontWeight.Medium),
        Font(R.font.inter_tight_semibold, FontWeight.SemiBold),
        Font(R.font.inter_tight_bold, FontWeight.Bold),
    )

    /** Titres d'œuvres uniquement. */
    val oeuvre = FontFamily(
        Font(R.font.instrument_serif_italic, FontWeight.Normal, FontStyle.Italic),
    )

    // Les polices du texte par-dessus (les mêmes fichiers que le serveur, une seule graisse chacune).
    val machine = FontFamily(Font(R.font.ibm_plex_mono_medium))
    val affiche = FontFamily(Font(R.font.anton_regular))
    val manuscrit = FontFamily(Font(R.font.caveat_bold))
    val elegant = FontFamily(Font(R.font.playfair_display_semibold))
    val arrondi = FontFamily(Font(R.font.nunito_extrabold))
}

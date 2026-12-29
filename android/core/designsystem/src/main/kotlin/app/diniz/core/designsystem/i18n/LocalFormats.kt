package app.diniz.core.designsystem.i18n

import android.text.format.DateFormat
import java.text.NumberFormat
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Un format de date dans l'ordre et les mots de la langue de l'app, à partir de ses champs (« dMMM » : « 12 déc. »,
 * « Dec 12 », « 12. Dez. ») : jamais un motif écrit pour le français.
 */
fun localPattern(skeleton: String): DateTimeFormatter {
    val locale = Locale.getDefault()
    return DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale)
}

/** Un nombre tel que la langue l'écrit (« 2 200 », « 2,200 » ; « 0,5 », « 0.5 ») : jamais à la française en dur. */
fun localNumber(value: Number): String = NumberFormat.getNumberInstance(Locale.getDefault()).format(value)

/** Une vitesse de lecture (« 0,5× », « 0.5× », « 2× »). */
fun localSpeed(rate: Double): String = localNumber(rate) + "×"

/** Une part en pour cent, telle que la langue l'écrit (« 50 % », « 50% », « ٥٠٪ ») ; [fraction] de 0 à 1, arrondie. */
fun localPercent(fraction: Double): String = NumberFormat.getPercentInstance(Locale.getDefault()).format(fraction)

/**
 * Ajoute un texte traduit dont une partie est marquée en gras « **…** », comme sur iPhone : la phrase reste entière dans
 * chaque langue, le gras suit la traduction.
 */
fun androidx.compose.ui.text.AnnotatedString.Builder.appendBold(text: String) {
    text.split("**").forEachIndexed { index, part ->
        if (index % 2 == 1) {
            pushStyle(androidx.compose.ui.text.SpanStyle(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold))
            append(part)
            pop()
        } else {
            append(part)
        }
    }
}

/** Ajoute « 12 abonnés » traduit (sa forme de pluriel comprise), le nombre dans son style à lui (en gras). */
fun androidx.compose.ui.text.AnnotatedString.Builder.appendCount(text: String, number: Int, style: androidx.compose.ui.text.SpanStyle) {
    val digits = number.toString()
    val at = text.indexOf(digits)
    if (at < 0) {
        append(text)
        return
    }
    append(text.substring(0, at))
    pushStyle(style)
    append(digits)
    pop()
    append(text.substring(at + digits.length))
}

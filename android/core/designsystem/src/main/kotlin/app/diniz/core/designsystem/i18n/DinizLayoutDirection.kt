package app.diniz.core.designsystem.i18n

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.LayoutDirection

/*
 * De droite à gauche (arabe, hébreu, persan, ourdou), DINIZ ne se retourne pas : rien ne bouge, seule l'écriture se lit
 * dans son sens. L'app est déclarée sans miroir (supportsRtl="false" dans
 * le manifeste) : la disposition est celle du français partout. Les styles de DinizTextStyles lisent le sens de chaque
 * paragraphe dans son texte (TextDirection.Content) : un paragraphe arabe qui prend la largeur s'aligne à droite.
 */

/**
 * Le sens de lecture d'un texte d'après ses lettres (la première qui a un sens) : « موضوع حر » se lit de droite à gauche
 * dans toutes les langues de l'app, « Salomé V. » de gauche à droite. Sans lettre, de gauche à droite.
 */
fun readingDirectionOf(text: String): LayoutDirection {
    for (char in text) {
        when (Character.getDirectionality(char)) {
            Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> return LayoutDirection.Rtl
            Character.DIRECTIONALITY_LEFT_TO_RIGHT -> return LayoutDirection.Ltr
        }
    }
    return LayoutDirection.Ltr
}

/** Une pièce qui ne se retourne jamais, même posée sous un bloc de lecture (une bande de temps, des codes latins). */
@Composable
fun DinizFixedLayout(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr, content = content)
}

/**
 * Un titre resserré (espacement négatif) écrit en arabe ou en hébreu : sans espacement. Les lettres liées ne s'écartent
 * pas, et le titre mesuré plus court qu'il n'est dessiné se coupait au milieu du mot (« الرسائ / ل »).
 */
fun TextStyle.spacedFor(text: String): TextStyle =
    if (readingDirectionOf(text) == LayoutDirection.Rtl) copy(letterSpacing = TextUnit.Unspecified) else this

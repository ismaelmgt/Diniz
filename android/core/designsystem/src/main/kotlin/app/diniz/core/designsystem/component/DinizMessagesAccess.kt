package app.diniz.core.designsystem.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * La page des réglages de la messagerie (« Qui peut m'écrire », accusés de lecture…), fournie par l'app : les
 * Paramètres du Profil l'ouvrent sans dépendre de la messagerie. Elle reçoit de quoi revenir en arrière.
 */
val LocalMessagesSettings = staticCompositionLocalOf<(@Composable (onBack: () -> Unit) -> Unit)?> { null }

/**
 * « Partager » une œuvre : la feuille « Envoyer à… » de la messagerie, fournie une fois par l'app. Le panneau « ••• »
 * d'une œuvre l'ouvre sans dépendre de la messagerie ; elle reçoit l'œuvre et de quoi se refermer. Sans elle, le
 * partage vers les autres apps du téléphone.
 */
val LocalWorkShare = staticCompositionLocalOf<(@Composable (work: DinizSharedWork, onDone: () -> Unit) -> Unit)?> { null }

/**
 * L'œuvre qu'on envoie, telle que la feuille « Envoyer à… » la montre en tête : son image, son titre, son auteur.
 * [imageUrl] : la vignette (l'image publiée, l'affiche d'une vidéo, la couverture d'une page) ; sans elle, pas de
 * vignette. [link] : ce que « Autres apps » envoie hors de DINIZ ; sans lien, seule la messagerie est proposée.
 */
data class DinizSharedWork(
    val id: String,
    val title: String,
    val creatorHandle: String,
    val imageUrl: String? = null,
    val link: String? = null,
)

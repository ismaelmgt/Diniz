package app.diniz

import androidx.compose.runtime.Composable
import app.diniz.core.designsystem.component.DinizLiveScreens
import app.diniz.core.designsystem.studio.PublicationCenter

/**
 * Version de prod : pas de directs. `:feature:live` (LiveKit et son WebRTC) n'est pas lié à l'APK tant que la
 * démarche réglementaire n'est pas terminée ; rien des directs ne paraît (`LocalLive` vaut `null`).
 */
@Suppress("UNUSED_PARAMETER") // i18n: annotation du compilateur
@Composable
internal fun dinizLive(publications: PublicationCenter): DinizLiveScreens? = null

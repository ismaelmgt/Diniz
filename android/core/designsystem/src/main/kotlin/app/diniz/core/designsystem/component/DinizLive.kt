package app.diniz.core.designsystem.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Les directs (LiveKit) : seulement dans la version de dev, comme `DINIZ_LIVE` sur l'iPhone. Le module `:feature:live`
 * n'est lié qu'en debug ; en release, [LocalLive] vaut `null` et rien des directs ne paraît (ni « Un direct » dans le
 * « + » du profil, ni vignettes DIRECT dans la rangée de Messages, ni liseré rouge) : WebRTC n'est pas dans l'APK de prod,
 * tant que la démarche réglementaire n'est pas terminée.
 */
interface DinizLiveScreens {
    /** Préparer, puis être en direct, puis « Direct terminé » ; [onClose] quand l'artiste a fini. */
    @Composable
    fun Host(onClose: () -> Unit)

    /** Regarder le direct [streamId] ; [onClose] au glissé vers le bas ou à la fin. */
    @Composable
    fun Viewer(streamId: String, onClose: () -> Unit)
}

val LocalLive = staticCompositionLocalOf<DinizLiveScreens?> { null }

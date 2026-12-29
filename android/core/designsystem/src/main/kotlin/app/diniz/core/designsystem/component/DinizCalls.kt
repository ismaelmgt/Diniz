package app.diniz.core.designsystem.component

import android.app.Application
import androidx.compose.runtime.Composable
import app.diniz.core.domain.VoicePerson

/**
 * Les appels audio (WebRTC) : seulement dans la version de dev, comme `DINIZ_CALLS` sur l'iPhone. Les modules
 * `:core:calls` et `:feature:calls` ne sont liés qu'en debug, et seul ce dernier lie [DinizCalls] (Hilt) ; l'app le
 * déclare facultatif (`@BindsOptionalOf`) : en release il est absent et rien des appels ne paraît (ni « Appeler » dans
 * une conversation, ni écran d'appel, ni sonnerie). WebRTC n'est pas dans l'APK de prod, tant que la démarche réglementaire n'est pas terminée.
 */
interface DinizCalls {
    /** Au lancement de l'app : un appel qui arrive par le temps réel sonne tant que l'app tourne. */
    fun start(app: Application)

    /**
     * Le toucher sur « Appeler » [peer] : un appel déjà en cours rouvre son écran ; sinon le micro d'abord (expliqué
     * dans un panneau DINIZ), puis l'appel et son écran.
     */
    @Composable
    fun rememberCall(peer: VoicePerson): () -> Unit
}

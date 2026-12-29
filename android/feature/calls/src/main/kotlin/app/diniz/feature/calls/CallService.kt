package app.diniz.feature.calls

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import app.diniz.core.domain.VoiceCalls
import app.diniz.core.domain.VoicePhase
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Le service au premier plan d'un appel en cours : il garde le micro et le son quand l'app passe en arrière-plan, et
 * porte la notification « appel en cours » (durée, raccrocher). Il s'arrête de lui-même à la fin de l'appel.
 */
@AndroidEntryPoint
class CallService : Service() {
    @Inject lateinit var calls: VoiceCalls
    @Inject lateinit var notifier: CallNotifier

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watching = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Android exige le premier plan dans les 5 s qui suivent le démarrage, même si l'appel vient de finir : on
        // montre l'appel (ou le dernier connu), puis on s'en va s'il n'y a plus rien à porter.
        val call = calls.current.value ?: notifier.lastCall
        val shown = call != null && runCatching { promote(call) }.isSuccess
        if (!shown || call?.phase == VoicePhase.ENDED || call?.phase == VoicePhase.RINGING || calls.current.value == null) {
            if (shown) ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        if (!watching) {
            watching = true
            // La notification suit l'appel (« Sonnerie… », puis la durée) ; fini : le service s'en va.
            scope.launch {
                calls.current.map { it?.phase to it?.connectedAt }.distinctUntilChanged().collect {
                    val now = calls.current.value
                    if (now == null || now.phase == VoicePhase.ENDED) {
                        ServiceCompat.stopForeground(this@CallService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    } else {
                        runCatching { promote(now) }
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun promote(call: app.diniz.core.domain.VoiceCall) {
        val type = if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
        ServiceCompat.startForeground(this, CallNotifier.ID_ONGOING, notifier.ongoing(call), type)
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}

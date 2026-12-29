package app.diniz.feature.calls

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.diniz.core.domain.VoiceCalls
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/** Les boutons des notifications d'appel qui n'ouvrent pas l'app : refuser, raccrocher. */
@AndroidEntryPoint
class CallActionReceiver : BroadcastReceiver() {
    @Inject lateinit var calls: VoiceCalls

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_DECLINE -> calls.decline()
            ACTION_HANG_UP -> calls.hangUp()
        }
    }

    companion object {
        const val ACTION_DECLINE = "app.diniz.action.CALL_DECLINE" // i18n: identifiant technique
        const val ACTION_HANG_UP = "app.diniz.action.CALL_HANG_UP" // i18n: identifiant technique

        fun intent(context: Context, action: String): PendingIntent = PendingIntent.getBroadcast(
            context, action.hashCode(), Intent(context, CallActionReceiver::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}

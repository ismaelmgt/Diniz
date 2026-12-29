package app.diniz.feature.calls

import android.app.Activity
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.content.ContextCompat
import app.diniz.core.domain.VoiceCall
import app.diniz.core.domain.VoiceCalls
import app.diniz.core.domain.VoiceEnd
import app.diniz.core.domain.VoicePhase
import app.diniz.core.domain.tr
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Ce que le téléphone montre d'un appel DINIZ, hors de l'écran d'appel : la notification d'un appel qui arrive (plein
 * écran, sonnerie), celle de l'appel en cours (le service au premier plan qui garde le micro), et « Appel manqué ».
 * Sans Firebase, un appel ne sonne que si l'app tourne : il arrive par le temps réel.
 */
@Singleton
class CallNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
    private val calls: VoiceCalls,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val notifications = NotificationManagerCompat.from(context)
    private var startedActivities = 0
    private var ringtone: Ringtone? = null
    private var ringingId: String? = null
    private var serviceRunning = false

    /** Le dernier appel connu : la notification du service s'il démarre juste après la fin de l'appel. */
    internal var lastCall: VoiceCall? = null
        private set

    /** L'écran d'appel est visible : inutile de l'ouvrir de nouveau. */
    var screenVisible = false

    /** Au lancement de l'app : écouter l'appel en cours et savoir si l'app est au premier plan. */
    fun start(app: Application) {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                startedActivities++
            }

            override fun onActivityStopped(activity: Activity) {
                startedActivities = (startedActivities - 1).coerceAtLeast(0)
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
        scope.launch { calls.current.collect(::render) }
    }

    private fun render(call: VoiceCall?) {
        if (call != null) lastCall = call
        when (call?.phase) {
            VoicePhase.RINGING -> if (ringingId != call.id) {
                ringingId = call.id
                showIncoming(call)
                // L'app est ouverte : l'écran d'appel vient tout de suite, comme sur l'iPhone.
                if (startedActivities > 0 && !screenVisible) openScreen()
            }
            VoicePhase.CALLING, VoicePhase.CONNECTING, VoicePhase.ACTIVE -> {
                stopRinging()
                if (!serviceRunning) {
                    serviceRunning = runCatching { ContextCompat.startForegroundService(context, Intent(context, CallService::class.java)) }.isSuccess
                }
            }
            VoicePhase.ENDED, null -> {
                if (call != null && call.incoming && ringingId == call.id && (call.end == VoiceEnd.MISSED || call.end == VoiceEnd.CANCELED)) {
                    showMissed(call)
                    ringingId = null
                }
                stopRinging()
                if (serviceRunning) {
                    context.stopService(Intent(context, CallService::class.java))
                    serviceRunning = false
                }
                if (call == null) ringingId = null
            }
        }
    }

    private fun openScreen(action: String = Intent.ACTION_VIEW) {
        runCatching { context.startActivity(CallActivity.intent(context, action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    /** L'appel qui arrive : notification plein écran (téléphone verrouillé), décrocher ou refuser, et la sonnerie. */
    private fun showIncoming(call: VoiceCall) {
        ensureChannels()
        val caller = Person.Builder().setName(call.peer.displayName).setImportant(true).build()
        val fullScreen = activityIntent(Intent.ACTION_VIEW, REQUEST_VIEW)
        val answer = activityIntent(CallActivity.ACTION_ANSWER, REQUEST_ANSWER)
        val decline = CallActionReceiver.intent(context, CallActionReceiver.ACTION_DECLINE)
        val canFullScreen = Build.VERSION.SDK_INT < 34 || context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()
        val builder = NotificationCompat.Builder(context, CHANNEL_INCOMING)
            .setSmallIcon(R.drawable.ic_appel)
            .setContentTitle(call.peer.displayName)
            .setContentText(tr("Appel audio Diniz"))
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(fullScreen)
        // Le style « appel » d'Android exige l'écran plein ; sans lui (refusé dans les réglages), deux boutons simples.
        if (canFullScreen) {
            builder.setFullScreenIntent(fullScreen, true)
                .setStyle(NotificationCompat.CallStyle.forIncomingCall(caller, decline, answer))
        } else {
            builder.addAction(0, tr("Refuser"), decline).addAction(0, tr("Décrocher"), answer)
        }
        val notification = builder.build().apply { flags = flags or Notification.FLAG_INSISTENT }
        val shown = runCatching { notifications.notify(ID_INCOMING, notification) }.isSuccess
        // Notifications refusées : la sonnerie vient de l'app elle-même ; sinon, du canal (réglages du téléphone).
        if (!shown || !notifications.areNotificationsEnabled()) startRinging()
    }

    private fun showMissed(call: VoiceCall) {
        ensureChannels()
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
            PendingIntent.getActivity(context, REQUEST_MISSED, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_MISSED)
            .setSmallIcon(R.drawable.ic_appel)
            .setContentTitle(tr("Appel manqué de %1\$s", call.peer.displayName))
            .setCategory(NotificationCompat.CATEGORY_MISSED_CALL)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        notifications.cancel(ID_INCOMING)
        runCatching { notifications.notify(call.id.hashCode(), notification) }
    }

    /** La notification de l'appel en cours, portée par [CallService] : la durée, et raccrocher. */
    internal fun ongoing(call: VoiceCall): Notification {
        ensureChannels()
        val person = Person.Builder().setName(call.peer.displayName).setImportant(true).build()
        val hangUp = CallActionReceiver.intent(context, CallActionReceiver.ACTION_HANG_UP)
        val status = when (call.phase) {
            VoicePhase.CALLING -> tr("Sonnerie…")
            VoicePhase.CONNECTING -> tr("Connexion…")
            else -> tr("Appel audio Diniz")
        }
        val builder = NotificationCompat.Builder(context, CHANNEL_ONGOING)
            .setSmallIcon(R.drawable.ic_appel)
            .setContentTitle(call.peer.displayName)
            .setContentText(status)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(activityIntent(Intent.ACTION_VIEW, REQUEST_VIEW))
            .setStyle(NotificationCompat.CallStyle.forOngoingCall(person, hangUp))
        call.connectedAt?.let { connected ->
            builder.setUsesChronometer(true).setShowWhen(true).setWhen(System.currentTimeMillis() - (SystemClock.elapsedRealtime() - connected))
        }
        return builder.build()
    }

    private fun activityIntent(action: String, request: Int): PendingIntent =
        PendingIntent.getActivity(context, request, CallActivity.intent(context, action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun startRinging() {
        if (ringtone != null) return
        val uri = RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_RINGTONE) ?: return
        ringtone = RingtoneManager.getRingtone(context, uri)?.apply {
            audioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build()
            if (Build.VERSION.SDK_INT >= 28) isLooping = true
            runCatching { play() }
        }
    }

    private fun stopRinging() {
        notifications.cancel(ID_INCOMING)
        ringtone?.let { runCatching { it.stop() } }
        ringtone = null
    }

    /** Les canaux, créés (ou renommés dans la langue de l'app) au premier besoin. */
    private fun ensureChannels() {
        val manager = context.getSystemService(NotificationManager::class.java)
        val ring = RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_RINGTONE)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_INCOMING, tr("Appels entrants"), NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(ring, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build())
                enableVibration(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ONGOING, tr("Appel en cours"), NotificationManager.IMPORTANCE_LOW).apply { setSound(null, null) },
        )
        manager.createNotificationChannel(NotificationChannel(CHANNEL_MISSED, tr("Appels manqués"), NotificationManager.IMPORTANCE_DEFAULT))
    }

    internal companion object {
        const val ID_INCOMING = 4101
        const val ID_ONGOING = 4102
        const val CHANNEL_INCOMING = "diniz.appels.entrants" // i18n: identifiant technique
        const val CHANNEL_ONGOING = "diniz.appels.en_cours" // i18n: identifiant technique
        const val CHANNEL_MISSED = "diniz.appels.manques" // i18n: identifiant technique
        private const val REQUEST_VIEW = 1
        private const val REQUEST_ANSWER = 2
        private const val REQUEST_MISSED = 3
    }
}

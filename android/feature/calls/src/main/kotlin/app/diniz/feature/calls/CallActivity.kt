package app.diniz.feature.calls

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import app.diniz.core.designsystem.i18n.DinizLanguage
import app.diniz.core.designsystem.theme.DinizPreferences
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.designsystem.theme.DinizThemeChoice
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * L'écran d'un appel audio, dans sa propre activité : la notification d'un appel qui arrive l'ouvre en plein écran,
 * téléphone verrouillé compris ; la conversation l'ouvre pour un appel qu'on passe. Il se ferme à la fin de l'appel.
 */
@AndroidEntryPoint
class CallActivity : ComponentActivity() {
    @Inject lateinit var notifier: CallNotifier

    /** Chaque « Décrocher » de la notification (même l'écran déjà ouvert) relance l'écran avec la demande. */
    private var answerRequest by mutableIntStateOf(0)

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(DinizLanguage.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!DinizLanguage.install(this)) return
        // Par-dessus l'écran verrouillé, et l'écran s'allume pour un appel qui arrive.
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION") // i18n: annotation du compilateur
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        enableEdgeToEdge()
        DinizPreferences.init(applicationContext)
        if (savedInstanceState == null && intent?.action == ACTION_ANSWER) answerRequest = 1
        setContent {
            val dark = when (DinizPreferences.theme) {
                DinizThemeChoice.SYSTEM -> isSystemInDarkTheme()
                DinizThemeChoice.LIGHT -> false
                DinizThemeChoice.DARK -> true
            }
            val density = LocalDensity.current
            DinizTheme(darkTheme = dark) {
                CompositionLocalProvider(LocalDensity provides Density(density.density, 1f)) {
                    key(answerRequest) {
                        VoiceCallScreen(answerOnOpen = answerRequest > 0, onClose = ::finish)
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == ACTION_ANSWER) answerRequest += 1
    }

    override fun onStart() {
        super.onStart()
        notifier.screenVisible = true
    }

    override fun onStop() {
        notifier.screenVisible = false
        super.onStop()
    }

    companion object {
        const val ACTION_ANSWER = "app.diniz.action.CALL_ANSWER" // i18n: identifiant technique

        fun intent(context: Context, action: String): Intent = Intent(context, CallActivity::class.java).setAction(action)
    }
}

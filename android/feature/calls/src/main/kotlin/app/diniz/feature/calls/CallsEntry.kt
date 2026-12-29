package app.diniz.feature.calls

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import app.diniz.core.designsystem.component.DinizCalls
import app.diniz.core.domain.VoiceCalls
import app.diniz.core.domain.VoicePerson
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton

/** Les appels audio pour le reste de l'app (version de dev seulement) : la sonnerie, et « Appeler » d'une conversation. */
@Singleton
class CallsEntry @Inject constructor(
    private val calls: VoiceCalls,
    private val notifier: CallNotifier,
) : DinizCalls {
    override fun start(app: Application) = notifier.start(app)

    @Composable
    override fun rememberCall(peer: VoicePerson): () -> Unit {
        val gate = rememberCallPermissionGate()
        val context = LocalContext.current
        return remember(peer, gate, context) {
            {
                // Un appel déjà en cours : on y retourne ; sinon le micro d'abord, puis l'appel et son écran.
                if (calls.current.value != null) openVoiceCallScreen(context)
                else gate.run {
                    calls.call(peer)
                    openVoiceCallScreen(context)
                }
            }
        }
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class CallsModule {
    @Binds abstract fun calls(entry: CallsEntry): DinizCalls
}

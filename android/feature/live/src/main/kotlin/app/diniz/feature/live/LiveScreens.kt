package app.diniz.feature.live

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import app.diniz.core.designsystem.component.DinizLiveScreens
import app.diniz.core.designsystem.studio.PublicationCenter
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

/** Les écrans des directs, donnés à l'interface par [app.diniz.core.designsystem.component.LocalLive] (debug seulement). */
object LiveScreens : DinizLiveScreens {
    @Composable
    override fun Host(onClose: () -> Unit) = LiveHostScreen(onClose)

    @Composable
    override fun Viewer(streamId: String, onClose: () -> Unit) = LiveViewerScreen(streamId, onClose)
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface LiveEntryPoint {
    fun replays(): LiveReplays
}

/**
 * Les écrans des directs pour la racine de l'app, comme `LiveScreens.make` sur l'iPhone : les rediffusions en attente
 * repartent dès le lancement, par la file d'envoi des publications ([publications]).
 */
@Composable
fun rememberLiveScreens(publications: PublicationCenter): DinizLiveScreens {
    val context = LocalContext.current
    val replays = remember { EntryPointAccessors.fromApplication(context.applicationContext, LiveEntryPoint::class.java).replays() }
    LaunchedEffect(publications) { replays.attach(publications.uploads) }
    return LiveScreens
}

package app.diniz.feature.live

import android.content.Context
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.VIEW_MODEL_STORE_OWNER_KEY
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.MutableCreationExtras
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.diniz.core.domain.DinizFailure
import app.diniz.core.designsystem.genese.StoryTarget
import app.diniz.core.domain.LiveStream
import app.diniz.core.domain.tr
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.time.Duration
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Lancer mon direct : l'appareil allumé, de quoi il parle, qui le voit (mes abonnés), puis « Lancer le direct ». En
 * direct : le temps écoulé et le nombre de personnes qui regardent, le micro, changer de caméra, « Terminer ».
 * Terminé : sa durée et combien de personnes l'ont regardé, puis OK.
 */
@HiltViewModel
class LiveHostViewModel @Inject constructor(
    @ApplicationContext context: Context,
    private val replays: LiveReplays,
) : ViewModel() {
    internal sealed interface Phase {
        data object Preparing : Phase
        data object Starting : Phase
        data class Live(val stream: LiveStream) : Phase
        data class Ended(val stream: LiveStream, val duration: Duration, val viewers: Int, val recording: File?) : Phase
    }

    private val streams = replays.streams
    internal val session = LiveSession(context, replays.scope)
    internal var phase by mutableStateOf<Phase>(Phase.Preparing)
        private set
    internal var target by mutableStateOf<StoryTarget>(StoryTarget.Simple)
    internal var notice by mutableStateOf<String?>(null)
        private set
    internal var isCameraDenied by mutableStateOf(false)
        private set
    /** « Le revoir en story » : allumé d'office, l'artiste l'éteint s'il ne veut pas. */
    internal var keepsReplay by mutableStateOf(true)
    private var prepared = false
    private var left = false

    /** Une fois les autorisations demandées : l'appareil. */
    internal fun prepare(cameraAllowed: Boolean) {
        if (prepared) return
        prepared = true
        isCameraDenied = !cameraAllowed || !session.prepareCamera()
    }

    internal fun launch(onSuccess: () -> Unit) {
        if (phase != Phase.Preparing) return
        phase = Phase.Starting
        notice = null
        viewModelScope.launch {
            try {
                val signingKey = session.signingKey
                val access = when (val chosen = target) {
                    StoryTarget.Simple -> streams.start(null, null, signingKey)
                    is StoryTarget.Existing -> streams.start(chosen.id, null, signingKey)
                    is StoryTarget.New -> streams.start(null, chosen.title, signingKey)
                }
                try {
                    session.publish(access)
                } catch (error: Exception) {
                    // Même si l'écran vient d'être libéré (lancement annulé) : le direct ouvert au serveur se ferme.
                    withContext(NonCancellable) { runCatching { streams.end(access.stream.id) } }
                    throw error
                }
                phase = Phase.Live(access.stream)
                session.sendSnapshots(access.stream.id, streams)
                onSuccess()
            } catch (rejected: DinizFailure.Rejected) {
                notice = rejected.reason
                phase = Phase.Preparing
            } catch (_: Exception) {
                notice = tr("Le direct n'a pas pu démarrer. Réessaie dans un instant.")
                phase = Phase.Preparing
            }
        }
    }

    internal fun finish() {
        val live = phase as? Phase.Live ?: return
        viewModelScope.launch {
            val duration = Duration.between(live.stream.startedAt, Instant.now()).coerceAtLeast(Duration.ZERO)
            val viewers = session.peakViewers
            val recording = session.stopRecording()
            phase = Phase.Ended(live.stream, duration, viewers, recording)
            runCatching { streams.end(live.stream.id) }
            session.leave()
        }
    }

    /** OK : l'enregistrement part (il devient une story une fois reçu) ou quitte le téléphone. */
    internal fun done() {
        val ended = phase as? Phase.Ended ?: return
        val recording = ended.recording ?: return
        if (keepsReplay) replays.send(recording, ended.stream.id) else recording.delete()
        phase = ended.copy(recording = null)
    }

    /**
     * L'écran s'en va (Annuler, retour, l'app fermée) : un direct en cours se termine, l'appareil s'éteint. Rien ne
     * dépend plus de cet écran ensuite ; le travail continue dans la portée des rediffusions, qui vit autant que l'app.
     */
    internal fun leaveScreen() {
        if (left) return
        left = true
        val live = phase as? Phase.Live
        replays.scope.launch {
            if (live != null) runCatching { streams.end(live.stream.id) }
            session.leave()
        }
    }

    override fun onCleared() = leaveScreen()

    internal fun isLive(): Boolean = phase is Phase.Live

    /** L'app passe en arrière-plan pendant le direct : le micro et l'appareil se coupent ; ils reprennent au retour. */
    internal fun pause() {
        if (phase is Phase.Live) viewModelScope.launch { session.pause() }
    }

    internal fun resume() {
        if (phase is Phase.Live) viewModelScope.launch { session.resume() }
    }
}

/**
 * Regarder le direct d'un artiste que je suis : son image en plein écran, son nom (un toucher ouvre son profil), l'œuvre
 * dont il parle, le temps écoulé et combien de personnes regardent. Pas de commentaires.
 */
@HiltViewModel
class LiveViewerViewModel @Inject constructor(
    @ApplicationContext context: Context,
    private val replays: LiveReplays,
) : ViewModel() {
    private val streams = replays.streams
    internal val session = LiveSession(context, replays.scope)
    internal var stream by mutableStateOf<LiveStream?>(null)
        private set
    internal var isOver by mutableStateOf(false)
        private set
    private var started = false
    private var left = false

    internal fun watch(streamId: String) {
        if (started) return
        started = true
        viewModelScope.launch {
            try {
                val access = streams.join(streamId)
                stream = access.stream
                session.watch(access)
            } catch (_: Exception) {
                finished()
            }
        }
    }

    internal fun finished() {
        if (isOver) return
        isOver = true
        replays.scope.launch { session.leave() }
    }

    internal fun leaveScreen() {
        if (left) return
        left = true
        replays.scope.launch { session.leave() }
    }

    override fun onCleared() = leaveScreen()
}

/**
 * Les ViewModels des écrans de direct, une boîte par ouverture d'écran. Gardée à la rotation ; vidée dès que l'écran
 * s'en va pour de bon (`onCleared` : le direct se termine, la [LiveSession] se libère). Sans elle, chaque ouverture
 * laissait son ViewModel, et sa session, dans le magasin de l'activité jusqu'à la fin de celle-ci.
 */
internal class LiveScreenStores : ViewModel() {
    private val stores = mutableMapOf<String, ViewModelStore>()

    fun store(opening: String): ViewModelStore = stores.getOrPut(opening) { ViewModelStore() }

    fun release(opening: String) {
        stores.remove(opening)?.clear()
    }

    override fun onCleared() {
        stores.values.forEach { it.clear() }
        stores.clear()
    }
}

/**
 * Le magasin d'une ouverture : ses ViewModels y vivent ; la fabrique (Hilt) et ses extras restent ceux de l'écran
 * parent, sauf le propriétaire, pour que l'état associé parte aussi avec la boîte.
 */
private class LiveScreenOwner(
    private val parent: ViewModelStoreOwner,
    override val viewModelStore: ViewModelStore,
) : ViewModelStoreOwner, HasDefaultViewModelProviderFactory {
    private val defaults get() = parent as? HasDefaultViewModelProviderFactory

    override val defaultViewModelProviderFactory: ViewModelProvider.Factory
        get() = defaults?.defaultViewModelProviderFactory ?: ViewModelProvider.NewInstanceFactory()

    override val defaultViewModelCreationExtras: CreationExtras
        get() = MutableCreationExtras(defaults?.defaultViewModelCreationExtras ?: CreationExtras.Empty).apply {
            this[VIEW_MODEL_STORE_OWNER_KEY] = this@LiveScreenOwner
        }
}

/**
 * Où ranger le ViewModel d'un écran de direct : le même après une rotation, un neuf à chaque ouverture, libéré quand
 * l'écran se ferme (Annuler, retour, glissé, l'app fermée), pas quand il tourne.
 */
@Composable
internal fun rememberLiveScreenOwner(): ViewModelStoreOwner {
    val opening = rememberSaveable { UUID.randomUUID().toString() }
    val parent = checkNotNull(LocalViewModelStoreOwner.current) { "Pas de ViewModelStoreOwner pour l'écran du direct" } // i18n: erreur interne
    val stores: LiveScreenStores = viewModel(
        parent,
        key = "directs-ecrans", // i18n: clé interne
        factory = viewModelFactory { initializer { LiveScreenStores() } },
    )
    val activity = LocalActivity.current
    val owner = remember(stores, opening) { LiveScreenOwner(parent, stores.store(opening)) }
    DisposableEffect(stores, opening) {
        onDispose { if (activity?.isChangingConfigurations != true) stores.release(opening) }
    }
    return owner
}

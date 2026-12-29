package app.diniz.core.designsystem.genese

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.diniz.core.designsystem.component.DinizLayer
import app.diniz.core.designsystem.component.DinizLayerEffect
import app.diniz.core.domain.DinizFailure
import app.diniz.core.domain.GenesisFragment
import app.diniz.core.domain.GenesisMediaFile
import app.diniz.core.domain.GenesisRailEntry
import app.diniz.core.domain.GenesisRepository
import app.diniz.core.domain.GenesisSummary
import app.diniz.core.domain.LiveStreamEntry
import app.diniz.core.domain.LiveStreamsRepository
import app.diniz.core.domain.StorySoundChoice
import app.diniz.core.domain.WorkGenesis
import app.diniz.core.domain.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * La Genèse (les stories de DINIZ), partagée par l'app : la rangée en haut de Messages, mes Genèses, le lecteur et
 * l'ajout d'une story. Posée une fois à la racine ([LocalGenesis]), comme `\.dinizGenesis` sur l'iPhone.
 */
class GenesisCenter(
    private val repository: GenesisRepository,
    private val scope: CoroutineScope,
    private val loadMyHandle: suspend () -> String?,
) {
    /** La rangée : les artistes que je suis (et moi) qui ont posé des stories ces dernières 24 h. */
    var rail by mutableStateOf(emptyList<GenesisRailEntry>())
        private set

    /** Mes Genèses (en cours d'abord). */
    var mine by mutableStateOf(emptyList<GenesisSummary>())
        private set
    var isSending by mutableStateOf(false)
        private set

    /** Ce qui n'a pas abouti, à dire dans l'écran qui l'a demandé. */
    var message by mutableStateOf<String?>(null)

    /** Mon identifiant : ma propre story ne se marque pas « vue », et seule la mienne se supprime. */
    var myHandle by mutableStateOf<String?>(null)
        private set

    val openGeneses: List<GenesisSummary> get() = mine.filter { it.isOpen }

    suspend fun loadRail() {
        // Relu à chaque chargement : après un changement de compte, « ma story » n'est plus celle de l'ancien.
        runCatching { loadMyHandle() }.getOrNull()?.let { myHandle = it }
        runCatching { repository.rail() }.onSuccess { rail = it }
    }

    suspend fun loadMine() {
        runCatching { repository.mine() }.onSuccess { all -> mine = all.sortedBy { !it.isOpen } }
    }

    /** Sa story en cours (les dernières 24 h), telle que la rangée la connaît. */
    fun story(handle: String): GenesisRailEntry? = rail.firstOrNull { it.creator.handle == handle && it.fragments > 0 }

    suspend fun fragments(handle: String): List<GenesisFragment> = runCatching { repository.fragments(handle) }.getOrDefault(emptyList())

    suspend fun workGenesis(workId: String): WorkGenesis? = runCatching { repository.ofWork(workId) }.getOrNull()

    /**
     * Pose une story : dans une œuvre en cours (existante, ou nouvelle si [newTitle] est donné), ou simple (ni l'une ni
     * l'autre : elle ne raconte aucune œuvre). `true` une fois posée.
     */
    suspend fun add(file: GenesisMediaFile, genesisId: String?, newTitle: String?, note: String, sound: StorySoundChoice? = null): Boolean {
        if (isSending) return false
        isSending = true
        message = null
        try {
            var target = genesisId
            if (newTitle != null) target = repository.create(newTitle).id
            if (target != null) repository.addFragment(target, file, note, sound) else repository.addSimple(file, note, sound)
            loadMine()
            loadRail()
            return true
        } catch (failure: DinizFailure.Rejected) {
            message = failure.reason
        } catch (cancelled: CancellationException) {
            // L'écran qui l'a demandée s'en va : l'annulation remonte, ce n'est pas un échec à dire.
            throw cancelled
        } catch (error: Exception) {
            message = tr("La story n'est pas partie. Vérifie ta connexion et réessaie.")
        } finally {
            isSending = false
        }
        return false
    }

    fun markSeen(fragment: GenesisFragment) {
        if (fragment.seen) return
        scope.launch {
            repository.markSeen(fragment.id)
            loadRail()
        }
    }

    suspend fun deleteFragment(fragment: GenesisFragment): Boolean = try {
        repository.deleteFragment(fragment.id)
        loadRail()
        loadMine()
        true
    } catch (failure: DinizFailure.Rejected) {
        message = failure.reason
        false
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        message = tr("Le serveur ne répond pas. Réessaie dans un instant.")
        false
    }

    /** L'œuvre publiée née de cette Genèse : elle s'y attache pour toujours. */
    suspend fun attach(genesisId: String, workId: String): Boolean {
        message = null
        return try {
            repository.attach(genesisId, workId)
            loadMine()
            loadRail()
            true
        } catch (failure: DinizFailure.Rejected) {
            message = failure.reason
            false
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            message = tr("Le serveur ne répond pas. Réessaie dans un instant.")
            false
        }
    }
}

/** La Genèse de l'app ; `null` hors connexion (pas de rangée, pas de lien vers la naissance). */
val LocalGenesis = staticCompositionLocalOf<GenesisCenter?> { null }

/**
 * Les directs en cours de ceux que je suis : la rangée de Messages et les photos de profil les montrent. Fourni par
 * l'app ; ne sert que si les directs sont allumés (`LocalLive` non nul), comme `StreamCenter` sur l'iPhone.
 */
class StreamCenter(private val repository: LiveStreamsRepository, private val scope: CoroutineScope) {
    var live by mutableStateOf(emptyList<LiveStreamEntry>())
        private set

    /** Les écrans qui montrent les directs en ce moment (la rangée, chaque photo de profil) ; une seule relecture pour tous. */
    private var followers = 0
    private var polling: Job? = null

    suspend fun load() {
        runCatching { repository.live() }.onSuccess { live = it }
    }

    /**
     * Relit les directs toutes les huit secondes tant qu'un écran qui les montre est là : le premier lance la relecture,
     * le dernier qui s'en va l'arrête (appelé depuis le fil principal, comme les effets de Compose).
     */
    suspend fun follow() {
        followers += 1
        if (polling?.isActive != true) {
            polling = scope.launch {
                while (isActive) {
                    load()
                    delay(8_000)
                }
            }
        }
        try {
            awaitCancellation()
        } finally {
            followers -= 1
            if (followers == 0) {
                polling?.cancel()
                polling = null
            }
        }
    }

    /** Le direct en cours de cet artiste ; `null` s'il n'est pas en direct. */
    fun liveOf(handle: String): LiveStreamEntry? = live.firstOrNull { it.creator.handle == handle }
}

val LocalStreams = staticCompositionLocalOf<StreamCenter?> { null }

/** Un écran des stories (ou d'un direct) en plein écran, sur le noir, au-dessus de tout. */
@Composable
fun GenesisFullScreen(onDismiss: () -> Unit, layer: DinizLayer = DinizLayer.READING, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        DinizLayerEffect(layer, onDismiss)
        Box(Modifier.fillMaxSize().background(Color.Black)) { content() }
    }
}

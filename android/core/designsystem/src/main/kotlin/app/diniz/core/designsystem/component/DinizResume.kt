package app.diniz.core.designsystem.component

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Où l'app reprend après l'arrière-plan (comme sur l'iPhone) : selon le
 * temps passé dehors, on retrouve tout, la page sans ses fenêtres de passage, le début de l'onglet, ou le fil Général le
 * lendemain. Rien de ce qui est en cours d'écriture ne se perd : une fenêtre de travail ne se referme jamais d'elle-même,
 * et ce qu'il y a dessous l'attend.
 */
enum class DinizResumeLevel {
    /** Moins d'une minute : tout reste tel quel. */
    INTACT,

    /** D'une minute à un quart d'heure : les fenêtres de passage se referment. */
    TRANSIENT,

    /** Plus d'un quart d'heure : on retrouve l'onglet, à son début. */
    READING,

    /** Plus de huit heures : le fil Général, en haut. */
    FRESH,
    ;

    companion object {
        /** Le niveau qui suit une absence de cette durée, en millisecondes. */
        fun after(absenceMillis: Long): DinizResumeLevel = when {
            absenceMillis < 60_000L -> INTACT
            absenceMillis < 15 * 60_000L -> TRANSIENT
            absenceMillis < 8 * 3_600_000L -> READING
            else -> FRESH
        }
    }
}

/** La sorte d'une fenêtre (panneau, page plein écran), qui dit quand elle se referme d'elle-même au retour. */
enum class DinizLayer(internal val closesAt: DinizResumeLevel?) {
    /** Un menu, le panneau •••, une confirmation, un choix, une recherche, un sélecteur : refermé après une minute dehors. */
    TRANSIENT(DinizResumeLevel.TRANSIENT),

    /** Une œuvre en plein écran, un fil, une page qu'on lit : refermée après un quart d'heure. */
    READING(DinizResumeLevel.READING),

    /** Une création, un texte qu'on écrit : jamais refermée d'elle-même. */
    WORK(null),

    /** Un appel, un envoi : jamais interrompu. */
    LIVE(null),
}

/** Un retour dans l'app, avec son niveau ; [serial] grandit à chaque retour, pour que deux retours de même niveau se distinguent. */
@Immutable
data class DinizResume(val level: DinizResumeLevel, val serial: Int)

/** Un onglet touché alors qu'on y était déjà. */
@Immutable
data class DinizReselection(val tab: String, val serial: Int)

/**
 * L'horloge du retour : l'app lui dit quand elle passe en arrière-plan et quand elle revient ; chaque fenêtre et chaque
 * onglet regardent [resume] pour se refermer au bon niveau. Le temps est celui du téléphone depuis son démarrage
 * ([SystemClock.elapsedRealtime]) : changer l'heure ne compte pas, la veille si.
 */
@Stable
class DinizResumeClock {
    var resume by mutableStateOf(DinizResume(DinizResumeLevel.INTACT, 0))
        private set

    /** L'onglet touché alors qu'on y était déjà : il revient à son début. */
    var reselection by mutableStateOf(DinizReselection("", 0))
        private set

    /** Le moment où l'app est passée en arrière-plan ; `null` tant qu'elle est là. */
    var leftAt: Long? = null
        private set

    /** Pour chaque niveau, le numéro du dernier retour qui l'a atteint (0 : aucun). */
    private val latest = IntArray(DinizResumeLevel.entries.size)

    /** Le dernier retour vu par chaque onglet, pour qu'un onglet caché rattrape en revenant ceux qu'il a manqués. */
    private val seen = HashMap<String, Int>()

    /** Les fenêtres reçoivent un numéro d'ordre à leur ouverture ; celles de travail ouvertes gardent le leur ici. */
    private var opened = 0
    private val works = HashSet<Int>()

    fun left(at: Long = SystemClock.elapsedRealtime()) {
        if (leftAt == null) leftAt = at
    }

    fun returned(at: Long = SystemClock.elapsedRealtime()) {
        val since = leftAt ?: return
        leftAt = null
        val level = DinizResumeLevel.after(at - since)
        if (level == DinizResumeLevel.INTACT) return
        val serial = resume.serial + 1
        DinizResumeLevel.entries.filter { it <= level }.forEach { latest[it.ordinal] = serial }
        resume = DinizResume(level, serial)
    }

    fun reselect(tab: String) {
        reselection = DinizReselection(tab, reselection.serial + 1)
    }

    /** Une fenêtre de travail (ou en direct) est ouverte : rien de ce qu'il y a dessous ne se referme de lui-même. */
    val holdsWork: Boolean get() = works.isNotEmpty()

    internal fun open(): Int = ++opened

    internal fun holdWork(order: Int) {
        works += order
    }

    internal fun releaseWork(order: Int) {
        works -= order
    }

    /** Une fenêtre de travail a été ouverte après celle-ci (par-dessus) et l'est encore : celle-ci l'attend. */
    internal fun isUnderWork(order: Int): Boolean = works.any { it > order }

    /** Un retour d'au moins [level] est arrivé depuis la dernière fois que [key] a regardé ; [key] le note comme vu. */
    internal fun missed(key: String, level: DinizResumeLevel): Boolean {
        val now = resume.serial
        val before = seen.put(key, now) ?: now
        return latest[level.ordinal] > before
    }
}

/** L'horloge du retour de l'app, posée par l'activité. `null` (aperçus, tests) : rien ne se referme. */
val LocalResumeClock = staticCompositionLocalOf<DinizResumeClock?> { null }

/**
 * À poser dans le contenu d'une fenêtre (panneau, page plein écran) : elle se referme d'elle-même au retour dans l'app,
 * selon sa sorte et le temps passé dehors. Une fenêtre de travail ouverte par-dessus la garde ouverte : refermer celle
 * du dessous la ferait disparaître avec elle.
 */
@Composable
fun DinizLayerEffect(layer: DinizLayer, onDismiss: () -> Unit) {
    val clock = LocalResumeClock.current ?: return
    val dismiss by rememberUpdatedState(onDismiss)
    val order = remember(clock) { clock.open() }
    val closesAt = layer.closesAt
    if (closesAt == null) {
        DisposableEffect(clock, order) {
            clock.holdWork(order)
            onDispose { clock.releaseWork(order) }
        }
    } else {
        LaunchedEffect(clock, closesAt) {
            // Les retours d'avant l'ouverture ne la concernent pas.
            var handled = clock.resume.serial
            snapshotFlow { clock.resume }.collect { resume ->
                if (resume.serial <= handled) return@collect
                handled = resume.serial
                if (resume.level >= closesAt && !clock.isUnderWork(order)) dismiss()
            }
        }
    }
}

/**
 * Pour une pile de pages ou un état d'écran (ce qu'il y a sous toutes les fenêtres) : [action] est appelée à chaque
 * retour d'au moins ce niveau, sauf si une fenêtre de travail est ouverte.
 */
@Composable
fun DinizResumeEffect(atLeast: DinizResumeLevel, action: () -> Unit) {
    val clock = LocalResumeClock.current ?: return
    val act by rememberUpdatedState(action)
    LaunchedEffect(clock, atLeast) {
        var handled = clock.resume.serial
        snapshotFlow { clock.resume }.collect { resume ->
            if (resume.serial <= handled) return@collect
            handled = resume.serial
            if (resume.level >= atLeast && !clock.holdsWork) act()
        }
    }
}

/** L'onglet [tab] touché alors qu'on y était déjà : il revient à son début (sauf sous une fenêtre de travail). */
@Composable
fun DinizReselectEffect(tab: String, action: () -> Unit) {
    val clock = LocalResumeClock.current ?: return
    val act by rememberUpdatedState(action)
    LaunchedEffect(clock, tab) {
        var handled = clock.reselection.serial
        snapshotFlow { clock.reselection }.collect { reselection ->
            if (reselection.serial <= handled) return@collect
            handled = reselection.serial
            if (reselection.tab == tab && !clock.holdsWork) act()
        }
    }
}

/**
 * Comme [DinizResumeEffect], pour l'état d'un onglet qui vit hors de l'écran (dans son ViewModel) : un onglet caché ne
 * voit pas les retours ; il rattrape en revenant ceux qu'il a manqués. Un seul appel par onglet et par niveau ;
 * [action] doit pouvoir être rejouée sans dommage (revenir au début d'une pile déjà vide ne change rien).
 */
@Composable
fun DinizTabResumeEffect(tab: String, atLeast: DinizResumeLevel, action: () -> Unit) {
    val clock = LocalResumeClock.current ?: return
    val act by rememberUpdatedState(action)
    LaunchedEffect(clock, tab, atLeast) {
        snapshotFlow { clock.resume }.collect {
            if (clock.missed("$tab/${atLeast.name}", atLeast) && !clock.holdsWork) act()
        }
    }
}

/**
 * Le début d'un onglet : un quart d'heure dehors (rattrapé si l'onglet était caché), ou l'onglet touché à nouveau.
 * [action] revient au début de ses piles.
 */
@Composable
fun DinizTabStartEffect(tab: String, atLeast: DinizResumeLevel = DinizResumeLevel.READING, action: () -> Unit) {
    DinizTabResumeEffect(tab, atLeast, action)
    DinizReselectEffect(tab, action)
}

/** Les noms des onglets, partagés par la barre (qui signale l'onglet retouché) et les onglets (qui reviennent au début). */
object DinizTabName {
    const val GENERAL = "general"
    const val ECHO = "echo"
    const val BATTLES = "battles"
    const val MESSAGES = "messages"
    const val PROFIL = "profil"
}

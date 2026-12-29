package app.diniz.core.designsystem.theme

import android.content.Context
import app.diniz.core.domain.tr
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import app.diniz.core.domain.ChatMedia
import app.diniz.core.domain.MediaKind
import app.diniz.core.domain.WorkMedia
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class DinizThemeChoice(val label: String) { SYSTEM(tr("Système")), LIGHT(tr("Clair")), DARK(tr("Sombre")) }

enum class DinizAutoplay(val label: String) {
    ALWAYS(tr("Toujours")), WIFI(tr("Wi‑Fi")), NEVER(tr("Jamais"));

    /** Vrai si une vidéo doit partir seule, compte tenu du réseau du moment (jamais en économie). */
    fun allowsNow(context: Context): Boolean = if (DinizPreferences.mediaQuality(context) == DinizMediaQuality.ECONOMY) false else when (this) {
        ALWAYS -> true
        NEVER -> false
        WIFI -> context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered == false
    }
}

/**
 * La qualité des photos et des vidéos. « Adaptative » : la vidéo suit le débit pendant la lecture (flux HLS), la photo
 * suit le réseau. Les autres paliers sont fixes ; « Économie » coupe aussi la lecture automatique et le préchargement.
 */
enum class DinizMediaQuality(val label: String) {
    ADAPTIVE(tr("Adaptative")), HIGH(tr("Haute")), STANDARD(tr("Standard")), ECONOMY(tr("Économie"));

    companion object {
        /** Le réglage de chaque réseau, par défaut : adaptative partout, économie à l'étranger. */
        fun defaultFor(network: DinizNetworkKind) = if (network == DinizNetworkKind.ABROAD) ECONOMY else ADAPTIVE
    }
}

/**
 * Le réseau du moment, pour la qualité des médias : Wi‑Fi (ou tout réseau non facturé), données mobiles, ou à
 * l'étranger (itinérance, ou l'économiseur de données d'Android allumé).
 */
enum class DinizNetworkKind(val key: String) {
    WIFI("diniz.quality.wifi"), CELLULAR("diniz.quality.cellular"), ABROAD("diniz.quality.abroad");

    companion object {
        fun now(context: Context): DinizNetworkKind {
            val manager = context.getSystemService(ConnectivityManager::class.java) ?: return WIFI
            val capabilities = manager.getNetworkCapabilities(manager.activeNetwork) ?: return WIFI
            val roaming = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING)
            } else {
                @Suppress("DEPRECATION")
                manager.activeNetworkInfo?.isRoaming == true
            }
            val metered = manager.isActiveNetworkMetered
            val saver = metered && manager.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
            return when {
                roaming || saver -> ABROAD
                metered -> CELLULAR
                else -> WIFI
            }
        }
    }
}

/** La version à montrer en grand d'un média (œuvre, story, message), selon la qualité du moment. */
fun shownMediaUrl(context: Context, isVideo: Boolean, url: String, eco: String?, standard: String?, stream: String?): String {
    val network = DinizNetworkKind.now(context)
    return when (DinizPreferences.mediaQuality(context, network)) {
        DinizMediaQuality.HIGH -> url
        DinizMediaQuality.STANDARD -> standard ?: url
        DinizMediaQuality.ECONOMY -> eco ?: standard ?: url
        DinizMediaQuality.ADAPTIVE -> when {
            isVideo -> stream ?: if (network == DinizNetworkKind.WIFI) url else standard ?: url
            network == DinizNetworkKind.WIFI -> url
            network == DinizNetworkKind.CELLULAR -> standard ?: url
            else -> eco ?: standard ?: url
        }
    }
}

/** L'adresse à montrer en grand (fil, Infinite, stories), selon la qualité du moment. */
fun WorkMedia.shownUrl(context: Context): String =
    shownMediaUrl(context, kind == MediaKind.VIDEO, url, ecoUrl, standardUrl, streamUrl)

/** L'adresse d'une vignette (grilles, listes) : toujours la plus légère, la case est petite. */
val WorkMedia.thumbnailUrl: String get() = ecoUrl ?: standardUrl ?: url

/** Un média de message en grand (la visionneuse) ; null : il n'existe plus. */
fun ChatMedia.shownUrl(context: Context): String? =
    url?.let { shownMediaUrl(context, kind == "video", it, ecoUrl, standardUrl, streamUrl) }

/** Dans la bulle : la plus légère. */
val ChatMedia.thumbnailUrl: String? get() = ecoUrl ?: standardUrl ?: url

/**
 * Le chemin du défilement automatique de l'Infinite : en profondeur (de suite en suite, puis le fil suivant) ou en
 * surface (les œuvres de départ seules, l'une après l'autre).
 */
enum class InfiniteAutoPath(val label: String) { DEPTH(tr("En profondeur")), SURFACE(tr("En surface")) }

/**
 * Aux embranchements : la première suite créée par l'artiste, la plus récente, ou tous les chemins l'un après l'autre
 * (sans jamais rejouer une œuvre déjà vue).
 */
enum class InfiniteAutoFork(val label: String) {
    ARTIST(tr("Le chemin de l'artiste")), RECENT(tr("La plus récente")), ALL(tr("Tous les chemins"))
}

/**
 * Réglages d'affichage et de lecture, propres à l'appareil (Paramètres → Apparence, Lecture et données).
 * Lus comme des états Compose : l'interface se met à jour dès qu'ils changent.
 */
object DinizPreferences {
    private var store: SharedPreferences? = null

    var theme by mutableStateOf(DinizThemeChoice.SYSTEM)
        private set
    var autoplay by mutableStateOf(DinizAutoplay.ALWAYS)
        private set
    /** Son coupé : commun à toutes les vidéos, gardé d'une session à l'autre. */
    var muted by mutableStateOf(false)
        private set
    /** La phrase d'aide sur l'aura, fermée par la personne : elle ne revient qu'à la connexion suivante. */
    var auraHintDismissed by mutableStateOf(false)
        private set
    /** Le fil choisi dans le Général (POUR_TOI, ABONNEMENTS, RECENT) : on le retrouve en revenant dans l'app. */
    var feedMode by mutableStateOf<String?>(null)
        private set
    /** Le fil choisi dans l'Infinite, gardé à part de celui du Général : on le retrouve en revenant dans l'app. */
    var echoMode by mutableStateOf<String?>(null)
        private set
    /** Le salon de l'onglet Battles (son thème du jour), retrouvé en revenant dans l'app. */
    var battlesDomain by mutableStateOf<String?>(null)
        private set
    /** Le salon de l'arène des Battles ; vide : tous les salons (comme l'iPhone). */
    var arenaDomain by mutableStateOf("")
        private set
    /** Mes œuvres annoncées en battle déjà vues, les 200 dernières : elles ne reviennent pas. */
    var seenAnnounced by mutableStateOf<List<String>>(emptyList())
        private set
    /** Défilement automatique du Général : chaque œuvre laisse place à la suivante (désactivé par défaut). */
    var autoScroll by mutableStateOf(false)
        private set
    /** Le temps d'une photo (ou d'un texte) dans le défilement automatique, en secondes, parmi [autoScrollPhotoChoices]. */
    var autoScrollPhotoSeconds by mutableStateOf(8)
        private set
    /** Défilement automatique de l'Infinite (désactivé par défaut), et ses réglages. */
    var infiniteAuto by mutableStateOf(false)
        private set
    var infinitePath by mutableStateOf(InfiniteAutoPath.DEPTH)
        private set
    var infiniteFork by mutableStateOf(InfiniteAutoFork.ARTIST)
        private set
    /** La longueur d'un fil avant de passer au suivant, parmi [infiniteLengthChoices] ; 0 : le fil entier. */
    var infiniteLength by mutableStateOf(10)
        private set

    /** Avant de publier une image sans description, la demander une fois (activé par défaut). */
    var describeReminder by mutableStateOf(true)
        private set
    /** Montrer la pastille « ALT » sur les images décrites : la toucher affiche leur description (désactivé par défaut). */
    var showDescriptions by mutableStateOf(false)
        private set

    /** Qualité des médias, réseau par réseau (Lecture et données) : les mêmes clés que sur iPhone. */
    var qualityWifi by mutableStateOf(DinizMediaQuality.ADAPTIVE)
        private set
    var qualityCellular by mutableStateOf(DinizMediaQuality.ADAPTIVE)
        private set
    var qualityAbroad by mutableStateOf(DinizMediaQuality.ECONOMY)
        private set
    /** Forfait limité (carte prépayée…) : hors Wi‑Fi, tout en économie, sans lecture automatique. */
    var limitedPlan by mutableStateOf(false)
        private set
    private const val LIMITED_PLAN_KEY = "diniz.quality.limited"

    /** Le palier du moment : celui du réseau en cours, ou l'économie sur un forfait limité. */
    fun mediaQuality(context: Context, network: DinizNetworkKind = DinizNetworkKind.now(context)): DinizMediaQuality = when {
        network != DinizNetworkKind.WIFI && limitedPlan -> DinizMediaQuality.ECONOMY
        network == DinizNetworkKind.WIFI -> qualityWifi
        network == DinizNetworkKind.CELLULAR -> qualityCellular
        else -> qualityAbroad
    }

    val autoScrollPhotoChoices = listOf(5, 8, 12)
    val infiniteLengthChoices = listOf(5, 10, 0)

    /** Les clés des deux réglages de Paramètres › Décrire les images (les mêmes que sur iPhone). */
    private const val DESCRIBE_REMINDER_KEY = "diniz.alt.remind"
    private const val SHOW_DESCRIPTIONS_KEY = "diniz.alt.show"
    /** Les clés de l'arène (les mêmes que sur iPhone). */
    private const val ARENA_DOMAIN_KEY = "diniz.arena.domain"
    private const val SEEN_ANNOUNCED_KEY = "diniz.arena.seenAnnounced"

    /** À appeler une fois, au lancement de l'app. */
    fun init(context: Context) {
        val prefs = context.getSharedPreferences("diniz.preferences", Context.MODE_PRIVATE).also { store = it }
        theme = enumOr(prefs.getString("theme", null), DinizThemeChoice.SYSTEM)
        autoplay = enumOr(prefs.getString("autoplay", null), DinizAutoplay.ALWAYS)
        muted = prefs.getBoolean("muted", false)
        auraHintDismissed = prefs.getBoolean("auraHintDismissed", false)
        feedMode = prefs.getString("feedMode", null)
        echoMode = prefs.getString("echoMode", null)
        battlesDomain = prefs.getString("battlesDomain", null)
        autoScroll = prefs.getBoolean("autoScroll", false)
        autoScrollPhotoSeconds = prefs.getInt("autoScrollPhoto", 8).takeIf { it in autoScrollPhotoChoices } ?: 8
        infiniteAuto = prefs.getBoolean("infiniteAuto", false)
        infinitePath = enumOr(prefs.getString("infinitePath", null), InfiniteAutoPath.DEPTH)
        infiniteFork = enumOr(prefs.getString("infiniteFork", null), InfiniteAutoFork.ARTIST)
        infiniteLength = prefs.getInt("infiniteLength", 10).takeIf { it in infiniteLengthChoices } ?: 10
        describeReminder = prefs.getBoolean(DESCRIBE_REMINDER_KEY, true)
        showDescriptions = prefs.getBoolean(SHOW_DESCRIPTIONS_KEY, false)
        arenaDomain = prefs.getString(ARENA_DOMAIN_KEY, null).orEmpty()
        seenAnnounced = prefs.getString(SEEN_ANNOUNCED_KEY, null).orEmpty().split('\n').filter { it.isNotEmpty() }
        qualityWifi = qualityOf(prefs, DinizNetworkKind.WIFI)
        qualityCellular = qualityOf(prefs, DinizNetworkKind.CELLULAR)
        qualityAbroad = qualityOf(prefs, DinizNetworkKind.ABROAD)
        limitedPlan = prefs.getBoolean(LIMITED_PLAN_KEY, false)
    }

    /** Écrit comme sur iPhone : « adaptive », « high », « standard », « economy ». */
    private fun qualityOf(prefs: SharedPreferences, network: DinizNetworkKind): DinizMediaQuality =
        DinizMediaQuality.entries.firstOrNull { it.storedName == prefs.getString(network.key, null) }
            ?: DinizMediaQuality.defaultFor(network)

    private val DinizMediaQuality.storedName: String
        get() = when (this) {
            DinizMediaQuality.ADAPTIVE -> "adaptive"
            DinizMediaQuality.HIGH -> "high"
            DinizMediaQuality.STANDARD -> "standard"
            DinizMediaQuality.ECONOMY -> "economy"
        }

    fun updateQuality(network: DinizNetworkKind, value: DinizMediaQuality) {
        when (network) {
            DinizNetworkKind.WIFI -> qualityWifi = value
            DinizNetworkKind.CELLULAR -> qualityCellular = value
            DinizNetworkKind.ABROAD -> qualityAbroad = value
        }
        save { putString(network.key, value.storedName) }
    }

    fun updateLimitedPlan(value: Boolean) { limitedPlan = value; save { putBoolean(LIMITED_PLAN_KEY, value) } }

    fun updateTheme(value: DinizThemeChoice) { theme = value; save { putString("theme", value.name) } }
    fun updateAutoplay(value: DinizAutoplay) { autoplay = value; save { putString("autoplay", value.name) } }
    fun updateMuted(value: Boolean) { muted = value; save { putBoolean("muted", value) } }
    fun updateAuraHintDismissed(value: Boolean) { auraHintDismissed = value; save { putBoolean("auraHintDismissed", value) } }
    fun updateFeedMode(value: String) { feedMode = value; save { putString("feedMode", value) } }
    fun updateEchoMode(value: String) { echoMode = value; save { putString("echoMode", value) } }
    fun updateBattlesDomain(value: String) { battlesDomain = value; save { putString("battlesDomain", value) } }
    fun updateAutoScroll(value: Boolean) { autoScroll = value; save { putBoolean("autoScroll", value) } }
    fun updateAutoScrollPhotoSeconds(value: Int) { autoScrollPhotoSeconds = value; save { putInt("autoScrollPhoto", value) } }
    fun updateInfiniteAuto(value: Boolean) { infiniteAuto = value; save { putBoolean("infiniteAuto", value) } }
    fun updateInfinitePath(value: InfiniteAutoPath) { infinitePath = value; save { putString("infinitePath", value.name) } }
    fun updateInfiniteFork(value: InfiniteAutoFork) { infiniteFork = value; save { putString("infiniteFork", value.name) } }
    fun updateInfiniteLength(value: Int) { infiniteLength = value; save { putInt("infiniteLength", value) } }
    fun updateDescribeReminder(value: Boolean) { describeReminder = value; save { putBoolean(DESCRIBE_REMINDER_KEY, value) } }
    fun updateShowDescriptions(value: Boolean) { showDescriptions = value; save { putBoolean(SHOW_DESCRIPTIONS_KEY, value) } }
    fun updateArenaDomain(value: String) { arenaDomain = value; save { putString(ARENA_DOMAIN_KEY, value) } }
    /** Retenir ces annonces comme vues : les 200 dernières suffisent (un vieux duel ne revient plus de toute façon). */
    fun rememberAnnounced(ids: List<String>) {
        seenAnnounced = (seenAnnounced + ids).takeLast(200)
        save { putString(SEEN_ANNOUNCED_KEY, seenAnnounced.joinToString("\n")) }
    }

    private fun save(block: SharedPreferences.Editor.() -> Unit) { store?.edit()?.apply { block(); apply() } }

    private inline fun <reified E : Enum<E>> enumOr(name: String?, fallback: E): E =
        enumValues<E>().firstOrNull { it.name == name } ?: fallback
}

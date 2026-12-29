package app.diniz

import androidx.lifecycle.lifecycleScope
import app.diniz.core.domain.AuraGiftSession
import app.diniz.core.domain.LoadMyWorkAura
import app.diniz.core.domain.GiveAura
import app.diniz.core.domain.SaveRepository
import app.diniz.core.designsystem.saves.LocalSaves
import app.diniz.core.designsystem.saves.SaveCenter
import app.diniz.core.designsystem.echo.EchoCenter
import app.diniz.core.designsystem.echo.LocalEcho
import app.diniz.core.domain.EchoRepository
import app.diniz.core.domain.LoadOpenDomains
import app.diniz.core.domain.LoadCurrentAccount
import kotlinx.coroutines.launch
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import androidx.compose.runtime.key
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import app.diniz.core.designsystem.component.DinizResumeClock
import app.diniz.core.designsystem.component.DinizResumeLevel
import app.diniz.core.designsystem.component.LocalResumeClock
import app.diniz.core.designsystem.i18n.DinizLanguage
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import app.diniz.core.designsystem.component.dismissKeyboardOnSwipeDown
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.core.view.WindowCompat
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import app.diniz.core.designsystem.theme.DinizPreferences
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import app.diniz.core.designsystem.theme.DinizAudioFocus
import app.diniz.core.designsystem.theme.DinizThemeChoice
import app.diniz.core.designsystem.component.LocalWorkInfo
import app.diniz.core.designsystem.component.WorkInfoPresenter
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.feature.profile.WorkInfoPanel
import app.diniz.feature.profile.SessionGate
import app.diniz.navigation.RootScreen
import app.diniz.core.designsystem.component.LocalPeopleSearch
import app.diniz.core.designsystem.component.PeopleSearch
import app.diniz.core.domain.SearchCreators
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    /** Suggestions de comptes pour tous les champs « personne » (créditer, écrire à quelqu'un). */
    @Inject lateinit var searchCreators: SearchCreators
    @Inject lateinit var saveRepository: SaveRepository
    @Inject lateinit var relayRepository: app.diniz.core.domain.RelayRepository
    @Inject lateinit var giveAura: GiveAura
    @Inject lateinit var loadMyWorkAura: LoadMyWorkAura
    @Inject lateinit var echoRepository: EchoRepository
    @Inject lateinit var loadOpenDomains: LoadOpenDomains
    @Inject lateinit var loadCurrentAccount: LoadCurrentAccount
    @Inject lateinit var flushWorkViews: app.diniz.core.domain.FlushWorkViews
    /** Créer une publication : un seul centre pour tout le processus (AppModule), qui survit à l'écran recréé. */
    @Inject lateinit var publications: app.diniz.core.designsystem.studio.PublicationCenter
    @Inject lateinit var genesisRepository: app.diniz.core.domain.GenesisRepository
    @Inject lateinit var liveStreamsRepository: app.diniz.core.domain.LiveStreamsRepository
    @Inject lateinit var blockCreator: app.diniz.core.domain.BlockCreator

    /** Le temps passé hors de l'app dit où elle reprend (DinizResume) : les fenêtres et les onglets la regardent. */
    private val resumeClock = DinizResumeClock()

    /**
     * Un écran du téléphone ouvert pour en rapporter quelque chose (photos, appareil photo, fichiers) : on n'a pas quitté
     * l'app (sur l'iPhone, ces écrans ne la mettent pas en arrière-plan), le temps passé à choisir ne compte pas.
     */
    private var awayForResult = false

    /**
     * Le numéro de l'interface : il change quand l'app, tuée par Android en arrière-plan, revient après plus d'un quart
     * d'heure. Ce qu'elle avait retenu (onglet, pages, fenêtres ouvertes) ne se restaure alors pas : elle repart du début,
     * comme si elle était restée en vie et s'était refermée d'elle-même.
     */
    private var uiGeneration = 0

    /** Avant Android 13 : la langue choisie dans DINIZ (Android 13 et après s'en chargent eux-mêmes). */
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(DinizLanguage.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Le thème du lancement (le lion) a fait son office : l'app reprend le sien, celui de l'application.
        setTheme(android.R.style.Theme_Material_NoActionBar)
        super.onCreate(savedInstanceState)
        // Les textes tr("…") dans la langue de l'app ; si elle a changé en route (Réglages d'Android), l'app repart.
        if (!DinizLanguage.install(this)) return
        enableEdgeToEdge()
        // Rouverte par Android après l'avoir tuée en arrière-plan : on reprend le moment où l'app avait été quittée.
        val restoredLeftAt = savedInstanceState?.getLong(LEFT_AT_KEY, -1L)?.takeIf { it >= 0L }
        if (savedInstanceState != null && restoredLeftAt != null) {
            resumeClock.left(restoredLeftAt)
            uiGeneration = savedInstanceState.getInt(UI_GENERATION_KEY)
            if (DinizResumeLevel.after(SystemClock.elapsedRealtime() - restoredLeftAt) >= DinizResumeLevel.READING) uiGeneration += 1
        }
        // L'app passe en arrière-plan, puis revient ; tourner l'écran ne compte pas.
        lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_STOP -> {
                        if (!isChangingConfigurations && !awayForResult) resumeClock.left()
                        // Comme l'iPhone : les visionnages en attente partent, quel que soit l'onglet ouvert.
                        lifecycleScope.launch { runCatching { flushWorkViews() } }
                    }
                    Lifecycle.Event.ON_START -> {
                        awayForResult = false
                        resumeClock.returned()
                    }
                    // Un écran ouvert pour un résultat qui ne cachait pas l'app (une demande d'autorisation) : rien à excuser.
                    Lifecycle.Event.ON_RESUME -> awayForResult = false
                    else -> Unit
                }
            },
        )
        DinizPreferences.init(applicationContext)
        DinizAudioFocus.init(applicationContext)
        // Mes enregistrements (signet des œuvres, onglet Enregistrés), pour toute l'app.
        val saves = SaveCenter(saveRepository, lifecycleScope, AuraGiftSession(giveAura, loadMyWorkAura, lifecycleScope) { _, _ -> })
        // Mes relais (le bouton Relais des œuvres), pour toute l'app.
        val relays = app.diniz.core.designsystem.component.DinizRelayCenter(relayRepository, lifecycleScope)
        // L'infini partagé : continuer depuis la page d'une œuvre, et les fils des profils.
        val echo = EchoCenter(
            echoRepository, lifecycleScope, giveAura, loadMyWorkAura,
            loadDomains = { loadOpenDomains() },
            loadMyHandle = { loadCurrentAccount()?.handle },
        )
        // Créer une publication : brouillons gardés sur le serveur, envoi des originaux, publications en cours (la barre).
        // Le centre est celui du processus ; seuls ses rappels sont ceux de cet écran.
        // Une réponse de l'écho vient d'aboutir : mon don sur l'œuvre visée et l'écho se rechargent.
        val onReplied: (String, String) -> Unit = { parent, content -> echo.replied(parent, content) }
        val onPublished: () -> Unit = { app.diniz.core.designsystem.component.PublishedWorks.published() }
        publications.onReplied = onReplied
        publications.onPublished = onPublished
        // L'écran détruit ne doit pas rester tenu par le centre : ses rappels partent avec lui (sauf si un autre les a remplacés).
        lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_DESTROY) {
                    if (publications.onReplied === onReplied) publications.onReplied = null
                    if (publications.onPublished === onPublished) publications.onPublished = null
                }
            },
        )
        // Les stories (la Genèse) : la rangée de Messages, le liseré des photos de profil, le lecteur et l'appareil.
        val genesis = app.diniz.core.designsystem.genese.GenesisCenter(genesisRepository, lifecycleScope) { loadCurrentAccount()?.handle }
        // Les directs en cours (relus toutes les 8 s, une fois pour tous les écrans qui les montrent) : ne servent que
        // si `LocalLive` est fourni.
        val streams = app.diniz.core.designsystem.genese.StreamCenter(liveStreamsRepository, lifecycleScope)
        val accountSafety = app.diniz.core.designsystem.genese.DinizAccountSafety(
            blockAccount = { handle -> runCatching { blockCreator(handle) }.isSuccess },
            reportPanel = { handle, name, onDismiss -> app.diniz.feature.profile.AccountReportPanel(handle, name, onDismiss) },
        )
        setContent {
          key(uiGeneration) {
            // Son activé : la musique du téléphone s'arrête ; muet : elle continue.
            LaunchedEffect(DinizPreferences.muted) { DinizAudioFocus.apply(soundOn = !DinizPreferences.muted) }
            val dark = when (DinizPreferences.theme) {
                DinizThemeChoice.SYSTEM -> isSystemInDarkTheme()
                DinizThemeChoice.LIGHT -> false
                DinizThemeChoice.DARK -> true
            }
            val density = LocalDensity.current
            // Icônes de la barre d'état lisibles quand le thème choisi diffère de celui du téléphone.
            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            DinizTheme(darkTheme = dark) {
              CompositionLocalProvider(
                  // Taille de texte standard, la même pour tous (comme sur iOS).
                  LocalDensity provides Density(density.density, 1f),
              ) {
                // La fiche « i » des œuvres, la même dans tous les fils.
                CompositionLocalProvider(
                    LocalPeopleSearch provides PeopleSearch { searchCreators(it) },
                    LocalResumeClock provides resumeClock,
                    LocalSaves provides saves,
                    app.diniz.core.designsystem.component.LocalRelays provides relays,
                    LocalEcho provides echo,
                    app.diniz.core.designsystem.studio.LocalPublications provides publications,
                    app.diniz.core.designsystem.genese.LocalGenesis provides genesis,
                    app.diniz.core.designsystem.genese.LocalStreams provides streams,
                    // Le « ••• » d'une story des autres : signaler ou bloquer son auteur, comme depuis son profil.
                    app.diniz.core.designsystem.genese.LocalAccountSafety provides accountSafety,
                    // Les directs (lancer, regarder) : la version de dev seulement ; `null` en prod (src/release).
                    app.diniz.core.designsystem.component.LocalLive provides dinizLive(publications),
                    LocalWorkInfo provides WorkInfoPresenter { work, context, onDismiss -> WorkInfoPanel(work, context, onDismiss) }) {
                    Box(Modifier.fillMaxSize().dismissKeyboardOnSwipeDown()) {
                        SessionGate { onSignedOut ->
                            LaunchedEffect(Unit) { publications.start() }
                            // Mon identifiant et les arts : le signe ∞ « Continuer » de mes œuvres en dépend partout.
                            LaunchedEffect(Unit) { echo.load() }
                            LaunchedEffect(Unit) { relays.load() }
                            RootScreen(onSignedOut)
                        }
                        // La publication qui part : une barre discrète en haut, d'un onglet à l'autre.
                        app.diniz.core.designsystem.studio.PublicationBanner(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 4.dp))
                    }
                }
              }
            }
          }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        // Avant Android 9, ce moment précède l'arrière-plan : il en tient lieu.
        outState.putLong(LEFT_AT_KEY, resumeClock.leftAt ?: SystemClock.elapsedRealtime())
        outState.putInt(UI_GENERATION_KEY, uiGeneration)
    }

    @Deprecated("Remplacé par les ActivityResultContracts, qui passent encore par ici.")
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        awayForResult = true
        try {
            @Suppress("DEPRECATION")
            super.startActivityForResult(intent, requestCode, options)
        } catch (e: ActivityNotFoundException) {
            awayForResult = false
            throw e
        }
    }

    private companion object {
        const val LEFT_AT_KEY = "diniz.resume.leftAt"
        const val UI_GENERATION_KEY = "diniz.resume.uiGeneration"
    }
}

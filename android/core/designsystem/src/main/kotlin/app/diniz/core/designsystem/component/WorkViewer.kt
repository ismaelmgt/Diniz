package app.diniz.core.designsystem.component

import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.shape.RoundedCornerShape
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.domain.AuraGiftState
import app.diniz.core.domain.MyWorkAura
import app.diniz.core.domain.Work

/**
 * Œuvres en plein écran, comme dans le fil, à partir de celle touchée. Le bouton Aura ouvre le don (ou le vote) ;
 * [overlay] accueille le panneau de don par-dessus.
 */
@Composable
fun WorkViewer(
    works: List<Work>,
    startId: String?,
    gifts: AuraGiftState,
    onGive: (Work, Int) -> Unit,
    onUndo: () -> Unit,
    onProgress: (String, Double) -> Unit,
    onClose: () -> Unit,
    onShow: (String?) -> Unit = {},
    why: String? = null,
    onFull: (MyWorkAura) -> Unit = {},
    onRefreshMine: (String) -> Unit = {},
    /** Mon profil : sur mes œuvres sans fil, la carte « Continuer » en bas lance un fil dans Infinite. */
    continuesMine: Boolean = false,
    /** Toucher le nom d'un artiste ouvre son profil ; `null` : le nom ne réagit pas (on est déjà sur son profil). */
    onCreator: ((String) -> Unit)? = null,
    /** Le bouton « Suivre » d'une œuvre ; `null` : pas de bouton (jamais sur les miennes ni les anonymes). */
    follow: ((Work) -> FollowAction?)? = null,
) {
    val echo = app.diniz.core.designsystem.echo.LocalEcho.current
    var continuing by remember { mutableStateOf<Work?>(null) }
    // Continuer cette œuvre : la mienne, ouverte depuis mon profil, sans fil encore, hors battle.
    val canContinue: (Work) -> Boolean = { work ->
        continuesMine && echo?.myHandle != null && echo.myHandle == work.creatorHandle && !work.continued && work.battle == null
    }
    // Mon œuvre, ouverte depuis mon profil, qui a déjà son Infinite : la ligne « ∞ 2 suites › » sous l'aura y mène.
    val hasThread: (Work) -> Boolean = { work ->
        continuesMine && echo?.myHandle != null && echo.myHandle == work.creatorHandle && work.continued && work.battle == null
    }
    // Un Infinite ouvert : celui d'une de mes œuvres, ou la suite que je viens de publier.
    var thread by remember { mutableStateOf<String?>(null) }
    // Ma suite vient d'être publiée : son Infinite s'ouvre, sur elle.
    LaunchedEffect(echo, works) {
        echo?.publishedReplies?.collect { (parent, content) ->
            if (continuesMine && continuing == null && works.any { it.id == parent }) thread = content
        }
    }
    // Plus rien à montrer (tout supprimé) : la visionneuse se ferme seule.
    LaunchedEffect(works.isEmpty()) { if (works.isEmpty()) onClose() }
    if (works.isEmpty()) return
    val start = works.indexOfFirst { it.id == startId }.coerceAtLeast(0)
    // Un profil ouvert d'ici (qui a donné de l'aura, l'artiste d'une suite) : la visionneuse se referme d'abord, sinon la
    // page du compte s'ouvrirait dessous, cachée.
    val outerProfile = LocalOpenProfile.current
    val openProfile = remember(outerProfile, onClose) {
        ProfileOpener { handle, face ->
            onClose()
            outerProfile.open(handle, face)
        }
    }
    CompositionLocalProvider(LocalOpenProfile provides openProfile) {
        Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
            // Des œuvres en plein écran : refermées après un quart d'heure dehors.
            DinizLayerEffect(DinizLayer.READING, onClose)
            var current by remember { mutableStateOf(works.getOrNull(start)?.id) }
            // Glisser vers la droite ferme la page, comme un retour ; le geste retour du système marche aussi. Une œuvre
            // à un seul média se ferme depuis n'importe où ; un carrousel, depuis le bord gauche (sinon il le feuillette).
            Box(
                modifier = Modifier.fillMaxSize()
                    // Retour en vignette : la page rétrécit sous le doigt, coins arrondis, et s'efface au lâcher.
                    .shrinkToClose(
                        canStart = { point -> (works.firstOrNull { it.id == current }?.gallery?.size ?: 0) <= 1 || point.x < 40.dp },
                        onClose = onClose,
                    )
                    .background(Color.Black),
            ) {
                val pager = rememberPagerState(initialPage = start) { works.size }
                LaunchedEffect(pager, works) {
                    snapshotFlow { pager.currentPage }.collect {
                        current = works.getOrNull(it)?.id
                        onShow(current)
                        current?.let(onRefreshMine)
                    }
                }
                // Don repris depuis la fiche « i » : les crans se rechargent.
                LaunchedEffect(Unit) { WorkChanges.events.collect(onRefreshMine) }
                DisposableEffect(Unit) { onDispose { onShow(null) } }
                val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                VerticalPager(state = pager, key = { works[it].id }, modifier = Modifier.fillMaxSize()) { page ->
                    val work = works[page]
                    val withCard = canContinue(work)
                    val withLine = !withCard && hasThread(work)
                    // Mon œuvre, ouverte depuis mon profil : le texte monte au-dessus de la carte « Continuer » (sans fil) ou
                    // de la ligne de son Infinite, qu'il laisse juste sous l'aura ; la barre de lecture reste tout en bas.
                    val barInset = when {
                        withCard -> app.diniz.core.designsystem.echo.ECHO_WALLET_HEIGHT + PROGRESS_STRIP
                        withLine -> PROGRESS_STRIP + app.diniz.core.designsystem.echo.ECHO_THREAD_LINE_HEIGHT + DinizSpacing.sm - DinizSpacing.xxl
                        else -> 0.dp
                    }
                    androidx.compose.runtime.CompositionLocalProvider(
                        LocalPageBottomInset provides bottomInset,
                        LocalPageBarInset provides barInset,
                        LocalPageProgressInset provides if (withCard || withLine) 0.dp else null,
                    ) {
                        Box(Modifier.fillMaxSize()) {
                            WorkPage(
                                work = work,
                                isActive = current == work.id,
                                mine = gifts.given(work.id),
                                onProgress = { onProgress(work.id, it) },
                                onGive = { onGive(work, it) },
                                onFull = onFull,
                                why = why,
                                onCreator = onCreator?.takeIf { work.creatorHandle.isNotEmpty() }?.let { open -> { open(work.creatorHandle) } },
                                follow = if (work.creatorHandle.isEmpty() || work.creatorHandle == echo?.myHandle) null else follow?.invoke(work),
                            )
                            if (withCard) {
                                app.diniz.core.designsystem.echo.EchoWallet(
                                    app.diniz.core.domain.EchoWork(work = work, mother = null, replies = emptyList(), isSaved = false),
                                    onMother = {}, onAnswer = { continuing = work }, onReply = {},
                                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = bottomInset + PROGRESS_STRIP + 3.dp),
                                    canContinue = true,
                                )
                            } else if (withLine) {
                                app.diniz.core.designsystem.echo.EchoThreadLine(
                                    work.id, onOpen = { thread = work.id },
                                    modifier = Modifier.align(Alignment.BottomStart).padding(bottom = bottomInset + PROGRESS_STRIP),
                                )
                            }
                        }
                    }
                }
                AuraUndoBanner(
                    gifts,
                    onUndo,
                    Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(top = 64.dp),
                )
            }
        }
        continuing?.let { work ->
            if (echo != null) app.diniz.core.designsystem.echo.EchoReplyFlow(echo, work) { continuing = null }
        }
        thread?.let { app.diniz.core.designsystem.echo.EchoViewer(it) { thread = null } }
    }
}

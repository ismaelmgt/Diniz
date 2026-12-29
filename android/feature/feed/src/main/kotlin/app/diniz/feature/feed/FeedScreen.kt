package app.diniz.feature.feed

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import app.diniz.core.designsystem.component.LocalVideosSuspended
import app.diniz.core.designsystem.theme.DinizPreferences
import app.diniz.core.domain.MediaKind
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.asPaddingValues
import app.diniz.core.designsystem.component.DinizRefreshBox
import androidx.compose.foundation.layout.windowInsetsPadding
import app.diniz.core.domain.tr
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.diniz.core.designsystem.component.AuraUndoBanner
import app.diniz.core.designsystem.component.DinizReselectEffect
import app.diniz.core.designsystem.component.DinizResumeEffect
import app.diniz.core.designsystem.component.DinizResumeLevel
import app.diniz.core.designsystem.component.DinizTabName
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import app.diniz.core.designsystem.component.FollowAction
import app.diniz.core.designsystem.component.DinizEmptyState
import app.diniz.core.designsystem.component.DinizModeTabs
import app.diniz.core.designsystem.component.DinizLoadFailure
import app.diniz.core.designsystem.component.DinizLoading
import app.diniz.core.designsystem.component.WorkChanges
import app.diniz.core.designsystem.component.WorkPage
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.FeedMode
import app.diniz.core.domain.LoadState

@Composable
/** @param onMediaChange vrai quand une œuvre occupe l'écran (la barre d'état passe alors en clair). */
fun FeedScreen(viewModel: FeedViewModel = hiltViewModel(), onOpenCreator: (String) -> Unit = {}, onMediaChange: (Boolean) -> Unit = {}) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.onIntent(FeedIntent.Pause) }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { viewModel.onIntent(FeedIntent.Resume) }
    // L'app au premier plan : le défilement automatique s'arrête quand elle passe derrière.
    var foreground by remember { mutableStateOf(true) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { foreground = false }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { foreground = true }
    // Quitter Général pour un autre onglet : l'œuvre affichée compte son temps (comme l'iPhone).
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { viewModel.onIntent(FeedIntent.Leave) } }
    val giftState by viewModel.gifts.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.onIntent(FeedIntent.Load) }
    // Le lendemain, ou Général touché à nouveau : en haut du fil, rechargé (comme l'iPhone ; le défilement, plus bas).
    DinizResumeEffect(DinizResumeLevel.FRESH) { viewModel.onIntent(FeedIntent.BackToTop) }
    DinizReselectEffect(DinizTabName.GENERAL) { viewModel.onIntent(FeedIntent.BackToTop) }
    // Mon don sur l'œuvre affichée (les cinq crans), rechargé aussi après l'avoir repris depuis sa fiche « i ».
    LaunchedEffect(state.currentWorkId) { state.currentWorkId?.let(viewModel.gifts::refresh) }
    // Œuvre modifiée, supprimée ou écartée depuis son panneau (pas pour moi, artiste masqué ou revu) : le fil se
    // recharge, comme sur iPhone.
    LaunchedEffect(Unit) {
        WorkChanges.events.collect { id ->
            if (id.isNotEmpty()) viewModel.gifts.refresh(id)
            viewModel.onIntent(FeedIntent.Load)
        }
    }
    Box(modifier = Modifier.fillMaxSize().background(DinizTheme.colors.background)) {
        val onMedia = state.works.isNotEmpty()
        LaunchedEffect(onMedia) { onMediaChange(onMedia) }
        // Le fil passe sous la barre d'état : les œuvres la couvrent, les autres états commencent dessous.
        Column(if (onMedia) Modifier else Modifier.windowInsetsPadding(WindowInsets.statusBars)) {
            if (!onMedia) ModeBar(selected = state.mode, onMedia = false, onSelect = { viewModel.onIntent(FeedIntent.SelectMode(it)) })
            when {
                state.works.isEmpty() && state.loadState in listOf(LoadState.IDLE, LoadState.LOADING) -> DinizLoading()
                state.works.isEmpty() && state.loadState == LoadState.FAILED ->
                    DinizLoadFailure(tr("Impossible de charger le fil"), onRetry = { viewModel.onIntent(FeedIntent.Load) })
                state.works.isEmpty() -> when (state.mode) {
                    FeedMode.POUR_TOI -> DinizEmptyState(tr("Rien de nouveau à te proposer pour l'instant"), icon = Icons.Filled.AutoAwesome)
                    FeedMode.ABONNEMENTS -> DinizEmptyState(tr("Les œuvres des artistes que tu suis arriveront ici"), icon = Icons.Outlined.Group)
                    FeedMode.RECENT -> DinizEmptyState(tr("Aucune œuvre publiée pour l'instant"), icon = Icons.Outlined.PlayCircle)
                }
                else -> {
                    // De retour sur Général depuis un autre onglet : l'œuvre où l'on en était (comme l'iPhone).
                    val pager = rememberPagerState(initialPage = state.works.indexOfFirst { it.id == state.currentWorkId }.coerceAtLeast(0)) { state.works.size }
                    val scope = rememberCoroutineScope()
                    DinizResumeEffect(DinizResumeLevel.FRESH) { scope.launch { pager.scrollToPage(0) } }
                    DinizReselectEffect(DinizTabName.GENERAL) { scope.launch { pager.scrollToPage(0) } }
                    LaunchedEffect(pager, state.works) {
                        snapshotFlow { pager.currentPage }.collect { page ->
                            state.works.getOrNull(page)?.let { viewModel.onIntent(FeedIntent.Show(it.id)) }
                        }
                    }
                    // Défilement automatique (Paramètres › Lecture et données) : une photo (ou un texte) reste le temps
                    // choisi, une vidéo va jusqu'au bout, puis l'œuvre suivante. Toucher l'écran met en pause jusqu'à
                    // l'œuvre suivante ; rien ne bouge quand le fil est caché (profil visité, panneau) ou l'app derrière.
                    val latest by rememberUpdatedState(state)
                    val suspended = LocalVideosSuspended.current
                    var autoPaused by remember { mutableStateOf(false) }
                    // La vidéo dont la fin a déjà fait passer à la suivante (une vidéo qui reboucle ne compte qu'une fois).
                    var advancedFrom by remember { mutableStateOf<String?>(null) }
                    val autoScrolling = DinizPreferences.autoScroll && !autoPaused && !suspended && foreground
                    val advance: (String) -> Unit = { workId ->
                        val works = latest.works
                        val index = works.indexOfFirst { it.id == workId }
                        if (workId == latest.currentWorkId && index >= 0 && index + 1 < works.size) {
                            scope.launch { pager.animateScrollToPage(index + 1) }
                        }
                    }
                    LaunchedEffect(state.currentWorkId) { autoPaused = false }
                    LaunchedEffect(state.currentWorkId, autoScrolling) {
                        val work = latest.works.firstOrNull { it.id == latest.currentWorkId } ?: return@LaunchedEffect
                        if (!autoScrolling || work.media.kind == MediaKind.VIDEO) return@LaunchedEffect
                        delay(DinizPreferences.autoScrollPhotoSeconds * 1_000L * work.gallery.size.coerceIn(1, 3))
                        advance(work.id)
                    }
                    DinizRefreshBox(
                        refreshing = state.loadState == LoadState.LOADING,
                        onRefresh = { viewModel.onIntent(FeedIntent.Load) },
                        indicatorTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 52.dp,
                        light = true,
                    ) {
                        VerticalPager(
                            state = pager, key = { state.works[it].id },
                            modifier = Modifier.fillMaxSize().autoScrollPause(DinizPreferences.autoScroll) { autoPaused = !autoPaused },
                        ) { page ->
                            val work = state.works[page]
                            WorkPage(
                                work = work,
                                isActive = state.currentWorkId == work.id,
                                mine = giftState.given(work.id),
                                onProgress = { ratio ->
                                    viewModel.onIntent(FeedIntent.Progress(work.id, ratio))
                                    // Une vidéo arrivée au bout : la suivante, une seule fois.
                                    if (autoScrolling && work.media.kind == MediaKind.VIDEO && ratio >= 0.985 &&
                                        advancedFrom != work.id && work.id == latest.currentWorkId
                                    ) {
                                        advancedFrom = work.id
                                        advance(work.id)
                                    }
                                },
                                onGive = { viewModel.gifts.stage(work, it, state.watched[work.id] ?: 0.0) },
                                onFull = viewModel.gifts::remindFull,
                                why = work.feedWhy ?: defaultWhy(state.mode),
                                onCreator = if (work.creatorHandle.isEmpty()) null else ({ onOpenCreator(work.creatorHandle) }),
                                follow = if (work.creatorHandle.isEmpty() || work.creatorHandle == state.myHandle) {
                                    null
                                } else {
                                    FollowAction(work.isFollowing, { viewModel.onIntent(FeedIntent.ToggleFollow(work.id)) }, work.isRequested)
                                },
                            )
                        }
                    }
                }
            }
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars),
        ) {
            if (onMedia) {
                ModeBar(selected = state.mode, onMedia = true, onSelect = { viewModel.onIntent(FeedIntent.SelectMode(it)) })
            }
            AuraUndoBanner(giftState, onUndo = viewModel.gifts::undo)
        }
    }
}

/** Les trois fils. */
@Composable
private fun ModeBar(selected: FeedMode, onMedia: Boolean, onSelect: (FeedMode) -> Unit) {
    Box(Modifier.fillMaxWidth()) {
        DinizModeTabs(selected = selected, onMedia = onMedia, onSelect = onSelect)
    }
}

/**
 * Un toucher sur le fil, vu sans être pris : l'œuvre garde ses propres touchers (pause d'une vidéo, carrousel), le
 * défilement automatique bascule entre pause et reprise. Un glissé ne compte pas.
 */
private fun Modifier.autoScrollPause(enabled: Boolean, onTap: () -> Unit): Modifier = if (!enabled) {
    this
} else {
    pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var moved = false
            var released = false
            withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                while (true) {
                    val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                    if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) moved = true
                    if (!change.pressed) {
                        released = true
                        break
                    }
                }
            }
            if (released && !moved) onTap()
        }
    }
}

/** Le « Pourquoi » quand le serveur n'en a pas donné (il en donne un pour chaque œuvre des fils). */
private fun defaultWhy(mode: FeedMode) = when (mode) {
    FeedMode.POUR_TOI -> tr("Fil Pour toi : les œuvres auxquelles tu donnerais de l'aura, en + comme en −.")
    FeedMode.ABONNEMENTS -> tr("Fil Abonnements : les artistes que tu suis.")
    FeedMode.RECENT -> tr("Fil Récent : les plus récentes d'abord, le même ordre pour tout le monde.")
}

package app.diniz.feature.echo

import app.diniz.core.designsystem.component.DinizRefreshBox
import androidx.activity.compose.BackHandler
import app.diniz.core.domain.tr
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.outlined.AllInclusive
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.diniz.core.designsystem.component.AuraUndoBanner
import app.diniz.core.designsystem.component.DinizEmptyState
import app.diniz.core.designsystem.component.DinizLoadFailure
import app.diniz.core.designsystem.component.DinizLoading
import app.diniz.core.designsystem.component.DinizModeTabs
import app.diniz.core.designsystem.component.LocalPageBarInset
import app.diniz.core.designsystem.component.shrinkToClose
import app.diniz.core.designsystem.echo.EchoChainState
import app.diniz.core.designsystem.echo.EchoChainView
import app.diniz.core.designsystem.echo.EchoFanPileView
import app.diniz.core.designsystem.echo.LocalEcho
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.EchoWork
import app.diniz.core.domain.FeedMode
import app.diniz.core.domain.LoadState

/**
 * Infinite : des œuvres qui se continuent d'un art à l'autre. On entre par la galerie des piles (Pour toi, Abonnements,
 * Récent, comme Général) ; une pile ouvre les œuvres de départ du fil choisi en plein écran, qui défilent de bas en
 * haut ; en bas de chacune, son portefeuille (ses suites) ; toucher une suite y entre, toucher le départ y revient ;
 * ‹, le retour ou un glissé vers la droite ramènent à la galerie.
 */
@Composable
fun EchoScreen(viewModel: EchoViewModel = hiltViewModel()) {
    val center = LocalEcho.current ?: return
    val state by viewModel.state.collectAsStateWithLifecycle()
    val barInset = LocalPageBarInset.current
    LaunchedEffect(Unit) { center.load() }
    // Une réponse vient d'être publiée (ici ou depuis la page d'une œuvre) : l'écho se recharge.
    LaunchedEffect(center.changes) { viewModel.onIntent(EchoIntent.Load) }
    Box(Modifier.fillMaxSize().background(DinizTheme.colors.background)) {
        Gallery(
            state,
            center.myHandle,
            barInset,
            onMode = { viewModel.onIntent(EchoIntent.SelectMode(it)) },
            onOpen = { viewModel.onIntent(EchoIntent.Open(it)) },
            onRetry = { viewModel.onIntent(EchoIntent.Load) },
        )
        AnimatedVisibility(
            visible = state.openedId != null,
            enter = fadeIn() + scaleIn(initialScale = 0.96f),
            exit = fadeOut() + scaleOut(targetScale = 0.96f),
        ) {
            Mothers(state, state.visibleMothers(center.myHandle), barInset, viewModel.chains, viewModel.viewModelScope, onClose = { viewModel.onIntent(EchoIntent.Close) })
        }
    }
}

/**
 * La galerie, sous la barre d'état et au-dessus des onglets : en tête, les trois fils de Général ; dessous, les piles
 * du fil choisi, trois par ligne.
 */
@Composable
private fun Gallery(
    state: EchoState,
    myHandle: String?,
    barInset: androidx.compose.ui.unit.Dp,
    onMode: (FeedMode) -> Unit,
    onOpen: (String) -> Unit,
    onRetry: () -> Unit,
) {
    val visible = state.visible(myHandle)
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).padding(bottom = barInset)) {
        DinizModeTabs(selected = state.mode, onSelect = onMode)
        when {
            visible.isNotEmpty() -> DinizRefreshBox(refreshing = state.loadState == LoadState.LOADING, onRefresh = onRetry) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(start = DinizSpacing.lg, end = DinizSpacing.lg, top = DinizSpacing.md, bottom = DinizSpacing.xl),
                    horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md),
                    verticalArrangement = Arrangement.spacedBy(DinizSpacing.xl),
                ) {
                    items(visible, key = { it.id }) { item ->
                        EchoFanPileView(item, Modifier.clickable(role = Role.Button, onClickLabel = tr("Ouvre le fil dans Infinite")) { onOpen(item.id) })
                    }
                }
            }
            state.gallery.isEmpty() && state.loadState in listOf(LoadState.IDLE, LoadState.LOADING) -> DinizLoading()
            state.gallery.isEmpty() && state.loadState == LoadState.FAILED -> DinizLoadFailure(tr("Impossible de charger Infinite"), onRetry = onRetry)
            else -> DinizEmptyState(
                if (state.mode == FeedMode.ABONNEMENTS) {
                    tr("Les artistes que tu suis n'ont pas encore de fil.")
                } else {
                    tr("Aucun fil pour l'instant. Ouvre une de tes œuvres depuis ton profil et touche Continuer : ton fil arrivera ici.")
                },
                icon = Icons.Outlined.AllInclusive,
            )
        }
    }
}

/** Les mères en plein écran, de bas en haut, à partir de la pile touchée. */
@Composable
private fun Mothers(
    state: EchoState,
    mothers: List<EchoWork>,
    barInset: androidx.compose.ui.unit.Dp,
    chains: MutableMap<String, EchoChainState>,
    chainScope: kotlinx.coroutines.CoroutineScope,
    onClose: () -> Unit,
) {
    val center = LocalEcho.current ?: return
    val giftState by center.gifts.state.collectAsState()
    val start = mothers.indexOfFirst { it.id == state.openedId }.coerceAtLeast(0)
    val pager = rememberPagerState(initialPage = start) { mothers.size }
    // Toujours la pile touchée : l'écran plein peut encore être là (animation de fermeture) quand on en touche une autre.
    LaunchedEffect(state.openedId, mothers.size) {
        val target = mothers.indexOfFirst { it.id == state.openedId }
        if (target >= 0 && pager.currentPage != target) pager.scrollToPage(target)
    }
    // Chaque mère garde sa chaîne (dans le ViewModel) : on peut entrer dans une suite, changer de mère, puis revenir.
    BackHandler(onBack = onClose)
    // Comme une œuvre ouverte depuis un profil : un glissé vers la droite ramène à la galerie, qui réapparaît derrière.
    // Dans un fil, le bord gauche remonte d'abord à l'œuvre d'avant ; au départ, le glissé ferme (depuis le bord gauche
    // quand l'œuvre a plusieurs images : ailleurs, il les feuillette).
    val closes = { point: androidx.compose.ui.unit.DpOffset -> chains[mothers.getOrNull(pager.currentPage)?.id]?.closes(point.x) ?: true }
    val scope = rememberCoroutineScope()
    Box(Modifier.fillMaxSize().shrinkToClose(canStart = closes, onClose = onClose).background(Color.Black)) {
        VerticalPager(state = pager, key = { mothers[it].id }, modifier = Modifier.fillMaxSize()) { page ->
            val mother = mothers[page]
            val chain = chains.getOrPut(mother.id) { EchoChainState(mother, center, chainScope) }
            EchoChainView(
                chain, isActive = pager.currentPage == page, barInset = barInset,
                // Défilement automatique, au bout du fil : le fil suivant, dans l'ordre de l'onglet.
                onChainEnd = {
                    if (pager.currentPage == page && page + 1 < mothers.size) scope.launch { pager.animateScrollToPage(page + 1) }
                },
            )
        }
        Column(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars), horizontalAlignment = Alignment.Start) {
            Box(
                Modifier.padding(DinizSpacing.sm).size(44.dp)
                    .clickable(role = Role.Button, onClickLabel = tr("Revenir à la galerie"), onClick = onClose)
                    .semantics { contentDescription = tr("Revenir à la galerie") },
                contentAlignment = Alignment.Center,
            ) {
                // Le chevron seul, semi-gras, détaché de l'œuvre par une ombre douce (comme l'iPhone).
                val chevron = rememberVectorPainter(Icons.AutoMirrored.Filled.KeyboardArrowLeft)
                Image(chevron, null, colorFilter = ColorFilter.tint(Color.Black.copy(alpha = 0.5f)), modifier = Modifier.size(34.dp).blur(4.dp))
                Image(chevron, null, colorFilter = ColorFilter.tint(Color.White), modifier = Modifier.size(34.dp))
            }
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { AuraUndoBanner(giftState, onUndo = center.gifts::undo) }
        }
    }
}

package app.diniz.feature.battles

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.filled.Check
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.diniz.core.designsystem.component.AuraUndoBanner
import app.diniz.core.designsystem.label.label
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizGradient
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.domain.ArtDomain
import app.diniz.core.domain.AuraGiftState
import app.diniz.core.domain.Battle
import app.diniz.core.domain.LoadState
import app.diniz.core.domain.tr
import kotlinx.coroutines.delay

/**
 * L'arène, en flash : les duels que DINIZ a montés, en plein écran, sans fin. On touche une œuvre pour la voir en grand
 * et lui donner son aura ; l'écran se partage selon la tendance du public, puis le duel suivant monte tout seul (un glissé
 * le fait venir plus tôt). En haut : le salon et le compteur ⚡ ; tous les dix duels, un petit bilan passe (comme l'iPhone).
 *
 * [isExpanded] : une œuvre est ouverte en grand, rien ne se pose par-dessus (la barre d'onglets laisse la place).
 */
@Composable
internal fun ArenaView(state: BattlesState, viewModel: BattlesViewModel, isExpanded: Boolean, onExpand: (Boolean) -> Unit) {
    val arena = state.arena
    val pager = rememberPagerState { arena.size }
    val current = arena.getOrNull(pager.currentPage)
    val latestExpanded by rememberUpdatedState(isExpanded)
    LaunchedEffect(Unit) { viewModel.onIntent(BattlesIntent.LoadArena) }
    // Toujours un duel à l'écran : à deux duels de la fin, l'arène se recharge.
    LaunchedEffect(current?.id) {
        viewModel.prepareVotes(current?.id)
        val index = arena.indexOfFirst { it.id == current?.id }
        if (index >= 0 && index >= arena.size - 2) viewModel.refillArena()
    }
    // Au bout de l'arène : DINIZ prépare d'autres duels à mon rythme ; on redemande chaque minute tant que j'y suis.
    val atEnd = current != null && arena.lastOrNull()?.id == current.id
    LaunchedEffect(atEnd) {
        if (!atEnd) return@LaunchedEffect
        while (true) {
            delay(60_000)
            viewModel.refillArena()
        }
    }
    // Le flash : le duel que je viens de juger montre sa tendance un instant, puis le suivant monte. On vote depuis
    // l'œuvre ouverte en grand ; le flash attend qu'on revienne voir l'écran se partager.
    val gifts by viewModel.gifts.state.collectAsStateWithLifecycle()
    // Un de mes votes est encore en route : la tendance n'est pas à jour, on ne passe pas au suivant.
    val waiting = current != null && gifts.isWaiting(current.entries.map { it.work.id })
    LaunchedEffect(current?.id, current?.entries?.map { it.livePercent }, isExpanded, waiting) {
        val battle = current ?: return@LaunchedEffect
        if (isExpanded || waiting || !viewModel.judgedInFlash(battle) || battle.entries.none { it.livePercent > 0 }) return@LaunchedEffect
        delay(2_200)
        val now = viewModel.state.value.arena
        val index = now.indexOfFirst { it.id == battle.id }
        if (latestExpanded || index < 0 || now.getOrNull(pager.currentPage)?.id != battle.id) return@LaunchedEffect
        // Le suivant que je n'ai pas encore jugé ; sinon le suivant tout court.
        val rest = now.drop(index + 1)
        val next = rest.firstOrNull { !viewModel.hasJudged(it) } ?: rest.firstOrNull()
        if (next == null) {
            viewModel.refillArena()
            return@LaunchedEffect
        }
        pager.animateScrollToPage(now.indexOf(next), animationSpec = tween(450, easing = EaseInOut))
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (arena.isEmpty()) {
            ArenaEmpty(state, viewModel::onIntent)
        } else {
            // Un duel par page, glissé vers le haut pour le suivant. Seul le duel à l'écran joue ses œuvres ; les autres
            // montrent leurs couvertures, le temps du glissé.
            VerticalPager(
                state = pager,
                key = { arena[it].id },
                userScrollEnabled = !isExpanded,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                val battle = arena[page]
                if (battle.id == current?.id) ArenaPage(state, viewModel, battle, onExpand) else ArenaStill(battle)
            }
        }
        AnimatedVisibility(!isExpanded, enter = fadeIn(tween(200)), exit = fadeOut(tween(200))) {
            ArenaHeader(state, gifts, viewModel::onIntent)
        }
    }
}

/** Un duel de l'arène : les deux œuvres, sans rien par-dessus ; après mon choix, l'écran se partage selon la tendance. */
@Composable
private fun ArenaPage(state: BattlesState, viewModel: BattlesViewModel, battle: Battle, onExpand: (Boolean) -> Unit) {
    // Mon choix suit mes dons : relu à chaque don.
    val gifts by viewModel.gifts.state.collectAsStateWithLifecycle()
    // La tendance, une fois mon aura donnée (le serveur ne la montre qu'à qui a jugé).
    val split = remember(battle, gifts) {
        val entries = battle.entries.take(2)
        if (entries.size != 2 || entries.none { it.livePercent > 0 }) {
            null
        } else {
            val total = entries[0].livePercent + entries[1].livePercent
            ArenaSplit(if (total > 0) entries[0].livePercent * 100 / total else 50.0, viewModel.myChoice(battle))
        }
    }
    DuelVoteView(state, battle, viewModel, showsHeading = false, onExpand = onExpand, tendency = split)
}

/** Un duel qui n'est pas à l'écran : ses deux couvertures, sans lecture. */
@Composable
private fun ArenaStill(battle: Battle) {
    Column(
        Modifier.fillMaxSize().background(Color.Black).clearAndSetSemantics {},
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        battle.entries.take(2).forEach { EntryCover(it.work, Modifier.fillMaxWidth().weight(1f)) }
    }
}

/** L'arène vide : la roue pendant le chargement, sinon ce qui se passe (et « Voir tous les salons » si un salon est choisi). */
@Composable
private fun ArenaEmpty(state: BattlesState, onIntent: (BattlesIntent) -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = DinizSpacing.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(DinizSpacing.md, Alignment.CenterVertically),
    ) {
        if (state.arenaLoadState == LoadState.LOADING) {
            ArenaWheel()
        } else {
            Image(
                rememberVectorPainter(Icons.Outlined.ViewAgenda), null,
                colorFilter = ColorFilter.tint(Color.White.copy(alpha = 0.7f)), modifier = Modifier.size(30.dp),
            )
            BasicText(
                if (state.arenaLoadState == LoadState.FAILED) tr("L'arène ne répond pas. Réessaie dans un instant.")
                else tr("Aucun duel au vote ici pour l'instant. Diniz en monte de nouveaux chaque heure."),
                style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = Color.White.copy(alpha = 0.8f), textAlign = TextAlign.Center),
            )
            if (state.arenaDomain != null) {
                BasicText(
                    tr("Voir tous les domaines"),
                    style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = Color.White),
                    modifier = Modifier.heightIn(min = 44.dp)
                        .clickable(role = Role.Button) { onIntent(BattlesIntent.SelectArenaDomain(null)) }
                        .padding(horizontal = DinizSpacing.md, vertical = 12.dp),
                )
            }
        }
    }
}

/** En haut de l'arène : son nom, le salon et le compteur ⚡ du flash ; tous les dix duels, le bilan passe dessous. */
@Composable
private fun ArenaHeader(state: BattlesState, gifts: AuraGiftState, onIntent: (BattlesIntent) -> Unit) {
    var choosingSalon by remember { mutableStateOf(false) }
    val chip = Modifier.heightIn(min = 36.dp).background(Color.Black.copy(alpha = 0.45f), CircleShape)
    Column(
        Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = DinizSpacing.lg).padding(top = DinizSpacing.xs),
        verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DinizSpacing.sm)) {
            BasicText(
                tr("Arène"),
                style = DinizTextStyles.ui(26.sp, FontWeight.Bold).copy(color = Color.White, letterSpacing = (-0.5).sp),
                modifier = Modifier.semantics { heading() },
            )
            Spacer(Modifier.weight(1f))
            // Le salon de l'arène : un toucher ouvre son menu, juste dessous.
            Box {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = chip
                        .clickable(role = Role.Button, onClickLabel = tr("Domaine de l'arène")) { choosingSalon = true }
                        .padding(horizontal = DinizSpacing.md),
                ) {
                    BasicText(
                        state.arenaDomain?.label ?: tr("Tous les domaines"), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = Color.White),
                    )
                    Icon(Icons.Filled.KeyboardArrowDown, 16)
                }
                if (choosingSalon) {
                    SalonMenu(
                        current = state.arenaDomain,
                        onSelect = { domain ->
                            choosingSalon = false
                            onIntent(BattlesIntent.SelectArenaDomain(domain))
                        },
                        onDismiss = { choosingSalon = false },
                    )
                }
            }
            if (state.flash.judged > 0) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = chip.padding(horizontal = DinizSpacing.md)
                        .clearAndSetSemantics { contentDescription = tr("%1\$s duels jugés", state.flash.judged) },
                ) {
                    Icon(Icons.Filled.Bolt, 16)
                    BasicText("${state.flash.judged}", style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.Bold).copy(color = Color.White))
                }
            }
        }
        AnimatedVisibility(
            state.flash.recap != null,
            enter = slideInVertically(spring(dampingRatio = 1f, stiffness = 247f)) { -it } + fadeIn(),
            exit = slideOutVertically(tween(300)) { -it } + fadeOut(tween(300)),
        ) {
            val withPublic = state.flash.recap ?: 0
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.heightIn(min = 36.dp).background(Brush.horizontalGradient(DinizGradient.aubeTexte), CircleShape)
                    .padding(horizontal = DinizSpacing.md),
            ) {
                Icon(Icons.Filled.Bolt, 16)
                BasicText(
                    tr("%1\$s duels · %2\$s dans le sens du public", Flash.RECAP_EVERY, withPublic),
                    style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = Color.White),
                )
            }
        }
        // Le vote part en revenant aux deux œuvres : s'il échoue, c'est ici qu'il faut le dire.
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { AuraUndoBanner(gifts, onUndo = {}, onlyMessages = true) }
    }
    // Le bilan reste trois secondes, puis s'en va.
    LaunchedEffect(state.flash.recap) {
        if (state.flash.recap == null) return@LaunchedEffect
        delay(3_000)
        onIntent(BattlesIntent.RecapShown)
    }
}

/**
 * Le menu des salons, ancré sous « Tous les salons ▾ » comme sur l'iPhone : sans titre, « Tous les salons » puis chaque
 * domaine, la coche sur le salon courant. Dessiné par l'app ; un toucher à côté le referme.
 */
@Composable
private fun SalonMenu(current: ArtDomain?, onSelect: (ArtDomain?) -> Unit, onDismiss: () -> Unit) {
    val gap = with(LocalDensity.current) { DinizSpacing.xs.roundToPx() }
    val position = remember(gap) {
        object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
                // Aligné sur le bord de la pastille qui touche celui de l'écran, et gardé dans la fenêtre.
                val x = if (layoutDirection == LayoutDirection.Ltr) anchorBounds.right - popupContentSize.width else anchorBounds.left
                return IntOffset(
                    x.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0)),
                    anchorBounds.bottom + gap,
                )
            }
        }
    }
    Popup(popupPositionProvider = position, onDismissRequest = onDismiss, properties = PopupProperties(focusable = true)) {
        val shape = RoundedCornerShape(14.dp)
        Column(
            Modifier.width(250.dp).heightIn(max = 460.dp).background(Color(0xFF1C1C1F), shape)
                .border(0.5.dp, Color.White.copy(alpha = 0.12f), shape).clip(shape)
                .verticalScroll(rememberScrollState()).padding(vertical = 4.dp),
        ) {
            (listOf<ArtDomain?>(null) + ArtDomain.entries).forEach { domain ->
                val chosen = domain == current
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(DinizSpacing.sm),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)
                        .selectable(selected = chosen, role = Role.Button) { onSelect(domain) }
                        .padding(horizontal = DinizSpacing.md, vertical = 10.dp),
                ) {
                    // La coche devant le salon courant, comme le menu de l'iPhone ; la place est gardée sur les autres.
                    Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
                        if (chosen) Icon(Icons.Filled.Check, 16)
                    }
                    BasicText(
                        domain?.label ?: tr("Tous les domaines"), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = Color.White),
                    )
                }
            }
        }
    }
}

/** La roue du chargement, blanche sur le noir de l'arène (celle du rafraîchissement). */
@Composable
private fun ArenaWheel() {
    val turn by rememberInfiniteTransition(label = "roue").animateFloat(
        initialValue = 0f, targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart), label = "tour",
    )
    Canvas(Modifier.size(24.dp).graphicsLayer { rotationZ = turn }.semantics { contentDescription = tr("Chargement…") }) {
        drawArc(Color.White, startAngle = -90f, sweepAngle = 280f, useCenter = false, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round))
    }
}

@Composable
private fun Icon(vector: ImageVector, size: Int) {
    Image(rememberVectorPainter(vector), null, colorFilter = ColorFilter.tint(Color.White), modifier = Modifier.size(size.dp))
}

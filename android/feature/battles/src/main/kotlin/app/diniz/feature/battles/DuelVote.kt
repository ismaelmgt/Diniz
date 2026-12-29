package app.diniz.feature.battles

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.diniz.core.designsystem.component.AuraSparkle
import app.diniz.core.designsystem.component.AuraUndoBanner
import app.diniz.core.designsystem.component.LocalWorkPageTap
import app.diniz.core.designsystem.component.WorkPage
import app.diniz.core.designsystem.component.remainingLabel
import app.diniz.core.designsystem.i18n.DinizFixedLayout
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizGradient
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.AuraGiftState
import app.diniz.core.domain.Battle
import app.diniz.core.domain.BattleEntry
import app.diniz.core.domain.BattleRole
import app.diniz.core.domain.MediaKind
import app.diniz.core.domain.MyWorkAura
import app.diniz.core.domain.tr
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * Le vote : les deux œuvres, sans nom, l'une au-dessus de l'autre, rien que les images. Un toucher ouvre une œuvre en
 * grand (sa lecture, sa barre, son aura), un autre revient aux deux. Le public a 5 points d'aura à partager entre les
 * deux œuvres, donnés depuis l'œuvre en grand ; les joueurs regardent, sans voter (comme l'iPhone).
 *
 * [showsHeading] : l'arène pose son propre bandeau par-dessus, celui du duel s'efface. [onExpand] : une œuvre s'ouvre en
 * grand (vrai) ou revient aux deux moitiés (faux). [tendency] : dans l'arène, une fois mon aura donnée, la part de
 * l'écran de chaque œuvre suit la tendance, avec son pourcentage dessus ; `null` : deux moitiés égales.
 */
@Composable
internal fun DuelVoteView(
    state: BattlesState,
    battle: Battle,
    viewModel: BattlesViewModel,
    showsHeading: Boolean = true,
    onExpand: ((Boolean) -> Unit)? = null,
    tendency: ArenaSplit? = null,
) {
    val giftState by viewModel.gifts.state.collectAsStateWithLifecycle()
    val entries = battle.entries.take(2)
    val ids = entries.map { it.work.id }
    val isPlayer = battle.myRole == BattleRole.PARTICIPANT
    var expanded by remember(battle.id) { mutableStateOf<String?>(null) }
    // L'œuvre ouverte part de sa moitié et prend tout l'écran, puis s'y replie (le ressort de l'iPhone).
    var shown by remember(battle.id) { mutableStateOf<String?>(null) }
    val growth = remember(battle.id) { Animatable(0f) }
    val scope = rememberCoroutineScope()
    // Mon don sur cette œuvre, plafonné par ce que l'autre m'a laissé des 5 points. Les joueurs ne votent pas.
    fun aura(entry: BattleEntry): MyWorkAura? =
        if (isPlayer) MyWorkAura(0, 0, isOwn = true) else giftState.given(entry.work.id, ids)
    fun open(id: String) {
        expanded = id
        shown = id
        onExpand?.invoke(true)
        viewModel.onIntent(BattlesIntent.Shown(id))
        scope.launch { growth.animateTo(1f, spring(dampingRatio = 0.9f, stiffness = 224f)) }
    }
    fun close() {
        expanded = null
        onExpand?.invoke(false)
        viewModel.onIntent(BattlesIntent.Shown(null))
        viewModel.settleVotes(ids)
        scope.launch {
            growth.animateTo(0f, spring(dampingRatio = 1f, stiffness = 305f))
            if (expanded == null) shown = null
        }
    }
    // Une photo seule se voit entière ici : elle compte comme regardée (une vidéo, un carrousel se regardent en grand).
    LaunchedEffect(battle.id) {
        entries.filter { it.work.media.kind == MediaKind.IMAGE && it.work.gallery.size <= 1 }
            .forEach { viewModel.onIntent(BattlesIntent.Progress(it.work.id, 1.0)) }
    }
    // La part de A : la moitié, ou la tendance (bornée, pour que l'autre œuvre reste toujours visible).
    val targetShare = if (entries.size > 1) (tendency?.shownShareA ?: 0.5).toFloat() else 1f
    val shareA by animateFloatAsState(targetShare, spring(dampingRatio = 0.82f, stiffness = 48.7f), label = "partage")
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val height = maxHeight
        val room = height - 4.dp
        val heights = if (entries.size > 1) listOf(room * shareA, room * (1f - shareA)) else listOf(height)
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            entries.forEachIndexed { index, entry ->
                DinizFixedLayout {
                    VoteHalf(
                        entry, isFirst = index == 0, onOpen = { open(entry.work.id) },
                        percent = tendency?.let { if (index == 0) it.percentA else 100 - it.percentA },
                        isMine = tendency?.mine == entry.work.id,
                        modifier = Modifier.height(heights[index]),
                    )
                }
            }
        }
        // Le × se tient sur la ligne entre les deux œuvres, où qu'elle glisse.
        if (entries.size > 1) VersusMark(60.dp, Modifier.align(Alignment.TopCenter).offset(y = heights[0] + 2.dp - 30.dp))
        // En haut le bandeau et « Laquelle ? », rien d'autre sur les images.
        if (expanded == null && showsHeading) {
            VoteHeading(state, giftState, battle, isPlayer, Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 52.dp))
        }
        // La page de chaque œuvre, montée dès l'arrivée : en attente tant qu'elle est cachée (ni lecture ni son, ni
        // toucher, hors de l'accessibilité), elle reprend là où on l'a laissée. Ouverte, elle part de sa moitié et prend
        // sa lecture, sa barre, son aura ; un toucher (ou le retour) revient aux deux.
        BackHandler(enabled = expanded != null) { close() }
        entries.forEachIndexed { index, entry ->
            key(entry.work.id) {
                val isShown = entry.work.id == shown
                val first = index == 0
                val startHeight = heights[index.coerceAtMost(heights.size - 1)]
                CompositionLocalProvider(LocalWorkPageTap provides { close() }) {
                    WorkPage(
                        work = entry.work,
                        isActive = true,
                        mine = aura(entry),
                        onProgress = { viewModel.onIntent(BattlesIntent.Progress(entry.work.id, it)) },
                        onGive = { points -> viewModel.gifts.vote(entry.work, points, ids, state.watched[entry.work.id] ?: 0.0) },
                        onFull = viewModel.gifts::remindFull,
                        why = tr("Participation à une battle : anonyme jusqu'à la clôture, dans un ordre différent pour chaque personne."),
                        isHeld = expanded != entry.work.id,
                        // Cachée : posée hors de l'écran, elle ne prend aucun toucher ; ouverte, une photo n'écoute pas le
                        // toucher : ici il ramène aux deux (les boutons de la page le gardent).
                        modifier = Modifier.fillMaxSize()
                            .offset { IntOffset(if (isShown) 0 else OFFSTAGE, 0) }
                            .then(if (isShown) Modifier else Modifier.clearAndSetSemantics {})
                            .graphicsLayer {
                                if (!isShown) {
                                    alpha = 0f
                                    return@graphicsLayer
                                }
                                // Fenêtre sur la page : d'abord sa part de l'écran (en haut pour A, en bas pour B), puis tout.
                                val start = startHeight.toPx()
                                val visible = start + (size.height - start) * growth.value
                                clip = true
                                shape = GenericShape { box, _ ->
                                    if (first) addRect(Rect(0f, 0f, box.width, visible))
                                    else addRect(Rect(0f, box.height - visible, box.width, box.height))
                                }
                                alpha = (growth.value * 4f).coerceAtMost(1f)
                            }
                            .pointerInput(entry.work.id) { detectTapGestures { close() } },
                    )
                }
            }
        }
        // Ouverte en grand : le bandeau d'annulation de l'aura, sous la barre d'état.
        AnimatedVisibility(expanded != null, Modifier.align(Alignment.TopCenter), enter = fadeIn(), exit = fadeOut()) {
            AuraUndoBanner(giftState, onUndo = viewModel.gifts::undo, modifier = Modifier.statusBarsPadding().padding(top = DinizSpacing.sm))
        }
    }
}

/** « DUEL À LA UNE · LA NUIT · 9 H », puis « Laquelle ? » (ou « Le vote est ouvert » pour un joueur). */
@Composable
private fun VoteHeading(state: BattlesState, gifts: AuraGiftState, battle: Battle, isPlayer: Boolean, modifier: Modifier) {
    val featured = battle.featured || state.home?.featured?.id == battle.id
    val left = remainingLabel(battle.endsAt)
    val banner = when {
        // Un duel de l'arène n'a pas de thème : « DUEL · 19 H ».
        battle.theme.isEmpty() -> tr("Duel · %1\$s", left)
        featured -> tr("Duel à la une · %1\$s · %2\$s", battle.theme, left)
        else -> tr("Duel · %1\$s · %2\$s", battle.theme, left)
    }.uppercase()
    Column(modifier.padding(horizontal = DinizSpacing.xl), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DinizSpacing.sm),
            modifier = Modifier.height(30.dp).background(Color.Black.copy(alpha = 0.45f), CircleShape)
                .border(0.5.dp, Color.White.copy(alpha = 0.18f), CircleShape).padding(start = DinizSpacing.xs, end = DinizSpacing.md),
        ) {
            Box(Modifier.size(22.dp).background(Brush.linearGradient(DinizGradient.aube), CircleShape), contentAlignment = Alignment.Center) {
                AuraSparkle(10.dp)
            }
            BasicText(banner, maxLines = 1, style = DinizTextStyles.ui(DinizFontSize.label, FontWeight.Bold).copy(color = Color.White, letterSpacing = 1.sp))
        }
        BasicText(
            if (isPlayer) tr("Le vote est ouvert") else tr("Laquelle ?"),
            style = DinizTextStyles.oeuvre(42.sp).copy(color = Color.White, shadow = Shadow(Color.Black.copy(alpha = 0.5f), blurRadius = 16f)),
            modifier = Modifier.semantics { heading() },
        )
        // Le vote part en revenant aux deux œuvres : s'il échoue, c'est ici qu'il faut le dire.
        AuraUndoBanner(gifts, onUndo = {}, onlyMessages = true)
    }
}

/**
 * Une moitié du vote : l'œuvre (un toucher l'ouvre en grand) et sa lettre, rien d'autre. Dans l'arène, mon aura donnée :
 * [percent], sa part du public en grand à côté de sa lettre ; [isMine] : « comme toi » dessous.
 */
@Composable
private fun VoteHalf(
    entry: BattleEntry,
    isFirst: Boolean,
    onOpen: () -> Unit,
    percent: Double?,
    isMine: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = DinizTheme.colors
    Box(modifier.fillMaxWidth()) {
        EntryCover(
            entry.work,
            Modifier.fillMaxSize().clickable(role = Role.Button, onClickLabel = tr("Voir en grand"), onClick = onOpen)
                .semantics { this.contentDescription = if (isFirst) tr("Œuvre A") else tr("Œuvre B") },
        )
        Box(
            Modifier.fillMaxSize().background(
                if (isFirst) Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.72f), 0.48f to Color.Transparent)
                else Brush.verticalGradient(0.5f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.72f)),
            ),
        )
        val label = percent?.let { tr("%1\$s %% du public", it.roundToInt()) + if (isMine) tr(", comme toi") else "" }
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md),
            modifier = Modifier.align(if (isFirst) Alignment.BottomStart else Alignment.TopStart)
                .padding(horizontal = DinizSpacing.xl, vertical = DinizSpacing.sm)
                .clearAndSetSemantics { if (label != null) contentDescription = label },
        ) {
            BasicText(
                if (isFirst) "A" else "B",
                style = DinizTextStyles.oeuvre(58.sp).copy(color = Color.White.copy(alpha = 0.92f)),
            )
            AnimatedVisibility(percent != null, enter = fadeIn(tween(250)) + scaleIn(initialScale = 0.8f), exit = fadeOut()) {
                val shadow = Shadow(Color.Black.copy(alpha = 0.5f), blurRadius = 12f)
                Column(Modifier.padding(bottom = 10.dp)) {
                    BasicText(
                        "${(percent ?: 0.0).roundToInt()} %",
                        style = DinizTextStyles.ui(34.sp, FontWeight.Bold).copy(color = Color.White, shadow = shadow),
                    )
                    if (isMine) {
                        BasicText(
                            tr("comme toi"),
                            style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.SemiBold).copy(color = colors.auraTextOnMedia, shadow = shadow),
                        )
                    }
                }
            }
        }
    }
}

/** Décalage de la page cachée d'un duel : hors de l'écran, où elle ne prend aucun toucher. */
private const val OFFSTAGE = 100_000

/** La tendance d'un duel de l'arène, telle que l'écran la montre : la part de A, et l'œuvre que j'ai choisie. */
internal data class ArenaSplit(
    /** La part du public pour A, en pour cent. */
    val percentA: Double,
    /** L'œuvre que j'ai le plus soutenue ; `null` si aucune. */
    val mine: String?,
) {
    /** La part de l'écran donnée à A : la tendance, bornée entre 28 % et 72 % (l'autre œuvre reste toujours visible). */
    val shownShareA: Double get() = (percentA / 100).coerceIn(0.28, 0.72)
}

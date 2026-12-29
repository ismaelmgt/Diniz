package app.diniz.feature.battles

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import app.diniz.core.designsystem.label.label
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizGradient
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.Battle
import app.diniz.core.domain.BattlePerson
import app.diniz.core.domain.BattleRole
import app.diniz.core.domain.DuelPhase
import app.diniz.core.domain.tr
import java.time.Instant
import kotlinx.coroutines.delay

/**
 * Un duel, selon où il en est : recherche ou défi, création, vote, fin (pour les joueurs, pour le public), annulé.
 * Toujours en sombre, comme une salle : les œuvres y prennent toute la place (comme l'iPhone).
 */
@Composable
internal fun DuelScreen(state: BattlesState, viewModel: BattlesViewModel, onBack: () -> Unit) {
    val battle = state.detail ?: return
    val onIntent = viewModel::onIntent
    DinizTheme(darkTheme = true) {
        val colors = DinizTheme.colors
        Box(Modifier.fillMaxSize().background(colors.background)) {
            when (battle.phase) {
                DuelPhase.CREATING -> DuelCreateView(state, battle, onIntent)
                DuelPhase.VOTING -> DuelVoteView(state, battle, viewModel)
                DuelPhase.CLOSED ->
                    if (battle.myRole == BattleRole.PARTICIPANT) DuelResultView(state, battle, onIntent)
                    else DuelAudienceResultView(state, battle, viewModel)
                else -> DuelPendingView(state, battle, onIntent)
            }
            // Le retour, en haut à gauche (la barre de l'iPhone).
            Box(
                Modifier.align(Alignment.TopStart).statusBarsPadding().padding(DinizSpacing.sm).size(44.dp)
                    .clickable(role = Role.Button, onClickLabel = tr("Retour"), onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Image(rememberVectorPainter(Icons.AutoMirrored.Outlined.ArrowBack), null, colorFilter = ColorFilter.tint(colors.textPrimary), modifier = Modifier.size(22.dp))
            }
        }
    }
}

/** « DUEL · MUSIQUE » et le thème, centrés en haut des pages d'avant le vote. */
@Composable
internal fun DuelHeading(battle: Battle) {
    val colors = DinizTheme.colors
    Column(Modifier.fillMaxWidth().padding(horizontal = DinizSpacing.xl), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        DuelLabel(listOfNotNull(tr("Duel · %1\$s", battle.domain.label), battle.roundLabel).joinToString(" · "), color = colors.auraTextOnMedia)
        TightTitle(battle.theme, 66.sp, colors.textPrimary, Modifier.fillMaxWidth(), centered = true)
    }
}

/** Moi et l'autre, face à face, chacun avec sa pastille. */
@Composable
private fun DuelFaces(opponent: BattlePerson?, myPill: DuelPill?, theirPill: DuelPill?) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Top) {
        Column(Modifier.width(130.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            DuelFace(null, 116.dp, me = true)
            myPill?.let { DuelPillView(it) }
        }
        VersusMark(58.dp, Modifier.padding(top = 30.dp))
        Column(Modifier.width(130.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            DuelFace(opponent, 116.dp)
            theirPill?.let { DuelPillView(it) }
        }
    }
}

/** Le halo violet derrière les pages d'avant le vote. */
internal fun Modifier.duelGlow() = drawBehind {
    drawRect(
        Brush.radialGradient(
            0f to DinizGradient.aube[1].copy(alpha = 0.32f), 0.5f to DinizGradient.aube[0].copy(alpha = 0.12f), 1f to Color.Transparent,
            center = Offset(size.width / 2, size.height * 0.33f), radius = 330.dp.toPx(),
        ),
    )
}

/** Le message d'un refus du serveur, sous les boutons. */
@Composable
internal fun DuelMessage(text: String?) {
    if (text == null) return
    BasicText(
        text, style = DinizTextStyles.ui(DinizFontSize.body).copy(color = DinizTheme.colors.auraText, textAlign = TextAlign.Center),
        modifier = Modifier.fillMaxWidth().padding(top = DinizSpacing.md),
    )
}

// ---------------------------------------------------------------- recherche, défi, annulé

/** Avant que le duel commence (ou s'il n'a pas eu lieu) : on cherche quelqu'un, un défi attend sa réponse, ou il est annulé. */
@Composable
private fun DuelPendingView(state: BattlesState, battle: Battle, onIntent: (BattlesIntent) -> Unit) {
    val colors = DinizTheme.colors
    val name = battle.opponent?.name.orEmpty()
    val invitedMe = battle.phase == DuelPhase.INVITED && battle.myRole == BattleRole.INVITED
    val title = when {
        battle.phase == DuelPhase.WAITING -> tr("On cherche quelqu'un de ton niveau")
        battle.phase == DuelPhase.ANNOUNCED -> tr("Ton œuvre entre en battle")
        invitedMe -> tr("%1\$s te défie", name)
        battle.phase == DuelPhase.INVITED -> tr("En attente de %1\$s", name)
        else -> tr("Duel annulé")
    }
    val detail = when {
        battle.phase == DuelPhase.WAITING -> tr("Le duel commence dès qu'un adversaire arrive. Sans adversaire en 24 h, il s'annule.")
        battle.phase == DuelPhase.ANNOUNCED -> tr(
            "Diniz l'a mise en duel avec une œuvre de ton niveau. Le vote ouvre dans %1\$s, pour 24 h. Tu peux encore la retirer.",
            DuelClock.left(battle.voteStartsAt ?: Instant.now()) ?: tr("un instant"),
        )
        invitedMe -> tr("24 h pour créer, puis 24 h de vote, sans nom.")
        battle.phase == DuelPhase.INVITED -> tr("Sans réponse en 24 h, le défi s'annule.")
        battle.isArena ->
            if (battle.withdrawnBy.isEmpty()) tr("L'autre œuvre a été retirée : ce duel n'aura pas lieu.")
            else tr("Tu as retiré ton œuvre : elle n'entrera plus en battle.")
        battle.withdrawnBy.isEmpty() -> if (battle.opponent == null) tr("Personne n'est venu dans les 24 h.") else tr("Le duel n'a pas eu lieu.")
        battle.withdrawnBy == battle.opponent?.handle -> tr("%1\$s a mis fin au duel.", name)
        else -> if (battle.opponent == null) tr("Tu as arrêté la recherche.") else tr("Tu as mis fin au duel.")
    }
    Column(
        Modifier.fillMaxSize().duelGlow().statusBarsPadding().verticalScroll(rememberScrollState())
            .padding(horizontal = DinizSpacing.xl).padding(top = 52.dp, bottom = DinizSpacing.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        DuelHeading(battle)
        Box(Modifier.padding(top = 34.dp)) { DuelFaces(battle.opponent, null, null) }
        Column(
            Modifier.fillMaxWidth().padding(horizontal = DinizSpacing.xl).padding(top = DinizSpacing.xxl),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm),
        ) {
            BasicText(title, style = DinizTextStyles.ui(DinizFontSize.workTitle * 1.15f, FontWeight.Bold).copy(color = colors.textPrimary, textAlign = TextAlign.Center))
            BasicText(detail, style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textSecondary, textAlign = TextAlign.Center))
        }
        Spacer(Modifier.height(DinizSpacing.xxl))
        when {
            invitedMe -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                DuelButton(tr("Relever le défi"), isSending = state.isSending) { onIntent(BattlesIntent.Respond(true)) }
                DuelButton(tr("Décliner"), primary = false) { if (!state.isSending) onIntent(BattlesIntent.Respond(false)) }
            }
            // Rien n'est encore engagé : s'arrêter ne demande pas de confirmation.
            battle.phase == DuelPhase.WAITING ->
                DuelButton(tr("Arrêter la recherche"), primary = false, isSending = state.isSending) { onIntent(BattlesIntent.Withdraw) }
            battle.phase == DuelPhase.INVITED && battle.myRole == BattleRole.PARTICIPANT ->
                DuelButton(tr("Retirer le défi"), primary = false, isSending = state.isSending) { onIntent(BattlesIntent.Withdraw) }
            battle.phase == DuelPhase.ANNOUNCED && battle.myRole == BattleRole.PARTICIPANT ->
                DuelButton(tr("Retirer cette œuvre"), primary = false, isSending = state.isSending) { onIntent(BattlesIntent.Withdraw) }
            battle.phase == DuelPhase.CANCELLED && battle.myRole != BattleRole.NONE && !battle.isArena ->
                DuelButton(tr("Rejouer"), isSending = state.isSending) { onIntent(BattlesIntent.Ask(DuelPending.Play)) }
        }
        DuelMessage(state.message)
    }
}

// ---------------------------------------------------------------- création

/** 24 h pour créer, sous scellé : personne ne voit l'œuvre de l'autre, ni même s'il l'a envoyée. */
@Composable
private fun DuelCreateView(state: BattlesState, battle: Battle, onIntent: (BattlesIntent) -> Unit) {
    val colors = DinizTheme.colors
    val voteStart = battle.voteStartsAt ?: battle.endsAt
    // L'heure, relue chaque minute ; mon œuvre envoyée, le duel est relu aussi (le vote commence dès que l'autre envoie).
    var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(battle.id, battle.myEntrySent) {
        while (true) {
            delay(60_000)
            now = Instant.now()
            if (battle.myEntrySent) onIntent(BattlesIntent.RefreshDetail)
        }
    }
    Column(
        Modifier.fillMaxSize().duelGlow().statusBarsPadding().verticalScroll(rememberScrollState())
            .padding(horizontal = DinizSpacing.xl).padding(top = 52.dp, bottom = DinizSpacing.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        DuelHeading(battle)
        Box(Modifier.padding(top = 34.dp)) {
            DuelFaces(
                battle.opponent,
                if (battle.myEntrySent) DuelPill(tr("Envoyée"), DuelPill.Tone.QUIET) else DuelPill(tr("À créer"), DuelPill.Tone.ACTION),
                battle.opponent?.let { DuelPill(tr("%1\$s crée", it.name), DuelPill.Tone.QUIET) },
            )
        }
        Column(
            Modifier.padding(top = DinizSpacing.xxl).semantics(mergeDescendants = true) {},
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            BasicText(
                DuelClock.hoursMinutes(voteStart, now), maxLines = 1,
                style = DinizTextStyles.ui(84.sp, FontWeight.Bold).copy(color = colors.textPrimary, letterSpacing = (-3.5).sp, fontFamily = FontFamily.Default),
            )
            BasicText(
                if (battle.myEntrySent) tr("avant le vote") else tr("heures pour créer ton œuvre"),
                style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textSecondary),
            )
        }
        // Les 48 h du duel : création, vote sans nom, résultat.
        Column(Modifier.fillMaxWidth().padding(horizontal = 30.dp).padding(top = DinizSpacing.xxl), verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm)) {
            val progress = DuelClock.progress(voteStart, battle.endsAt, now)
            Box(Modifier.fillMaxWidth().height(6.dp).background(colors.surfaceRaised, CircleShape)) {
                Box(Modifier.fillMaxWidth(progress.coerceAtLeast(0.02f)).fillMaxHeight().background(Brush.horizontalGradient(DinizGradient.aube), CircleShape))
            }
            Row(Modifier.fillMaxWidth()) {
                val small = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary)
                BasicText(tr("Création"), style = small)
                Spacer(Modifier.weight(1f))
                BasicText(tr("Vote, sans nom"), style = small)
                Spacer(Modifier.weight(1f))
                BasicText(tr("Résultat"), style = small)
            }
        }
        Spacer(Modifier.height(DinizSpacing.xxl))
        when {
            battle.myEntrySent -> BasicText(
                tr("Ton œuvre est sous scellé jusqu'au vote."),
                style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.Medium).copy(color = colors.textSecondary, textAlign = TextAlign.Center),
                modifier = Modifier.heightIn(min = 56.dp).padding(vertical = DinizSpacing.md),
            )
            battle.myRole == BattleRole.PARTICIPANT -> {
                DuelButton(tr("Créer mon œuvre")) { onIntent(BattlesIntent.OpenStudio) }
                // Une battle est publique par nature : même un compte privé y est vu de tous.
                BasicText(
                    tr("Ta participation est publique : ton œuvre et, à la fin, ton nom sont visibles par tous, même si ton compte est privé."),
                    style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary, textAlign = TextAlign.Center),
                    modifier = Modifier.padding(top = DinizSpacing.xs),
                )
            }
        }
        if (battle.myRole == BattleRole.PARTICIPANT) {
            BasicText(
                tr("Me désister"),
                style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.Medium).copy(color = colors.textSecondary),
                modifier = Modifier.heightIn(min = 44.dp).clickable(role = Role.Button) { onIntent(BattlesIntent.Ask(DuelPending.Withdraw)) }
                    .padding(vertical = 12.dp, horizontal = DinizSpacing.lg),
            )
        }
        DuelMessage(state.message)
    }
}

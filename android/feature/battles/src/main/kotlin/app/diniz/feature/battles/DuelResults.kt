package app.diniz.feature.battles

import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizGradient
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.Battle
import app.diniz.core.domain.BattleEntry
import app.diniz.core.domain.BattleRole
import app.diniz.core.domain.DuelRematch
import app.diniz.core.domain.DuelThemes
import app.diniz.core.domain.tr

// ---------------------------------------------------------------- joueur

/** La fin d'un duel pour un joueur : qui gagne, l'aura reçue pendant le vote, la revanche ou la belle. */
@Composable
internal fun DuelResultView(state: BattlesState, battle: Battle, onIntent: (BattlesIntent) -> Unit) {
    val colors = DinizTheme.colors
    val context = LocalContext.current
    val title = when (battle.outcome) {
        DuelOutcome.WON -> tr("Tu gagnes")
        DuelOutcome.LOST -> tr("Tu perds")
        else -> tr("Égalité")
    }
    // « la revanche », « la belle », « la finale » ou « par forfait », en italique à côté du titre.
    val suffix = when {
        battle.outcome == DuelOutcome.DRAW -> null
        battle.isForfeit -> tr("par forfait")
        battle.kind == "revenge" -> tr("la revanche")
        battle.kind == "belle" -> tr("la belle")
        battle.kind == "final" -> tr("la finale")
        else -> null
    }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 96.dp)) {
            Box(contentAlignment = Alignment.BottomStart) {
                ResultHero(battle, 432.dp)
                Column(Modifier.padding(horizontal = DinizSpacing.xl).padding(bottom = 64.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    DuelLabel(listOfNotNull(battle.theme, battle.roundLabel).filter { it.isNotEmpty() }.joinToString(" · "), color = colors.auraTextOnMedia)
                    ResultHeadline(title, suffix)
                }
            }
            if (!battle.isForfeit) ResultScore(battle, battle.myEntry?.stake, Modifier.padding(horizontal = DinizSpacing.xl).padding(top = DinizSpacing.xl))
            val series = battle.rematch
            if (series != null && battle.score.size == 2) Series(battle, series, Modifier.padding(horizontal = DinizSpacing.lg).padding(top = DinizSpacing.xxl))
            DuelMessage(state.message)
        }
        // La pastille de la victoire, en haut à droite.
        if (battle.outcome == DuelOutcome.WON) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(DinizSpacing.md)
                    .height(28.dp).background(colors.textPrimary, CircleShape).padding(horizontal = 11.dp),
            ) {
                Image(rememberVectorPainter(Icons.Filled.EmojiEvents), null, colorFilter = ColorFilter.tint(colors.onPrimary), modifier = Modifier.size(12.dp))
                BasicText(tr("Battle gagnée"), style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.Bold).copy(color = colors.onPrimary))
            }
        }
        // « Partager » mon œuvre, et la revanche, la belle, ou un nouveau duel.
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(colors.background.copy(alpha = 0.92f))
                .navigationBarsPadding().padding(horizontal = DinizSpacing.xl, vertical = DinizSpacing.sm),
        ) {
            battle.myEntry?.let { mine ->
                DuelButton(tr("Partager"), Modifier.weight(0.4f), primary = false) {
                    val text = tr("Mon œuvre pour le duel « %1\$s » sur Diniz", battle.spokenTheme) + "\n" + mine.work.media.url
                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
                }
            }
            when (battle.rematch) {
                DuelRematch.REVENGE -> DuelButton(tr("Jouer la revanche"), Modifier.weight(0.6f), isSending = state.isSending) { onIntent(BattlesIntent.Rematch) }
                DuelRematch.BELLE -> DuelButton(tr("Jouer la belle"), Modifier.weight(0.6f), isSending = state.isSending) { onIntent(BattlesIntent.Rematch) }
                null -> DuelButton(tr("Rejouer"), Modifier.weight(0.6f), isSending = state.isSending) { onIntent(BattlesIntent.Ask(DuelPending.Play)) }
            }
        }
    }
}

/** « 1 – 1 · La belle » : la série, et ce qu'on peut lancer (même thème ; l'autre doit accepter). */
@Composable
private fun Series(battle: Battle, rematch: DuelRematch, modifier: Modifier) {
    val colors = DinizTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DinizSpacing.lg),
        modifier = modifier.fillMaxWidth().heightIn(min = 84.dp).clip(RoundedCornerShape(22.dp)).background(colors.surface)
            .drawBehind {
                drawRect(Brush.radialGradient(listOf(DinizGradient.aube[0].copy(alpha = 0.45f), Color.Transparent), Offset(0f, size.height / 2), 200.dp.toPx()))
            }
            .padding(horizontal = 18.dp, vertical = DinizSpacing.lg).semantics(mergeDescendants = true) {},
    ) {
        BasicText("${battle.score[0]} – ${battle.score[1]}", style = DinizTextStyles.ui(40.sp, FontWeight.Bold).copy(color = colors.textPrimary, letterSpacing = (-1).sp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            BasicText(
                if (rematch == DuelRematch.BELLE) tr("La belle") else tr("La revanche"),
                style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.Bold).copy(color = colors.textPrimary),
            )
            BasicText(
                tr("Même thème · elle commence quand %1\$s accepte", battle.opponent?.name.orEmpty()),
                style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary),
            )
        }
    }
}

// ---------------------------------------------------------------- public

/** La fin d'un duel pour le public : qui gagne, la part de chacun, mon flair, le thème de demain. */
@Composable
internal fun DuelAudienceResultView(state: BattlesState, battle: Battle, viewModel: BattlesViewModel) {
    val colors = DinizTheme.colors
    val onIntent = viewModel::onIntent
    val featured = battle.featured || state.home?.featured?.id == battle.id
    val label = listOfNotNull(battle.theme, if (featured) tr("Duel à la une") else battle.roundLabel)
        .filter { it.isNotEmpty() }.joinToString(" · ")
    val winner = battle.winnerEntry
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 96.dp)) {
            Box(contentAlignment = Alignment.BottomStart) {
                ResultHero(battle, 384.dp)
                Column(Modifier.padding(horizontal = DinizSpacing.xl).padding(bottom = 44.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    DuelLabel(label, color = colors.auraTextOnMedia)
                    ResultHeadline(if (winner == null) tr("Égalité") else tr("%1\$s gagne", winner.authorName), if (battle.isForfeit) tr("par forfait") else null)
                }
            }
            if (!battle.isForfeit) ResultScore(battle, null, Modifier.padding(horizontal = DinizSpacing.xl).padding(top = DinizSpacing.xl))
            if (battle.myFlair && winner != null) Flair(winner.authorName, Modifier.padding(horizontal = DinizSpacing.lg).padding(top = DinizSpacing.xxl))
            state.themes?.let { Tomorrow(it, state.isSending, onIntent, Modifier.padding(horizontal = DinizSpacing.xl).padding(top = DinizSpacing.xxl)) }
            Box(Modifier.padding(horizontal = DinizSpacing.xl)) { DuelMessage(state.message) }
        }
        // « Suivre » le gagnant, et un autre duel à voter.
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(colors.background.copy(alpha = 0.92f))
                .navigationBarsPadding().padding(horizontal = DinizSpacing.xl, vertical = DinizSpacing.sm),
        ) {
            if (winner != null && winner.work.creatorHandle.isNotEmpty()) {
                val title = when {
                    winner.work.isFollowing -> tr("Abonné")
                    winner.work.isRequested -> tr("Demandé")
                    else -> tr("Suivre %1\$s", winner.authorName)
                }
                DuelButton(title, Modifier.weight(1f), primary = false) { onIntent(BattlesIntent.ToggleFollow(winner.work.id)) }
            }
            DuelButton(tr("Autre duel"), Modifier.weight(1f)) { onIntent(BattlesIntent.NextDuel) }
        }
    }
}

/** « +1 · Ton flair monte » : j'avais soutenu l'œuvre gagnante. */
@Composable
private fun Flair(winnerName: String, modifier: Modifier) {
    val colors = DinizTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DinizSpacing.lg),
        modifier = modifier.fillMaxWidth().heightIn(min = 96.dp).clip(RoundedCornerShape(24.dp)).background(colors.surface)
            .drawBehind {
                drawRect(Brush.radialGradient(listOf(DinizGradient.aube[1].copy(alpha = 0.35f), Color.Transparent), Offset(size.width * 0.12f, size.height / 2), 190.dp.toPx()))
            }
            .padding(horizontal = DinizSpacing.xl, vertical = DinizSpacing.lg).semantics(mergeDescendants = true) {},
    ) {
        BasicText(
            "+1",
            style = DinizTextStyles.ui(54.sp, FontWeight.Bold).copy(
                brush = Brush.linearGradient(listOf(colors.aura, DinizGradient.aube[2])), letterSpacing = (-2).sp,
            ),
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            BasicText(tr("Ton flair monte"), style = DinizTextStyles.ui(DinizFontSize.workTitle, FontWeight.Bold).copy(color = colors.textPrimary))
            BasicText(
                tr("Tu avais soutenu %1\$s. Le flair, c'est ton œil pour les œuvres qui gagnent.", winnerName),
                style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary),
            )
        }
    }
}

/**
 * « Le thème de demain, à toi de choisir » : les thèmes proposés par le salon, la coche sur mon vote (changeable
 * jusqu'à minuit), et ma proposition tant que je n'en ai pas fait.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Tomorrow(themes: DuelThemes, isSending: Boolean, onIntent: (BattlesIntent) -> Unit, modifier: Modifier) {
    val colors = DinizTheme.colors
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        DuelLabel(tr("Le thème de demain, à toi de choisir"))
        if (themes.candidates.isEmpty()) {
            BasicText(
                tr("Aucune proposition pour l'instant. Sans proposition, demain sera à thème libre."),
                style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary),
            )
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(DinizSpacing.sm), verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm)) {
                themes.keys.zip(themes.candidates).forEach { (key, candidate) ->
                    val chosen = themes.myVote == key
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(22.dp))
                            .background(if (chosen) colors.textPrimary else colors.surfaceRaised)
                            .clickable(role = Role.RadioButton) { onIntent(BattlesIntent.VoteTheme(key)) }
                            .padding(horizontal = 18.dp, vertical = 8.dp),
                    ) {
                        if (chosen) Image(rememberVectorPainter(Icons.Filled.Check), null, colorFilter = ColorFilter.tint(colors.onPrimary), modifier = Modifier.size(14.dp))
                        BasicText(candidate, maxLines = 2, style = DinizTextStyles.oeuvre(21.sp).copy(color = if (chosen) colors.onPrimary else colors.textPrimary))
                    }
                }
            }
        }
        if (themes.myProposal.isEmpty()) ThemeProposalField(isSending) { onIntent(BattlesIntent.ProposeTheme(it)) }
    }
}

/** « Propose un thème » : une ligne à écrire, envoyée avec la touche Envoyer ou la flèche (un thème par jour). */
@Composable
private fun ThemeProposalField(isSending: Boolean, onPropose: (String) -> Unit) {
    val colors = DinizTheme.colors
    var text by remember { mutableStateOf("") }
    val theme = text.trim()
    val ready = theme.length >= 2 && !isSending
    val send = { if (ready) onPropose(theme) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DinizSpacing.sm),
        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).border(1.dp, colors.border, RoundedCornerShape(22.dp))
            .padding(start = 18.dp, end = 6.dp),
    ) {
        val style = DinizTextStyles.oeuvre(21.sp).copy(color = colors.textPrimary)
        Box(Modifier.weight(1f)) {
            if (text.isEmpty()) BasicText(tr("Propose un thème"), style = style.copy(color = colors.textMuted))
            BasicTextField(
                text, { text = it.take(80) }, singleLine = true, textStyle = style, cursorBrush = SolidColor(colors.textPrimary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(32.dp).alpha(if (theme.length < 2) 0.3f else 1f).background(colors.textPrimary, CircleShape)
                .clickable(enabled = ready, role = Role.Button) { send() }
                .semantics { contentDescription = tr("Proposer ce thème") },
        ) {
            Image(rememberVectorPainter(Icons.Filled.ArrowUpward), null, colorFilter = ColorFilter.tint(colors.onPrimary), modifier = Modifier.size(16.dp))
        }
    }
}

// ---------------------------------------------------------------- pièces de la fin

/** L'affiche de la fin : l'œuvre gagnante en grand (les deux coupées en biais à égalité, ou pour le public), fondue vers le bas. */
@Composable
private fun ResultHero(battle: Battle, height: Dp) {
    val colors = DinizTheme.colors
    val winner = battle.winnerEntry
    Box(Modifier.fillMaxWidth().height(height).clearAndSetSemantics {}) {
        if (battle.myRole == BattleRole.PARTICIPANT && !battle.isDraw && winner != null) {
            EntryCover(winner.work, Modifier.fillMaxSize())
        } else {
            SplitCovers(battle.entries, Modifier.fillMaxSize(), veiled = battle.loserEntry?.work?.id)
            if (battle.entries.size > 1) VersusAt(0.42f)
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.6f), 0.35f to Color.Transparent)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 0.8f to colors.background.copy(alpha = 0.75f), 1f to colors.background)))
    }
}

/** « Tu gagnes la revanche » : le titre, et sa suite en italique dessous. */
@Composable
private fun ResultHeadline(title: String, suffix: String?) {
    val colors = DinizTheme.colors
    Column(Modifier.semantics(mergeDescendants = true) { heading() }, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        BasicText(title, maxLines = 1, style = DinizTextStyles.ui(52.sp, FontWeight.Bold).copy(color = colors.textPrimary, letterSpacing = (-2).sp))
        suffix?.let { BasicText(it, maxLines = 1, style = DinizTextStyles.oeuvre(34.sp).copy(color = colors.textPrimary)) }
    }
}

/** L'aura reçue par chaque œuvre pendant le vote : la gagnante à gauche, en grand ; la barre de leurs parts. */
@Composable
private fun ResultScore(battle: Battle, myStake: Double?, modifier: Modifier) {
    val colors = DinizTheme.colors
    val left = battle.winnerEntry ?: battle.myEntry ?: battle.entries.firstOrNull()
    val right = battle.entries.firstOrNull { it.work.id != left?.work?.id }
    Column(modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(DinizSpacing.md)) {
        Row(verticalAlignment = Alignment.Bottom) {
            // À gauche, qui a gagné ; à égalité, les deux du même poids.
            left?.let { Side(it, leading = true, emphasized = true) }
            Spacer(Modifier.weight(1f))
            right?.let { Side(it, leading = false, emphasized = battle.isDraw) }
        }
        ShareBar(((left?.sharePercent ?: 50.0) / 100).toFloat())
        Row {
            BasicText(tr("aura reçue pendant le vote"), Modifier.weight(1f), maxLines = 1, style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textMuted))
            if (myStake != null && myStake != 0.0) {
                BasicText(
                    tr("%1\$s aura pour toi", DuelFormat.stake(myStake)), maxLines = 1,
                    style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.Bold).copy(color = if (myStake > 0) colors.auraText else colors.textSecondary),
                )
            }
        }
    }
}

@Composable
private fun Side(entry: BattleEntry, leading: Boolean, emphasized: Boolean) {
    val colors = DinizTheme.colors
    val ink = if (emphasized) colors.textPrimary else colors.textSecondary
    Column(horizontalAlignment = if (leading) Alignment.Start else Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        BasicText(if (entry.mine) tr("Toi") else entry.authorName, maxLines = 1, style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = ink))
        BasicText(
            DuelFormat.points(entry.points),
            style = DinizTextStyles.ui(if (emphasized) DinizFontSize.display else DinizFontSize.title, FontWeight.Bold)
                .copy(color = ink, letterSpacing = if (emphasized) (-1.5).sp else (-0.8).sp),
        )
    }
}

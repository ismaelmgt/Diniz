package app.diniz.feature.battles

import app.diniz.core.designsystem.component.DinizTabStartEffect
import app.diniz.core.designsystem.component.DinizTabName
import app.diniz.core.designsystem.component.DinizLayerEffect
import app.diniz.core.designsystem.component.DinizLayer
import app.diniz.core.designsystem.studio.LocalPublications
import app.diniz.core.designsystem.studio.PublicationStudio
import app.diniz.core.domain.PublicationDraft
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.activity.compose.BackHandler
import app.diniz.core.domain.tr
import app.diniz.core.domain.trPlural
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.Image
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.diniz.core.designsystem.component.DinizChip
import app.diniz.core.designsystem.component.DinizEmptyState
import app.diniz.core.designsystem.component.DinizLoadFailure
import app.diniz.core.designsystem.component.DinizLoading
import app.diniz.core.designsystem.component.DinizPrimaryButton
import app.diniz.core.designsystem.component.DinizScreenHeader
import app.diniz.core.designsystem.component.WorkSubmissionForm
import app.diniz.core.designsystem.component.WorkThumbnail
import app.diniz.core.designsystem.label.label
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.Battle
import app.diniz.core.domain.BattleEntry
import app.diniz.core.domain.BattleRole
import app.diniz.core.domain.BattleScope
import app.diniz.core.domain.BattleStatus
import app.diniz.core.domain.LoadState
import java.text.NumberFormat
import java.util.Locale

/**
 * Onglet Battles (comme l'iPhone) : l'arène. DINIZ monte les duels entre des œuvres ouvertes aux battles, le public les
 * juge avec son aura. Un duel ouvert depuis une notification (ou une battle d'avant) s'ouvre par-dessus.
 *
 * [onFullScreen] : le duel ouvert, ou une œuvre de l'arène ouverte en grand, prend tout l'écran (sans barre d'onglets).
 * [onArena] : l'arène est à l'écran, bord à bord sur le noir, et tout l'écran passe en sombre.
 */
@Composable
fun BattlesScreen(
    viewModel: BattlesViewModel = hiltViewModel(),
    openBattleId: String? = null,
    onBattleOpened: () -> Unit = {},
    onFullScreen: (Boolean) -> Unit = {},
    onArena: (Boolean) -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val onIntent = viewModel::onIntent
    // Une œuvre de l'arène ouverte en grand : rien ne se pose par-dessus, la barre d'onglets laisse la place.
    var arenaExpanded by remember { mutableStateOf(false) }
    val detailOpen = state.detailLoadState != LoadState.IDLE
    val fullScreen = (detailOpen && state.detail?.isDuel == true) || (!detailOpen && arenaExpanded)
    LaunchedEffect(fullScreen) { onFullScreen(fullScreen) }
    LaunchedEffect(detailOpen) {
        // L'arène quittée pour un duel ouvert : l'œuvre ouverte en grand s'y est refermée.
        if (detailOpen) arenaExpanded = false
        onArena(!detailOpen)
    }
    DisposableEffect(Unit) {
        onDispose {
            onFullScreen(false)
            onArena(false)
        }
    }
    // Un quart d'heure dehors, ou l'onglet touché à nouveau : on revient à l'arène (comme l'iPhone).
    // Posé avant l'ouverture demandée d'ailleurs, pour qu'une battle ouverte ainsi ne se referme pas aussitôt.
    DinizTabStartEffect(DinizTabName.BATTLES) {
        if (state.viewerEntryId != null) onIntent(BattlesIntent.CloseViewer)
        if (state.detailLoadState != LoadState.IDLE) onIntent(BattlesIntent.CloseDetail)
    }
    // Battle ouverte depuis une notification.
    LaunchedEffect(openBattleId) {
        openBattleId?.let {
            onIntent(BattlesIntent.Open(it))
            onBattleOpened()
        }
    }
    Box(modifier = Modifier.fillMaxSize().background(DinizTheme.colors.background)) {
        if (detailOpen) {
            BackHandler { onIntent(BattlesIntent.CloseDetail) }
            val detail = state.detail
            if (detail?.isDuel == true) {
                DuelScreen(state, viewModel) { onIntent(BattlesIntent.CloseDetail) }
            } else {
                BattleDetail(state, onIntent)
            }
        } else {
            // L'arène est toujours sombre, quel que soit le thème choisi.
            DinizTheme(darkTheme = true) {
                ArenaView(state, viewModel, arenaExpanded) { arenaExpanded = it }
            }
        }
        if (state.isEntryFormVisible) {
            WorkSubmissionForm(
                heading = tr("Ma participation"),
                domains = emptyList(),
                actionTitle = tr("Envoyer"),
                isSending = state.isSending,
                message = state.message,
                onSubmit = { _, title, media -> media.firstOrNull()?.let { onIntent(BattlesIntent.SubmitEntry(title, it)) } },
                onDismiss = { onIntent(BattlesIntent.DismissEntryForm) },
            )
        }
        if (state.viewerEntryId != null) EntryViewer(state, viewModel.gifts, onIntent)
        // Mon œuvre entre en battle : je la laisse, ou je la retire avant le vote.
        state.announced?.let { battle ->
            DinizTheme(darkTheme = true) { ArenaAnnouncedSheet(battle, state.isSending, onIntent) }
        }
        // Rejouer, se désister : une confirmation d'abord.
        val pending = state.pending
        if (pending == DuelPending.Play || pending == DuelPending.Withdraw) {
            DuelConfirmPanel(state, pending, onConfirm = { onIntent(BattlesIntent.ConfirmPending) }, onCancel = { onIntent(BattlesIntent.CancelPending) })
        }
        // Ma participation : un brouillon du studio lié au duel, publié sous scellé dans son salon.
        val battle = state.detail
        val publications = LocalPublications.current
        if (state.isStudioVisible && battle != null && publications != null) {
            // Une création : jamais refermée d'elle-même au retour.
            DinizLayerEffect(DinizLayer.WORK) { onIntent(BattlesIntent.StudioClosed) }
            Dialog(
                onDismissRequest = { onIntent(BattlesIntent.StudioClosed) },
                properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
            ) {
                PublicationStudio(
                    publications, listOf(battle.domain),
                    draft = PublicationDraft(salon = battle.domain, battleId = battle.id),
                ) { onIntent(BattlesIntent.StudioClosed) }
            }
        }
    }
}

@Composable
private fun BattleDetail(state: BattlesState, onIntent: (BattlesIntent) -> Unit) {
    val colors = DinizTheme.colors
    val battle = state.detail
    Column {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .padding(start = DinizSpacing.lg, top = DinizSpacing.sm)
                .size(44.dp)
                .shadow(8.dp, CircleShape, ambientColor = colors.textPrimary.copy(alpha = 0.1f), spotColor = colors.textPrimary.copy(alpha = 0.1f))
                .background(colors.surface, CircleShape)
                .clickable(role = Role.Button) { onIntent(BattlesIntent.CloseDetail) },
        ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, colors.textPrimary)
        }
        when {
            battle != null -> Column(
                verticalArrangement = Arrangement.spacedBy(DinizSpacing.xl),
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = DinizSpacing.xl, vertical = DinizSpacing.lg),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm)) {
                    BasicText(tr("BATTLE · %1\$s", battle.domain.label.uppercase()), style = DinizTextStyles.label.copy(color = colors.textSecondary))
                    BasicText(
                        battle.theme,
                        style = DinizTextStyles.ui(DinizFontSize.title, FontWeight.Bold).copy(color = colors.textPrimary, letterSpacing = (-1).sp),
                    )
                    BasicText(
                        tr("Défi lancé par %1\$s", battle.challengerName) + " · " + trPlural("%1\$d créateurs", "%1\$d créateur", battle.participantsCount) + " · " + battle.statusLine,
                        style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary),
                    )
                }
                Actions(battle, state.isSending, onIntent)
                val message = state.message
                if (message != null && !state.isEntryFormVisible) {
                    BasicText(message, style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.auraText))
                }
                Entries(battle, onIntent)
            }
            state.detailLoadState == LoadState.FAILED ->
                DinizLoadFailure(tr("Impossible d'ouvrir la battle"), onRetry = { onIntent(BattlesIntent.CloseDetail) })
            else -> DinizLoading()
        }
    }
}

@Composable
private fun Actions(battle: Battle, isSending: Boolean, onIntent: (BattlesIntent) -> Unit) {
    val colors = DinizTheme.colors
    when {
        battle.myRole == BattleRole.INVITED && battle.status == BattleStatus.PENDING ->
            Row(horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md)) {
                DinizPrimaryButton(
                    if (isSending) tr("Envoi…") else tr("Relever le défi"),
                    onClick = { onIntent(BattlesIntent.Respond(true)) },
                    enabled = !isSending,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .border(1.dp, colors.border, CircleShape)
                        .clickable(enabled = !isSending, role = Role.Button) { onIntent(BattlesIntent.Respond(false)) },
                ) {
                    BasicText(tr("Décliner"), style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.Medium).copy(color = colors.textPrimary))
                }
            }
        battle.myRole == BattleRole.PARTICIPANT && battle.status == BattleStatus.ACTIVE && !battle.myEntrySent ->
            DinizPrimaryButton(tr("Envoyer ma participation"), onClick = { onIntent(BattlesIntent.OpenEntryForm) })
        battle.myRole == BattleRole.PARTICIPANT && battle.status == BattleStatus.PENDING ->
            BasicText(
                tr("Tu as relevé le défi. La battle commence quand tous les créateurs ont répondu."),
                style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary),
            )
    }
}

@Composable
private fun Entries(battle: Battle, onIntent: (BattlesIntent) -> Unit) {
    val colors = DinizTheme.colors
    if (battle.entries.isEmpty()) {
        if (battle.status == BattleStatus.ACTIVE) {
            BasicText(tr("Aucune participation pour l'instant."), style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textMuted))
        }
        return
    }
    Column {
        BasicText(
            if (battle.status == BattleStatus.CLOSED) tr("CLASSEMENT") else tr("PARTICIPATIONS · ANONYMES JUSQU'À LA CLÔTURE"),
            style = DinizTextStyles.label.copy(color = colors.textSecondary),
            modifier = Modifier.padding(bottom = DinizSpacing.sm),
        )
        battle.entries.forEach { entry ->
            EntryRow(entry, onClick = { onIntent(BattlesIntent.View(entry.work.id)) })
        }
    }
}

private val numberFormat: NumberFormat = NumberFormat.getNumberInstance(Locale.getDefault()).apply { maximumFractionDigits = 1 }

/** Une participation : vignette, titre, auteur (révélé à la clôture), aura ou part du vote. */
@Composable
private fun EntryRow(entry: BattleEntry, onClick: () -> Unit) {
    val colors = DinizTheme.colors
    Column(modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(DinizSpacing.lg),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(vertical = DinizSpacing.md),
        ) {
            if (entry.revealed) {
                BasicText(
                    "${entry.rank}",
                    style = DinizTextStyles.ui(DinizFontSize.workTitle, FontWeight.Bold).copy(color = colors.textPrimary),
                    modifier = Modifier.width(24.dp),
                )
            }
            WorkThumbnail(entry.work.media)
            Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.xs), modifier = Modifier.weight(1f)) {
                BasicText(
                    entry.work.title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = DinizTextStyles.oeuvre(DinizFontSize.workTitle).copy(color = colors.textPrimary),
                )
                BasicText(
                    if (entry.revealed) entry.authorName else tr("Participation %1\$s", entry.position),
                    style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary),
                )
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(DinizSpacing.xs)) {
                if (entry.revealed) {
                    BasicText(
                        "${numberFormat.format(entry.sharePercent)} %",
                        style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.Bold).copy(color = colors.textPrimary),
                    )
                    BasicText(
                        "+ " + tr("%1\$s aura", numberFormat.format(entry.stake)),
                        style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.Medium).copy(color = colors.auraText),
                    )
                } else {
                    BasicText(
                        "+ ${entry.work.aura.plus}",
                        style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.Bold).copy(color = colors.textPrimary),
                    )
                }
            }
        }
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(colors.border))
    }
}

@Composable
private fun Icon(vector: ImageVector, tint: Color) {
    Image(
        painter = rememberVectorPainter(vector),
        contentDescription = null,
        colorFilter = ColorFilter.tint(tint),
        modifier = Modifier.size(24.dp),
    )
}

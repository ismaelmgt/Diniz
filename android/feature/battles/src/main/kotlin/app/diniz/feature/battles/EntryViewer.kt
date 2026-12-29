package app.diniz.feature.battles

import androidx.compose.runtime.Composable
import app.diniz.core.domain.tr
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.diniz.core.domain.AuraGiftSession
import app.diniz.core.designsystem.component.WorkViewer

/** Participations en plein écran ; le bouton Aura sert de vote. */
@Composable
internal fun EntryViewer(state: BattlesState, gifts: AuraGiftSession, onIntent: (BattlesIntent) -> Unit) {
    val giftState by gifts.state.collectAsStateWithLifecycle()
    WorkViewer(
        works = state.detail?.entries.orEmpty().map { it.work },
        startId = state.viewerEntryId,
        gifts = giftState,
        onGive = { work, points -> gifts.stage(work, points, state.watched[work.id] ?: 0.0) },
        onUndo = gifts::undo,
        onProgress = { id, ratio -> onIntent(BattlesIntent.Progress(id, ratio)) },
        onClose = { onIntent(BattlesIntent.CloseViewer) },
        onShow = { onIntent(BattlesIntent.Shown(it)) },
        why = tr("Participation à une battle : anonyme jusqu'à la clôture, dans un ordre différent pour chaque personne."),
        onFull = gifts::remindFull,
        onRefreshMine = gifts::refresh,
    )
}

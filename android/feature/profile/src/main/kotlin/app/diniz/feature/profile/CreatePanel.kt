package app.diniz.feature.profile

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.diniz.core.designsystem.component.DinizBottomPanel
import app.diniz.core.designsystem.component.DinizLayer
import app.diniz.core.designsystem.component.LocalLive
import app.diniz.core.designsystem.genese.GenesisFullScreen
import app.diniz.core.designsystem.genese.LocalGenesis
import app.diniz.core.designsystem.genese.StoryCreator
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.tr

/** Ce que le « + » du profil crée. */
private enum class Creation { PUBLICATION, STORY, LIVE }

/**
 * Le « + » du profil : « Créer », comme sur la maquette (Une publication · Une story · Un direct), puis ce qu'on a choisi
 * en plein écran. Sans stories (hors connexion), il ouvre la publication directement. « Un direct » : seulement quand
 * les directs sont allumés dans cette version de l'app ([LocalLive]).
 */
@Composable
internal fun CreateFlow(onPublication: () -> Unit, content: @Composable (open: () -> Unit) -> Unit) {
    val genesis = LocalGenesis.current
    val live = LocalLive.current
    var isChoosing by remember { mutableStateOf(false) }
    // Gardé à la rotation : un direct (ou une story) en cours retrouve son écran au lieu de continuer sans lui.
    var opened by rememberSaveable { mutableStateOf<Creation?>(null) }
    content { if (genesis == null) onPublication() else isChoosing = true }
    if (isChoosing) {
        CreatePanel(showsLive = live != null, onDismiss = { isChoosing = false }) { picked ->
            isChoosing = false
            if (picked == Creation.PUBLICATION) onPublication() else opened = picked
        }
    }
    when (opened) {
        Creation.STORY -> if (genesis != null) GenesisFullScreen(onDismiss = { opened = null }, layer = DinizLayer.WORK) {
            StoryCreator(genesis) { opened = null }
        }
        Creation.LIVE -> if (live != null) GenesisFullScreen(onDismiss = { opened = null }, layer = DinizLayer.WORK) {
            live.Host { opened = null }
        }
        else -> Unit
    }
}

@Composable
private fun CreatePanel(showsLive: Boolean, onDismiss: () -> Unit, onPick: (Creation) -> Unit) {
    val colors = DinizTheme.colors
    val shape = RoundedCornerShape(14.dp)
    DinizBottomPanel(onDismiss = onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.md + 2.dp), modifier = Modifier.padding(top = DinizSpacing.md)) {
            BasicText(
                tr("Créer"),
                style = DinizTextStyles.ui(22.sp, FontWeight.Bold).copy(color = colors.textPrimary),
                modifier = Modifier.semantics { heading() },
            )
            Column(Modifier.fillMaxWidth().clip(shape).background(colors.surface, shape).border(1.dp, colors.border, shape)) {
                CreateRow({ GridIcon() }, tr("Une publication"), tr("Une œuvre sur ton profil et dans les fils"), divided = false) {
                    onPick(Creation.PUBLICATION)
                }
                CreateRow({ StoryIcon() }, tr("Une story"), tr("Visible 24 h par tes abonnés, en haut de leurs Messages"), divided = true) {
                    onPick(Creation.STORY)
                }
                if (showsLive) {
                    CreateRow({ LiveIcon() }, tr("Un direct"), tr("Filme ton atelier en direct pour tes abonnés"), divided = true) {
                        onPick(Creation.LIVE)
                    }
                }
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onDismiss),
            ) {
                BasicText(tr("Annuler"), style = DinizTextStyles.ui(16.sp, FontWeight.Medium).copy(color = colors.textPrimary))
            }
        }
    }
}

@Composable
private fun CreateRow(icon: @Composable () -> Unit, title: String, detail: String, divided: Boolean, onClick: () -> Unit) {
    val colors = DinizTheme.colors
    Column {
        if (divided) Box(Modifier.fillMaxWidth().padding(start = DinizSpacing.lg).height(1.dp).background(colors.border))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = DinizSpacing.lg),
        ) {
            Box(Modifier.size(20.dp)) { icon() }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                BasicText(title, style = DinizTextStyles.ui(16.sp).copy(color = colors.textPrimary))
                BasicText(detail, style = DinizTextStyles.ui(12.sp).copy(color = colors.textSecondary))
            }
        }
    }
}

/** Quatre carrés arrondis : une publication (la grille du profil). */
@Composable
private fun GridIcon() {
    val color = DinizTheme.colors.textSecondary
    Canvas(Modifier.size(20.dp)) {
        val pad = 2.5.dp.toPx()
        val gap = 2.5.dp.toPx()
        val cell = (size.width - pad * 2 - gap) / 2
        for (row in 0..1) for (col in 0..1) {
            drawRoundRect(
                color, Offset(pad + col * (cell + gap), pad + row * (cell + gap)), Size(cell, cell),
                CornerRadius(1.8.dp.toPx()), style = Stroke(1.8.dp.toPx()),
            )
        }
    }
}

/** Un rond en pointillés : une story. */
@Composable
private fun StoryIcon() {
    val color = DinizTheme.colors.textSecondary
    Canvas(Modifier.size(20.dp)) {
        val width = 1.8.dp.toPx()
        drawCircle(
            color, radius = size.minDimension / 2 - 3.dp.toPx() - width / 2,
            style = Stroke(width, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.6.dp.toPx()))),
        )
    }
}

/** Un point rouge et ses ondes : un direct. */
@Composable
private fun LiveIcon() {
    val color = DinizTheme.colors.live
    Canvas(Modifier.size(20.dp)) {
        drawCircle(color, radius = 2.75.dp.toPx())
        listOf(0.5f, 0.95f).forEach { scale ->
            val r = size.minDimension / 2 * scale
            val topLeft = Offset(center.x - r, center.y - r)
            // Une onde à gauche, la même tournée à droite.
            listOf(135f, -45f).forEach { start ->
                drawArc(color, start, 90f, false, topLeft, Size(r * 2, r * 2), style = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round))
            }
        }
    }
}

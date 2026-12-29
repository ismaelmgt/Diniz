package app.diniz.core.designsystem.genese

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.domain.Person
import app.diniz.core.domain.Work
import app.diniz.core.domain.tr
import app.diniz.core.domain.trPlural

/**
 * « 5 stories · voir la naissance » sous une œuvre publiée qui a des stories : un toucher ouvre toute sa naissance dans
 * le lecteur, avec son antériorité prouvée. Rien sans stories, ni hors connexion.
 */
@Composable
fun WorkBirthLine(work: Work, modifier: Modifier = Modifier) {
    val genesis = LocalGenesis.current ?: return
    if (work.genesisFragments <= 0) return
    var isWatching by remember { mutableStateOf(false) }
    val line = "${trPlural("%1\$d stories", "%1\$d story", work.genesisFragments)} · ${tr("voir la naissance")}"
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier.heightIn(min = 28.dp).alpha(0.9f).clickable(role = Role.Button) { isWatching = true },
    ) {
        // Un rond en pointillés : une story.
        Canvas(Modifier.size(13.dp)) {
            val width = 1.4.dp.toPx()
            drawCircle(
                Color.White, radius = size.minDimension / 2 - width / 2, center = Offset(size.width / 2, size.height / 2),
                style = Stroke(width, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 1.8.dp.toPx()))),
            )
        }
        BasicText(
            line, maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.Medium)
                .copy(color = Color.White, shadow = Shadow(Color.Black.copy(alpha = 0.6f), blurRadius = 6f)),
        )
    }
    if (isWatching) {
        GenesisFullScreen(onDismiss = { isWatching = false }) {
            GenesisViewer(
                genesis,
                GenesisSource.Work(work.id, Person(work.creatorHandle, work.creatorName, work.creatorAvatarUrl)),
            ) { isWatching = false }
        }
    }
}

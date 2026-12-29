package app.diniz.core.designsystem.genese

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.diniz.core.designsystem.component.DinizBottomPanel
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.tr
import app.diniz.core.domain.trPlural
import kotlinx.coroutines.launch

/**
 * « Raconter sa naissance » : depuis le panneau de mon œuvre publiée, je choisis l'œuvre en cours dont elle est née ;
 * ses stories s'y attachent pour toujours, et ceux qui suivaient la naissance sont prévenus.
 */
@Composable
fun GenesisAttachSheet(center: GenesisCenter, workId: String, onDismiss: () -> Unit) {
    val colors = DinizTheme.colors
    val scope = rememberCoroutineScope()
    var attaching by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(center) {
        center.message = null
        center.loadMine()
    }
    DinizBottomPanel(onDismiss = onDismiss, scrollable = true) {
        Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.lg), modifier = Modifier.padding(vertical = DinizSpacing.md)) {
            BasicText(
                tr("Raconter sa naissance"),
                style = DinizTextStyles.ui(DinizFontSize.workTitle, FontWeight.SemiBold).copy(color = colors.textPrimary),
                modifier = Modifier.semantics { heading() },
            )
            BasicText(
                tr("Choisis l'œuvre en cours dont elle est née : ses stories datées s'y accrochent pour toujours, et prouvent que tu la créais avant tout le monde."),
                style = DinizTextStyles.ui(14.sp).copy(color = colors.textSecondary),
            )
            val open = center.openGeneses
            if (open.isEmpty()) {
                BasicText(
                    tr("Aucune œuvre en cours. Publie des stories depuis Messages pendant que tu crées."),
                    style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textMuted),
                )
            }
            open.forEach { genesis ->
                val enabled = attaching == null && genesis.fragments > 0
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).alpha(if (enabled || attaching == genesis.id) 1f else 0.5f)
                        .background(colors.surface, RoundedCornerShape(14.dp))
                        .clickable(enabled = enabled, role = Role.Button) {
                            attaching = genesis.id
                            scope.launch {
                                val done = center.attach(genesis.id, workId)
                                attaching = null
                                if (done) onDismiss()
                            }
                        }
                        .padding(DinizSpacing.lg),
                ) {
                    BasicText(
                        genesis.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = DinizTextStyles.oeuvre(20.sp).copy(color = colors.textPrimary), modifier = Modifier.weight(1f),
                    )
                    if (attaching == genesis.id) {
                        StorySpinner(colors.textSecondary, Modifier.size(16.dp))
                    } else {
                        BasicText(
                            trPlural("%1\$d stories", "%1\$d story", genesis.fragments),
                            style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary),
                        )
                    }
                }
            }
            center.message?.let {
                BasicText(it, style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary))
            }
        }
    }
}

/** Un petit anneau qui tourne : quelque chose est en route (une story qui part, une naissance qui s'attache). */
@Composable
internal fun StorySpinner(color: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier) {
    val turn = androidx.compose.animation.core.rememberInfiniteTransition(label = "spinner")
    val angle by turn.animateFloat(
        0f, 360f,
        androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(900, easing = androidx.compose.animation.core.LinearEasing)),
        label = "angle",
    )
    androidx.compose.foundation.Canvas(modifier.semantics { contentDescription = tr("Chargement") }) {
        drawArc(
            color, angle, 270f, false,
            style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round),
        )
    }
}

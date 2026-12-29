package app.diniz.core.designsystem.component

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.tr

/** Un choix d'un [DinizChoicePanel] : sa phrase, un détail en gris, son icône s'il en a une, et ce qu'il fait. */
data class DinizChoice(
    val title: String,
    val icon: ImageVector? = null,
    val detail: String? = null,
    val destructive: Boolean = false,
    val action: () -> Unit,
)

/**
 * Un choix parmi quelques actions, à la place des menus du système (comme `DinizChoiceSheet` sur l'iPhone) : ce qu'on
 * fait en titre, une ligne par choix (son icône s'il en a une, sa phrase, un détail en gris), puis Annuler. Toucher un
 * choix referme le panneau.
 */
@Composable
fun DinizChoicePanel(
    title: String,
    choices: List<DinizChoice>,
    onDismiss: () -> Unit,
    header: @Composable () -> Unit = {},
) {
    val colors = DinizTheme.colors
    DinizBottomPanel(onDismiss = onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.lg), modifier = Modifier.padding(top = DinizSpacing.md)) {
            header()
            BasicText(
                title,
                style = DinizTextStyles.ui(22.sp, FontWeight.Bold).copy(color = colors.textPrimary, letterSpacing = (-0.4).sp),
            )
            val shape = RoundedCornerShape(14.dp)
            Column(
                Modifier.fillMaxWidth().clip(shape).background(colors.surface).border(1.dp, colors.border, shape),
            ) {
                choices.forEachIndexed { index, choice ->
                    if (index > 0) Box(Modifier.padding(start = DinizSpacing.lg).fillMaxWidth().height(1.dp).background(colors.border))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .clickable(role = Role.Button) {
                                onDismiss()
                                choice.action()
                            }
                            .padding(horizontal = DinizSpacing.lg, vertical = DinizSpacing.sm),
                    ) {
                        val tint = if (choice.destructive) colors.live else colors.textSecondary
                        choice.icon?.let {
                            Image(
                                rememberVectorPainter(it), contentDescription = null,
                                colorFilter = ColorFilter.tint(tint), modifier = Modifier.width(24.dp).size(20.dp),
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            BasicText(
                                choice.title,
                                style = DinizTextStyles.ui(DinizFontSize.bodyLarge)
                                    .copy(color = if (choice.destructive) colors.live else colors.textPrimary),
                            )
                            choice.detail?.takeIf { it.isNotEmpty() }?.let {
                                BasicText(it, style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textMuted))
                            }
                        }
                    }
                }
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onDismiss),
            ) {
                BasicText(tr("Annuler"), style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.Medium).copy(color = colors.textPrimary))
            }
        }
    }
}

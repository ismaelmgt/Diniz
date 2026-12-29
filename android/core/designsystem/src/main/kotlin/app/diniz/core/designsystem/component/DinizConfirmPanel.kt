package app.diniz.core.designsystem.component

import androidx.compose.foundation.Image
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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

/** Une conséquence : une icône en trait et une phrase. */
data class DinizConfirmLine(val icon: ImageVector, val text: String)

/**
 * Une confirmation DINIZ, à la place des alertes du système : un panneau qui monte du bas, avec ce qui va se passer en
 * titre, ses conséquences ligne par ligne (chacune son icône), l'action en grand (rouge si elle efface), puis Annuler.
 * [showsCancel] à `false` : une simple explication, refermée par son seul bouton.
 */
@Composable
fun DinizConfirmPanel(
    title: String,
    lines: List<DinizConfirmLine>,
    action: String,
    destructive: Boolean = false,
    showsCancel: Boolean = true,
    onConfirm: () -> Unit = {},
    onDismiss: () -> Unit,
    layer: DinizLayer = DinizLayer.TRANSIENT,
    header: @Composable () -> Unit = {},
) {
    val colors = DinizTheme.colors
    DinizBottomPanel(onDismiss = onDismiss, layer = layer) {
        Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.lg), modifier = Modifier.padding(top = DinizSpacing.md)) {
            header()
            BasicText(
                title,
                style = DinizTextStyles.ui(22.sp, FontWeight.Bold).copy(color = colors.textPrimary, letterSpacing = (-0.4).sp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.md)) {
                lines.forEach { line ->
                    Row(horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md)) {
                        Image(
                            rememberVectorPainter(line.icon), contentDescription = null,
                            colorFilter = ColorFilter.tint(colors.textSecondary), modifier = Modifier.padding(top = 1.dp).size(18.dp),
                        )
                        BasicText(line.text, style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textSecondary))
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.xs), modifier = Modifier.padding(top = DinizSpacing.sm)) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .background(if (destructive) colors.live else colors.textPrimary, RoundedCornerShape(26.dp))
                        .clickable(role = Role.Button) {
                            onDismiss()
                            onConfirm()
                        },
                ) {
                    BasicText(
                        action,
                        style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold)
                            .copy(color = if (destructive) Color.White else colors.onPrimary),
                    )
                }
                if (showsCancel) Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onDismiss),
                ) {
                    BasicText(tr("Annuler"), style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.Medium).copy(color = colors.textPrimary))
                }
            }
        }
    }
}

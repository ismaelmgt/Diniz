package app.diniz.core.designsystem.component

import androidx.compose.foundation.background
import app.diniz.core.domain.tr
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.diniz.core.designsystem.label.label
import app.diniz.core.designsystem.label.salonLabel
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.Work

/** Carte d'œuvre du fil : domaine, titre en serif italique, créateur, aura + et − séparées. */
@Composable
fun WorkCard(work: Work, onAura: () -> Unit, modifier: Modifier = Modifier) {
    val colors = DinizTheme.colors
    Column(modifier = modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = DinizSpacing.lg)) {
            Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm), modifier = Modifier.weight(1f)) {
                BasicText(work.domain.salonLabel.uppercase(), style = DinizTextStyles.label.copy(color = colors.textSecondary))
                BasicText(
                    work.title,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = DinizTextStyles.oeuvre(DinizFontSize.title).copy(color = colors.textPrimary),
                )
                BasicText(work.creatorName, style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary))
                Row(horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md), verticalAlignment = Alignment.CenterVertically) {
                    BasicText(
                        "+ ${work.aura.plus}",
                        style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.Bold).copy(color = colors.textPrimary),
                    )
                    BasicText("− ${work.aura.minus}", style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary))
                    if (work.aura.contested) {
                        BasicText(
                            tr("CONTESTÉ"),
                            style = DinizTextStyles.label.copy(color = colors.auraText),
                            modifier = Modifier
                                .border(1.dp, colors.aura)
                                .padding(horizontal = DinizSpacing.sm, vertical = 3.dp),
                        )
                    }
                }
            }
            AuraIconButton(onClick = onAura)
        }
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(colors.border))
    }
}

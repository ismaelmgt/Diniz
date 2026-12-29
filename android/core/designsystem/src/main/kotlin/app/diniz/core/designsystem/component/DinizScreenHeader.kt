package app.diniz.core.designsystem.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme

/** En-tête d'onglet : petite étiquette espacée (optionnelle), grand titre, actions à droite. */
@Composable
fun DinizScreenHeader(
    title: String,
    modifier: Modifier = Modifier,
    label: String? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val colors = DinizTheme.colors
    Column(
        verticalArrangement = Arrangement.spacedBy(DinizSpacing.xs),
        modifier = modifier
            .fillMaxWidth()
            .padding(start = DinizSpacing.xl, end = DinizSpacing.xl, top = DinizSpacing.md),
    ) {
        if (label != null) {
            BasicText(label.uppercase(), style = DinizTextStyles.label.copy(color = colors.textSecondary))
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            BasicText(
                title,
                style = DinizTextStyles.display.copy(color = colors.textPrimary),
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
            )
            trailing()
        }
    }
}

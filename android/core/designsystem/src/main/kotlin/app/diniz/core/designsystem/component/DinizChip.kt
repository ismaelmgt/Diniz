package app.diniz.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Box
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme

/** Filtre (domaines, catégories). Actif : plein, couleur du texte principal. Inactif : simple contour. */
@Composable
fun DinizChip(title: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = DinizTheme.colors
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .defaultMinSize(minHeight = 36.dp)
            .background(if (selected) colors.textPrimary else Color.Transparent, CircleShape)
            .border(1.dp, if (selected) Color.Transparent else colors.border, CircleShape)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .padding(horizontal = DinizSpacing.lg),
    ) {
        BasicText(
            text = title,
            style = DinizTextStyles.ui(
                DinizFontSize.body,
                if (selected) FontWeight.SemiBold else FontWeight.Normal,
            ).copy(color = if (selected) colors.onPrimary else colors.textPrimary),
        )
    }
}

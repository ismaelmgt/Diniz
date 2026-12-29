package app.diniz.core.designsystem.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme

/**
 * Bascule entre deux à quatre faces (Libre · Choisir un domaine).
 * Toute la surface de chaque option réagit au toucher, cadre compris, sur 44 dp de haut.
 */
@Composable
fun <T> DinizSwitch(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    modifier: Modifier = Modifier,
    badge: (T) -> Int = { 0 },
    onSelect: (T) -> Unit,
) {
    val colors = DinizTheme.colors
    Row(modifier.fillMaxWidth().background(colors.surface, RoundedCornerShape(12.dp))) {
        options.forEach { option ->
            val on = option == selected
            val fill by animateColorAsState(if (on) colors.textPrimary else Color.Transparent, label = "bascule")
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.weight(1f)
                    .selectable(selected = on, role = Role.Tab) { onSelect(option) }
                    .padding(3.dp)
                    .heightIn(min = 38.dp)
                    .fillMaxWidth()
                    .background(fill, RoundedCornerShape(9.dp)),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    BasicText(
                        label(option),
                        style = DinizTextStyles.ui(DinizFontSize.body, if (on) FontWeight.SemiBold else FontWeight.Normal)
                            .copy(color = if (on) colors.onPrimary else colors.textSecondary),
                    )
                    val count = badge(option)
                    if (count > 0) Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.heightIn(min = 18.dp).widthIn(min = 18.dp)
                            .background(if (on) colors.onPrimary else colors.textPrimary, CircleShape).padding(horizontal = 4.dp),
                    ) {
                        BasicText(
                            "$count",
                            style = DinizTextStyles.ui(DinizFontSize.label, FontWeight.Bold).copy(color = if (on) colors.textPrimary else colors.onPrimary),
                        )
                    }
                }
            }
        }
    }
}

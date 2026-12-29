package app.diniz.core.designsystem.component

import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.diniz.core.designsystem.label.label
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.FeedMode

/**
 * Les trois fils d'un onglet, en tête : Pour toi · Abonnements · Récent ; celui affiché est souligné. Le même en haut
 * de Général et d'Infinite.
 *
 * @param onMedia posé sur une œuvre en plein écran (texte blanc).
 */
@Composable
fun DinizModeTabs(selected: FeedMode, onMedia: Boolean = false, onSelect: (FeedMode) -> Unit) {
    val colors = DinizTheme.colors
    val active = if (onMedia) Color.White else colors.textPrimary
    val inactive = if (onMedia) Color.White.copy(alpha = 0.7f) else colors.textSecondary
    Row(
        horizontalArrangement = Arrangement.spacedBy(0.dp, Alignment.CenterHorizontally),
        modifier = Modifier.fillMaxWidth().padding(vertical = DinizSpacing.xs),
    ) {
        FeedMode.entries.forEach { mode ->
            val isSelected = mode == selected
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                // Chaque onglet se touche sur 48 dp de haut et une marge de côté, pas seulement sur son texte.
                modifier = Modifier.selectable(selected = isSelected, role = Role.Tab, onClick = { onSelect(mode) })
                    .heightIn(min = 48.dp).padding(horizontal = 8.dp, vertical = 10.dp).wrapContentHeight(Alignment.CenterVertically),
            ) {
                // Sur une œuvre, une ombre garde les mots lisibles ; le trait fait la largeur du mot (comme l'iPhone).
                val shade = if (onMedia) Shadow(Color.Black.copy(alpha = 0.4f), blurRadius = 12f) else null
                BasicText(
                    mode.label,
                    style = DinizTextStyles.ui(DinizFontSize.bodyLarge, if (isSelected) FontWeight.SemiBold else FontWeight.Normal)
                        .copy(color = if (isSelected) active else inactive, shadow = shade),
                    modifier = Modifier
                        .padding(bottom = 3.dp)
                        .drawBehind {
                            if (isSelected) {
                                drawRect(active, topLeft = Offset(0f, size.height), size = Size(size.width, 2.dp.toPx()))
                            }
                        },
                )
            }
        }
    }
}

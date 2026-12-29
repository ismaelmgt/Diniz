package app.diniz.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.diniz.core.designsystem.theme.DinizTheme

/** Interrupteur monochrome : plein quand il est allumé. */
@Composable
fun DinizToggle(on: Boolean, modifier: Modifier = Modifier) {
    val colors = DinizTheme.colors
    Box(
        contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
        modifier = modifier.size(width = 46.dp, height = 28.dp)
            .background(if (on) colors.textPrimary else colors.border, CircleShape).padding(3.dp),
    ) {
        Box(Modifier.size(22.dp).background(if (on) colors.onPrimary else colors.textMuted, CircleShape))
    }
}

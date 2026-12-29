package app.diniz.core.designsystem.component

import androidx.compose.foundation.border
import app.diniz.core.domain.tr
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme

/** Chargement en cours : texte discret, sans animation décorative. */
@Composable
fun DinizLoading(modifier: Modifier = Modifier) {
    Box(contentAlignment = Alignment.Center, modifier = modifier.fillMaxSize()) {
        BasicText(tr("Chargement…"), style = DinizTextStyles.ui(DinizFontSize.body).copy(color = DinizTheme.colors.textMuted))
    }
}

/** Échec de chargement : message court et bouton « Réessayer ». */
@Composable
fun DinizLoadFailure(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    val colors = DinizTheme.colors
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(DinizSpacing.md, Alignment.CenterVertically),
        modifier = modifier.fillMaxSize().padding(DinizSpacing.xxl),
    ) {
        BasicText(
            message,
            style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary, textAlign = TextAlign.Center),
        )
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .defaultMinSize(minHeight = 40.dp)
                .border(1.dp, colors.border, CircleShape)
                .clickable(role = Role.Button, onClick = onRetry)
                .padding(horizontal = DinizSpacing.lg),
        ) {
            BasicText(
                tr("Réessayer"),
                style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = colors.textPrimary),
            )
        }
    }
}

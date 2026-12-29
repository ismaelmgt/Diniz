package app.diniz.core.designsystem.component

import androidx.compose.foundation.background
import app.diniz.core.domain.tr
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.domain.AuraGiftState
import kotlin.math.abs

/**
 * Message du don qui vient d'être relâché : « + 3 à Léa M. · Annuler » (toute la pastille annule), ou un refus.
 * [onlyMessages] : rien que l'explication d'un échec, sans « Annuler » (les deux œuvres d'un duel côte à côte).
 */
@Composable
fun AuraUndoBanner(state: AuraGiftState, onUndo: () -> Unit, modifier: Modifier = Modifier, onlyMessages: Boolean = false) {
    val pill = modifier
        .background(Color.Black.copy(alpha = 0.55f), CircleShape)
    val pending = state.pending.takeUnless { onlyMessages }
    val message = state.message
    when {
        pending != null -> Row(
            horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
            modifier = pill
                .clickable(role = Role.Button, onClickLabel = tr("Annuler ce réglage"), onClick = onUndo)
                .padding(horizontal = DinizSpacing.lg, vertical = DinizSpacing.sm),
        ) {
            BasicText(
                if (pending.points == 0) tr("Aura reprise · %1\$s", pending.creatorName)
                else tr("%1\$s %2\$s à %3\$s", if (pending.points < 0) "−" else "+", abs(pending.points), pending.creatorName),
                style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = Color.White),
                // Un nom long se coupe ; « Annuler » reste toujours entier.
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (pending.points != 0) {
                BasicText("· " + tr("publique"), style = DinizTextStyles.ui(DinizFontSize.body).copy(color = Color.White.copy(alpha = 0.7f)))
            }
            BasicText(
                tr("Annuler"),
                style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = Color.White, textDecoration = TextDecoration.Underline),
            )
        }
        message != null -> BasicText(
            message,
            style = DinizTextStyles.ui(DinizFontSize.body).copy(color = Color.White, textAlign = TextAlign.Center),
            modifier = pill.padding(horizontal = DinizSpacing.lg, vertical = DinizSpacing.sm),
        )
    }
}

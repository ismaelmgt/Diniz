package app.diniz.core.designsystem.component

import androidx.compose.foundation.background
import app.diniz.core.domain.tr
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizGradient
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles

/** Bouton Aura rond, icône seule : porte le dégradé Aube du logo. */
@Composable
fun AuraIconButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(56.dp)
            .background(Brush.linearGradient(DinizGradient.aube), CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = tr("Donner de l'aura") },
    ) {
        AuraSparkle(size = 24.dp)
    }
}

/** Bouton Aura avec libellé : variante profonde du dégradé, texte blanc lisible. */
@Composable
fun AuraLabelButton(title: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(DinizSpacing.sm, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .background(Brush.linearGradient(DinizGradient.aubeTexte), CircleShape)
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        AuraSparkle(size = 18.dp)
        BasicText(
            title,
            style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = Color.White),
        )
    }
}

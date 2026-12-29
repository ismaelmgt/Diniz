package app.diniz.core.designsystem.component

import androidx.compose.foundation.BorderStroke
import app.diniz.core.domain.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles

/** Bouton « Suivre » du fil, posé sur une œuvre. */
data class FollowAction(val isFollowing: Boolean, val onToggle: () -> Unit, val isRequested: Boolean = false)

/** Pastille « Suivre » (plein blanc) / « Suivi » ou « Demandé » (contour), sur une œuvre en plein écran. */
@Composable
fun FollowButton(isFollowing: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, isRequested: Boolean = false) {
    val outlined = isFollowing || isRequested
    val shape = CircleShape
    val base = modifier
        .height(30.dp)
        .clickable(
            role = Role.Button,
            onClickLabel = if (isFollowing) tr("Se désabonner") else if (isRequested) tr("Retirer la demande") else tr("S'abonner"),
            onClick = onClick,
        )
        .defaultMinSize(minWidth = 64.dp)
    Box(
        contentAlignment = Alignment.Center,
        modifier = if (outlined) {
            base.border(BorderStroke(1.dp, Color.White.copy(alpha = 0.7f)), shape)
        } else {
            base.background(Color.White, shape)
        }.padding(horizontal = DinizSpacing.md),
    ) {
        BasicText(
            if (isFollowing) tr("Suivi") else if (isRequested) tr("Demandé") else tr("Suivre"),
            style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold)
                .copy(color = if (outlined) Color.White else Color.Black),
        )
    }
}

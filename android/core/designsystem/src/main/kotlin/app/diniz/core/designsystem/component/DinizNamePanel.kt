package app.diniz.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.tr

/**
 * Donner un nom (une collection…), comme `DinizNameSheet` sur l'iPhone : le titre, le champ déjà prêt à écrire,
 * l'action en grand, puis Annuler. Un glissé vers le bas referme d'abord le clavier, puis le panneau.
 * [onConfirm] reçoit le nom sans les espaces des bords ; jamais un nom vide.
 */
@Composable
fun DinizNamePanel(
    title: String,
    placeholder: String,
    action: String,
    initial: String = "",
    maxLength: Int = 60,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val colors = DinizTheme.colors
    var name by remember { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    val trimmed = name.trim()
    val confirm = {
        onDismiss()
        onConfirm(trimmed)
    }
    DinizBottomPanel(onDismiss = onDismiss) {
        // Le champ est prêt à écrire dès l'ouverture (dans la fenêtre du panneau, une fois le champ posé).
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
        Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.lg), modifier = Modifier.padding(top = DinizSpacing.md)) {
            BasicText(
                title,
                style = DinizTextStyles.ui(22.sp, FontWeight.Bold).copy(color = colors.textPrimary, letterSpacing = (-0.4).sp),
            )
            // Une majuscule en tête ; Entrée valide, comme le bouton.
            DinizTextField(
                name, { name = it.take(maxLength) }, placeholder, Modifier.focusRequester(focus), isName = true,
                onDone = { if (trimmed.isNotEmpty()) confirm() },
            )
            Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.xs), modifier = Modifier.padding(top = DinizSpacing.sm)) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .alpha(if (trimmed.isEmpty()) 0.35f else 1f)
                        .background(colors.textPrimary, RoundedCornerShape(26.dp))
                        .clickable(role = Role.Button, enabled = trimmed.isNotEmpty(), onClick = confirm),
                ) {
                    BasicText(action, style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = colors.onPrimary))
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onDismiss),
                ) {
                    BasicText(tr("Annuler"), style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.Medium).copy(color = colors.textPrimary))
                }
            }
        }
    }
}

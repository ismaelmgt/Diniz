package app.diniz.core.designsystem.component

import app.diniz.core.domain.CreditDraft
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.diniz.core.designsystem.creation.CreationFlow
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizRadius
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.ArtDomain
import app.diniz.core.domain.MediaUpload

const val WORK_TEXT_LIMIT = 2200

/**
 * Création d'une publication en plein écran : choisir (carrousel jusqu'à [maxMedia], photos et vidéos mêlées),
 * éditer (format, cadre, coupe, son), publier (texte, domaine en option).
 * Utilisée pour publier une œuvre, et pour envoyer sa participation à une battle (un seul média).
 */
@Composable
fun WorkSubmissionForm(
    heading: String,
    domains: List<ArtDomain>,
    actionTitle: String,
    isSending: Boolean,
    message: String?,
    onSubmit: (ArtDomain?, String, List<MediaUpload>) -> Unit,
    onDismiss: () -> Unit,
    maxMedia: Int = 1,
    /** Publication d'une œuvre avec ses crédits (@personne · rôle) ; remplace [onSubmit] quand il est fourni. */
    onPublish: ((ArtDomain?, String, List<MediaUpload>, List<CreditDraft>) -> Unit)? = null,
) {
    CreationFlow(
        heading, domains, actionTitle, isSending, message, maxMedia,
        allowsCredits = onPublish != null,
        onSubmit = { domain, text, media, credits -> onPublish?.invoke(domain, text, media, credits) ?: onSubmit(domain, text, media) },
        onDismiss = onDismiss,
    )
}

/** Zone de texte sur plusieurs lignes (texte d'une publication). */
@Composable
fun DinizTextArea(value: String, onValueChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier) {
    val colors = DinizTheme.colors
    val style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        textStyle = style,
        cursorBrush = SolidColor(colors.textPrimary),
        modifier = modifier.fillMaxWidth().heightIn(min = 120.dp)
            .background(colors.surface, RoundedCornerShape(DinizRadius.md))
            .border(1.dp, colors.border, RoundedCornerShape(DinizRadius.md))
            .padding(DinizSpacing.md)
            .semantics { contentDescription = placeholder },
        decorationBox = { inner ->
            Box {
                if (value.isEmpty()) BasicText(placeholder, style = style.copy(color = colors.textMuted))
                inner()
            }
        },
    )
}


package app.diniz.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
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
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme

/** Briques de formulaire : un libellé discret, un champ de texte. */

@Composable
fun Label(text: String, modifier: Modifier = Modifier) {
    BasicText(text, modifier = modifier, style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = DinizTheme.colors.textSecondary))
}

/** Un champ de texte sur fond de carte ; [placeholder] se lit tant qu'il est vide. */
@Composable
fun Field(value: String, onChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier, minLines: Int = 1) {
    val colors = DinizTheme.colors
    val style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary)
    BasicTextField(
        value = value,
        onValueChange = onChange,
        textStyle = style,
        cursorBrush = SolidColor(colors.textPrimary),
        minLines = minLines,
        modifier = modifier.fillMaxWidth().background(colors.surface, RoundedCornerShape(12.dp)).padding(12.dp)
            .semantics { contentDescription = placeholder },
        decorationBox = { inner ->
            Box {
                if (value.isEmpty()) BasicText(placeholder, style = style.copy(color = colors.textMuted))
                inner()
            }
        },
    )
}

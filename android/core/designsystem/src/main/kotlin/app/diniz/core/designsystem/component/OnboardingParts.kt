package app.diniz.core.designsystem.component

import androidx.compose.animation.animateColorAsState
import app.diniz.core.domain.tr
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.diniz.core.designsystem.theme.paragraph
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme

/** Rôle d'un champ du parcours d'accueil. */
/** CODE : un code à recopier (code de secours) ; ni nom, ni identifiant. */
/** EMAIL : une adresse e-mail ; ONE_TIME_CODE : le code à 6 chiffres reçu par e-mail (pavé numérique). */
enum class LineFieldKind { NAME, USERNAME, PASSWORD, CODE, EMAIL, ONE_TIME_CODE }

/** Champ du parcours d'accueil : grand texte, simple filet dessous, préfixe facultatif (« @ »). */
@Composable
fun DinizLineField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    focusRequester: FocusRequester,
    modifier: Modifier = Modifier,
    prefix: String? = null,
    kind: LineFieldKind = LineFieldKind.NAME,
    onDone: () -> Unit = {},
) {
    val colors = DinizTheme.colors
    var focused by remember { mutableStateOf(false) }
    // Mot de passe montré en clair (l'œil) ; masqué par défaut.
    var revealed by remember { mutableStateOf(false) }
    val line by animateColorAsState(if (focused) colors.textPrimary else colors.border, label = "filet")
    val style = DinizTextStyles.ui(24.sp, FontWeight.SemiBold).copy(color = colors.textPrimary)
    Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm), modifier = modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (prefix != null) {
                BasicText(prefix, style = style.copy(color = if (value.isEmpty()) colors.textMuted else colors.textPrimary))
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                // Un nom tapé part du côté où il commence ; un identifiant, un mot de passe ou un code restent collés à gauche.
                textStyle = if (kind == LineFieldKind.NAME) style.paragraph() else style,
                cursorBrush = SolidColor(colors.textPrimary),
                visualTransformation = if (kind == LineFieldKind.PASSWORD && !revealed) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = KeyboardOptions(
                    capitalization = if (kind == LineFieldKind.NAME) KeyboardCapitalization.Words else KeyboardCapitalization.None,
                    autoCorrectEnabled = kind == LineFieldKind.NAME,
                    keyboardType = when (kind) {
                        LineFieldKind.PASSWORD -> KeyboardType.Password
                        LineFieldKind.USERNAME -> KeyboardType.Ascii
                        LineFieldKind.NAME -> KeyboardType.Text
                        LineFieldKind.CODE -> KeyboardType.Ascii
                        LineFieldKind.EMAIL -> KeyboardType.Email
                        LineFieldKind.ONE_TIME_CODE -> KeyboardType.NumberPassword
                    },
                    imeAction = ImeAction.Next,
                ),
                keyboardActions = KeyboardActions(onNext = { onDone() }),
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focusRequester)
                    .onFocusChanged { focused = it.isFocused }
                    .semantics { contentDescription = placeholder },
                decorationBox = { inner ->
                    Box {
                        if (value.isEmpty()) BasicText(placeholder, style = style.copy(color = colors.textMuted))
                        inner()
                    }
                },
            )
            if (kind == LineFieldKind.PASSWORD) {
                // L'œil : montrer ou masquer le mot de passe tapé, sans quitter le champ.
                val label = if (revealed) tr("Masquer le mot de passe") else tr("Afficher le mot de passe")
                Image(
                    rememberVectorPainter(if (revealed) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility),
                    contentDescription = label,
                    colorFilter = ColorFilter.tint(colors.textSecondary),
                    modifier = Modifier
                        .size(44.dp)
                        .clickable(role = Role.Button, onClickLabel = label) {
                            revealed = !revealed
                            runCatching { focusRequester.requestFocus() }
                        }
                        .padding(10.dp),
                )
            }
        }
        Box(Modifier.fillMaxWidth().height(if (focused) 2.dp else 1.dp).background(line))
    }
}

/** Avancement du parcours : un segment par étape, les étapes faites en plein. */
@Composable
fun StepProgress(current: Int, total: Int, modifier: Modifier = Modifier) {
    val colors = DinizTheme.colors
    Row(
        horizontalArrangement = Arrangement.spacedBy(DinizSpacing.xs),
        modifier = modifier.fillMaxWidth().semantics { contentDescription = tr("Étape %1\$s sur %2\$s", current, total) },
    ) {
        repeat(total) { index ->
            Box(Modifier.weight(1f).height(3.dp).background(if (index < current) colors.textPrimary else colors.border, CircleShape))
        }
    }
}

const val PASSWORD_MIN = 10

/** Jauge du mot de passe : longueur minimale, puis solidité (longueur, phrase, variété). */
@Composable
fun PasswordStrength(password: String, modifier: Modifier = Modifier) {
    val colors = DinizTheme.colors
    val variety = listOf(password.contains(' '), password.any(Char::isDigit), password.any(Char::isUpperCase)).count { it }
    val level = when {
        password.length >= PASSWORD_MIN && (password.length >= 16 || variety >= 2) -> 3
        password.length >= PASSWORD_MIN -> 2
        password.isNotEmpty() -> 1
        else -> 0
    }
    val missing = PASSWORD_MIN - password.length
    val hint = when {
        password.isEmpty() -> tr("10 caractères au moins. Une phrase marche bien.")
        missing == 1 -> tr("Encore 1 caractère")
        missing > 1 -> tr("Encore %1\$s caractères", missing)
        level == 3 -> tr("Solide")
        else -> tr("Correct. Plus long, il sera plus solide.")
    }
    Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm), modifier = modifier) {
        Row(horizontalArrangement = Arrangement.spacedBy(DinizSpacing.xs), modifier = Modifier.fillMaxWidth()) {
            repeat(3) { index ->
                Box(Modifier.weight(1f).height(3.dp).background(if (index < level) colors.textPrimary else colors.border, CircleShape))
            }
        }
        BasicText(hint, style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary))
    }
}

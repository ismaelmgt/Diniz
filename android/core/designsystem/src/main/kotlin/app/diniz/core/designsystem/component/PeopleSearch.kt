package app.diniz.core.designsystem.component

import app.diniz.core.domain.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.Person
import kotlinx.coroutines.delay

/** Recherche de comptes fournie une fois par l'app (à la racine) : chaque champ « personne » s'en sert. */
fun interface PeopleSearch {
    suspend fun find(query: String): List<Person>
}

val LocalPeopleSearch = staticCompositionLocalOf { PeopleSearch { emptyList() } }

/**
 * Champ « personne » : on tape un nom ou un @identifiant, DINIZ propose les comptes qui correspondent.
 * Le champ garde l'identifiant choisi (sans @).
 */
@Composable
fun PersonField(handle: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, placeholder: String = tr("Nom ou @identifiant")) {
    val colors = DinizTheme.colors
    val search = LocalPeopleSearch.current
    val focusManager = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    var people by remember { mutableStateOf(emptyList<Person>()) }
    LaunchedEffect(handle, focused) {
        val query = handle.trim()
        if (!focused || query.isEmpty()) {
            people = emptyList()
            return@LaunchedEffect
        }
        delay(200)
        val found = search.find(query)
        // Rien à proposer si la saisie est déjà exactement l'identifiant trouvé.
        people = if (found.size == 1 && found[0].handle == query.lowercase().removePrefix("@")) emptyList() else found
    }
    val style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary)
    Column(modifier.fillMaxWidth().background(colors.surface, RoundedCornerShape(12.dp))) {
        BasicTextField(
            value = handle,
            onValueChange = { onChange(it.take(31)) },
            textStyle = style,
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
            cursorBrush = SolidColor(colors.textPrimary),
            modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }.padding(12.dp)
                .semantics { contentDescription = placeholder },
            decorationBox = { inner ->
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    BasicText("@", style = style.copy(color = colors.textMuted))
                    Box {
                        if (handle.isEmpty()) BasicText(placeholder, style = style.copy(color = colors.textMuted))
                        inner()
                    }
                }
            },
        )
        people.forEach { person ->
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.border))
            Row(
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth().clickable(role = Role.Button) {
                    onChange(person.handle)
                    people = emptyList()
                    focusManager.clearFocus()
                }.padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                DinizAvatar(person.avatarUrl, person.displayName, 30.dp)
                Column {
                    BasicText(person.displayName, style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.Medium).copy(color = colors.textPrimary))
                    BasicText("@${person.handle}", style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary))
                }
            }
        }
    }
}

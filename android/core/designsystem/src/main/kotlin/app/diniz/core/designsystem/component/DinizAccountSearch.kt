package app.diniz.core.designsystem.component

import android.content.Context
import app.diniz.core.domain.tr
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.Person
import kotlinx.coroutines.delay

/** Face d'un compte qu'on visite : ses œuvres et son aura, ou ses fils de l'Infinite. */
enum class ProfileFace { PUBLIC, ECHOES }

/**
 * Ouvre la page d'un compte, d'où qu'on vienne (fil, crédits, messages, recherche).
 * Fournie une fois par l'app : son propre nom ouvre l'onglet Profil, un autre ouvre la page de visite.
 */
fun interface ProfileOpener {
    fun open(handle: String, face: ProfileFace)
}

val LocalOpenProfile = staticCompositionLocalOf { ProfileOpener { _, _ -> } }

/** Comptes ouverts depuis la recherche, gardés sur l'appareil (les 8 derniers). */
private object RecentAccounts {
    private fun prefs(context: Context) = context.getSharedPreferences("diniz.search", Context.MODE_PRIVATE)

    fun load(context: Context): List<Person> =
        prefs(context).getString("recent", "").orEmpty().lines().filter { it.isNotBlank() }.mapNotNull { line ->
            val parts = line.split('\t')
            if (parts.size >= 2) Person(parts[0], parts[1], parts.getOrNull(2)?.takeIf { it.isNotEmpty() }) else null
        }

    fun add(context: Context, person: Person) {
        val list = (listOf(person) + load(context).filter { it.handle != person.handle }).take(8)
        prefs(context).edit().putString("recent", list.joinToString("\n") { "${it.handle}\t${it.displayName.replace('\t', ' ')}\t${it.avatarUrl.orEmpty()}" }).apply()
    }
}

/**
 * La loupe : chercher un compte par nom ou @identifiant, et retrouver ceux qu'on a ouverts récemment. [header] : ce qui
 * se pose au-dessus de la recherche (le thème d'un défi, par exemple).
 */
@Composable
fun DinizAccountSearch(onPick: (Person) -> Unit, onDismiss: () -> Unit, header: @Composable () -> Unit = {}) {
    val colors = DinizTheme.colors
    val context = LocalContext.current
    val search = LocalPeopleSearch.current
    var query by remember { mutableStateOf("") }
    var found by remember { mutableStateOf(emptyList<Person>()) }
    var searched by remember { mutableStateOf(false) }
    val recents = remember { RecentAccounts.load(context) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(query) {
        val text = query.trim()
        if (text.isEmpty()) {
            found = emptyList(); searched = false
            return@LaunchedEffect
        }
        delay(200)
        found = search.find(text)
        searched = true
    }
    val pick: (Person) -> Unit = { person ->
        RecentAccounts.add(context, person)
        onPick(person)
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        // Une recherche : refermée après une minute dehors.
        DinizLayerEffect(DinizLayer.TRANSIENT, onDismiss)
        Column(
            Modifier.fillMaxSize().background(colors.background).systemBarsPadding().imePadding().dismissKeyboardOnSwipeDown()
                .padding(horizontal = DinizSpacing.xl).padding(top = DinizSpacing.md),
            verticalArrangement = Arrangement.spacedBy(DinizSpacing.md),
        ) {
            header()
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DinizSpacing.sm),
                    modifier = Modifier.weight(1f).heightIn(min = 46.dp).background(colors.surface, RoundedCornerShape(12.dp)).padding(horizontal = DinizSpacing.md),
                ) {
                    Image(rememberVectorPainter(Icons.Filled.Search), null, colorFilter = ColorFilter.tint(colors.textSecondary), modifier = Modifier.size(18.dp))
                    val style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary)
                    BasicTextField(
                        query, { query = it.take(40) }, textStyle = style, singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Search),
                        cursorBrush = SolidColor(colors.textPrimary),
                        modifier = Modifier.weight(1f).focusRequester(focus).semantics { contentDescription = tr("Rechercher un compte") },
                        decorationBox = { inner ->
                            Box {
                                if (query.isEmpty()) BasicText(tr("Nom ou @identifiant"), style = style.copy(color = colors.textMuted))
                                inner()
                            }
                        },
                    )
                }
                BasicText(
                    tr("Annuler"), style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary),
                    modifier = Modifier.clickable(role = Role.Button, onClick = onDismiss).padding(vertical = 10.dp),
                )
            }
            Column(Modifier.verticalScroll(rememberScrollState())) {
                val section: @Composable (String) -> Unit = {
                    BasicText(it, style = DinizTextStyles.ui(DinizFontSize.label, FontWeight.Medium).copy(color = colors.textMuted, letterSpacing = DinizFontSize.label * 0.18f), modifier = Modifier.padding(vertical = 8.dp))
                }
                if (query.isBlank()) {
                    if (recents.isNotEmpty()) {
                        section(tr("RÉCENTS"))
                        recents.forEach { AccountRow(it) { pick(it) } }
                    }
                } else {
                    section(tr("COMPTES"))
                    found.forEach { AccountRow(it) { pick(it) } }
                    if (searched && found.isEmpty()) BasicText(
                        tr("Aucun compte ne correspond à « %1\$s ».", query), style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary),
                        modifier = Modifier.padding(vertical = DinizSpacing.md),
                    )
                }
                BasicText(
                    tr("On cherche par nom ou @identifiant. Un compte privé apparaît ; son contenu reste réservé à ses abonnés."),
                    style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary),
                    modifier = Modifier.padding(top = DinizSpacing.lg),
                )
            }
        }
    }
}

@Composable
private fun AccountRow(person: Person, onClick: () -> Unit) {
    val colors = DinizTheme.colors
    Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md), modifier = Modifier.padding(vertical = 10.dp)) {
            DinizAvatar(person.avatarUrl, person.displayName, 44.dp)
            Column {
                BasicText(person.displayName, style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = colors.textPrimary))
                BasicText("@${person.handle}", style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary))
            }
        }
        Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.border))
    }
}

/** Bouton loupe des en-têtes : ouvre la recherche de comptes, puis le compte choisi. */
@Composable
fun DinizSearchButton() {
    val colors = DinizTheme.colors
    val openProfile = LocalOpenProfile.current
    var searching by remember { mutableStateOf(false) }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(44.dp).clickable(role = Role.Button, onClickLabel = tr("Rechercher un compte")) { searching = true },
    ) {
        Image(rememberVectorPainter(Icons.Filled.Search), tr("Rechercher un compte"), colorFilter = ColorFilter.tint(colors.textPrimary), modifier = Modifier.size(26.dp))
    }
    if (searching) DinizAccountSearch(
        onPick = { person ->
            searching = false
            openProfile.open(person.handle, ProfileFace.PUBLIC)
        },
        onDismiss = { searching = false },
    )
}

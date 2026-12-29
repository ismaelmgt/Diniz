package app.diniz.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.sp
import app.diniz.core.domain.trPlural
import app.diniz.core.designsystem.i18n.localPattern
import app.diniz.core.domain.tr
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.diniz.core.designsystem.label.label
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.PalmaresItem
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val dayMonth = localPattern("dMMM")

/** Ligne de palmarès : rang, thème, type d'événement et domaine. Réutilisable en widget. */
@Composable
fun PalmaresRow(item: PalmaresItem, modifier: Modifier = Modifier) {
    val colors = DinizTheme.colors
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(DinizSpacing.lg),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(vertical = DinizSpacing.md),
        ) {
            BasicText(
                "${item.rank}",
                style = DinizTextStyles.ui(DinizFontSize.title, FontWeight.Bold)
                    .copy(color = if (item.rank == 1) colors.auraText else colors.textPrimary),
                modifier = Modifier.width(32.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.xs), modifier = Modifier.weight(1f)) {
                BasicText(
                    item.theme,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = colors.textPrimary),
                )
                val kind = if (item.kind == PalmaresItem.Kind.CALL) tr("Appel à œuvres") else tr("Battle")
                val place = if (item.rank == 1) "1er" else "${item.rank}e"
                BasicText(
                    tr("%1\$s · %2\$s · %3\$s sur %4\$s", kind, item.domain.label, place, item.entriesCount),
                    maxLines = 1,
                    style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary),
                )
            }
            BasicText(
                dayMonth.format(item.endedAt.atZone(ZoneId.systemDefault())),
                style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textMuted),
            )
        }
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(colors.border))
    }
}

/**
 * Le palmarès d'un profil, compact : en tête PALMARÈS (et « Tout voir › » s'il y a plus de [limit] résultats), le
 * bilan, puis les [limit] meilleurs résultats seulement, pour ne pas repousser l'atelier hors de l'écran. « Tout voir »
 * ouvre la liste entière, du plus récent au plus ancien.
 */
@Composable
fun PalmaresSection(items: List<PalmaresItem>, modifier: Modifier = Modifier, limit: Int = 3) {
    val colors = DinizTheme.colors
    var showingAll by remember { mutableStateOf(false) }
    // Les meilleurs d'abord (le rang), et à rang égal le plus récent.
    val best = remember(items, limit) { items.sortedWith(compareBy<PalmaresItem> { it.rank }.thenByDescending { it.endedAt }).take(limit) }
    val summary = palmaresSummary(items)
    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicText(
                tr("Palmarès").uppercase(),
                style = DinizTextStyles.label.copy(color = colors.textSecondary),
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            if (items.size > limit) {
                BasicText(
                    tr("Tout voir ›"),
                    style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.Medium).copy(color = colors.textPrimary),
                    modifier = Modifier.heightIn(min = 32.dp).clickable(role = Role.Button) { showingAll = true }
                        .wrapContentHeight(Alignment.CenterVertically),
                )
            }
        }
        BasicText(
            summary,
            style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textMuted),
            modifier = Modifier.padding(top = 2.dp, bottom = DinizSpacing.xs),
        )
        best.forEach { PalmaresRow(it) }
    }
    if (showingAll) PalmaresAllPanel(items, summary) { showingAll = false }
}

/** « 2 victoires · 3 podiums · 5 résultats » : rang 1 pour une victoire, rang 3 ou mieux pour un podium. */
private fun palmaresSummary(items: List<PalmaresItem>): String {
    val wins = items.count { it.rank == 1 }
    val podiums = items.count { it.rank <= 3 }
    val parts = mutableListOf<String>()
    if (wins > 0) parts += trPlural("%1\$d victoires", "%1\$d victoire", wins)
    if (podiums > 0) parts += trPlural("%1\$d podiums", "%1\$d podium", podiums)
    parts += trPlural("%1\$d résultats", "%1\$d résultat", items.size)
    return parts.joinToString(" · ")
}

/** Le palmarès entier, du plus récent au plus ancien. */
@Composable
private fun PalmaresAllPanel(items: List<PalmaresItem>, summary: String, onClose: () -> Unit) {
    val colors = DinizTheme.colors
    val sorted = remember(items) { items.sortedByDescending { it.endedAt } }
    DinizBottomPanel(onDismiss = onClose, layer = DinizLayer.READING) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = DinizSpacing.sm)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                BasicText(
                    tr("Palmarès"),
                    style = DinizTextStyles.ui((DinizFontSize.bodyLarge.value + 2).sp, FontWeight.SemiBold).copy(color = colors.textPrimary),
                    modifier = Modifier.semantics { heading() },
                )
                BasicText(summary, style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary))
            }
            BasicText(
                tr("Fermer"),
                style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textSecondary),
                modifier = Modifier.heightIn(min = 44.dp).clickable(role = Role.Button, onClick = onClose)
                    .wrapContentHeight(Alignment.CenterVertically),
            )
        }
        LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth()) {
            items(sorted, key = { it.kind.name + it.eventId }) { PalmaresRow(it) }
        }
    }
}

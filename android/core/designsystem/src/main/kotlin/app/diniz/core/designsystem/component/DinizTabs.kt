package app.diniz.core.designsystem.component

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme

/** Onglet réduit à son icône, calé à droite (mes enregistrements sur mon profil) ; [label] est lu par les lecteurs d'écran. */
data class DinizIconTab<T>(val option: T, val icon: ImageVector, val selectedIcon: ImageVector, val label: String)

/**
 * Onglets soulignés, discrets : rien de rempli, un trait sous l'onglet affiché
 * (Public · Infinite · Mentions). Toute la hauteur de chaque onglet réagit au toucher.
 * Un dernier onglet peut n'être qu'une icône, tout à droite ([iconTab]).
 */
@Composable
fun <T> DinizTabs(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    inset: Dp = 0.dp,
    iconTab: DinizIconTab<T>? = null,
    onSelect: (T) -> Unit,
) {
    val colors = DinizTheme.colors
    val body = DinizTextStyles.ui(DinizFontSize.bodyLarge)
    BoxWithConstraints {
        // Comme l'iPhone : un onglet tient sur une ligne, même dans une langue aux mots longs (« Erwähnungen ») ;
        // les mots rétrécissent un peu (jusqu'à 0,7) et l'icône de droite garde toujours sa place.
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val taken = with(density) { (inset * 2 + DinizSpacing.xl * (options.size - 1) + if (iconTab != null) IconTabWidth + DinizSpacing.xl else 0.dp).toPx() }
        val needed = options.sumOf { measurer.measure(label(it), body.copy(fontWeight = FontWeight.SemiBold), maxLines = 1).size.width }.coerceAtLeast(1)
        val fit = (constraints.maxWidth - taken) / needed
        val size = body.fontSize * (if (fit >= 1f) 1f else (fit * 0.98f).coerceAtLeast(0.7f))
        Column {
            Row(Modifier.fillMaxWidth().padding(horizontal = inset), horizontalArrangement = Arrangement.spacedBy(DinizSpacing.xl)) {
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(DinizSpacing.xl), verticalAlignment = Alignment.Bottom) {
                    options.forEach { option ->
                        val on = option == selected
                        Column(
                            Modifier.width(IntrinsicSize.Max).selectable(selected = on, role = Role.Tab) { onSelect(option) },
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            BasicText(
                                label(option),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = body.copy(
                                    fontSize = size,
                                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (on) colors.textPrimary else colors.textMuted,
                                ),
                                modifier = Modifier.padding(vertical = 11.dp),
                            )
                            Box(Modifier.fillMaxWidth().height(2.dp).background(if (on) colors.textPrimary else Color.Transparent))
                        }
                    }
                }
                if (iconTab != null) {
                    val on = iconTab.option == selected
                    Column(
                        Modifier.width(IconTabWidth)
                            .selectable(selected = on, role = Role.Tab) { onSelect(iconTab.option) }
                            .semantics { contentDescription = iconTab.label },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Image(
                            rememberVectorPainter(if (on) iconTab.selectedIcon else iconTab.icon), null,
                            colorFilter = ColorFilter.tint(if (on) colors.textPrimary else colors.textMuted),
                            modifier = Modifier.padding(vertical = 10.dp, horizontal = 4.dp).size(22.dp),
                        )
                        Box(Modifier.fillMaxWidth().height(2.dp).background(if (on) colors.textPrimary else Color.Transparent))
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.border))
        }
    }
}

/** L'icône (22) et ses marges. */
private val IconTabWidth = 30.dp

package app.diniz.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/**
 * Des jours en cartes, en une rangée qui défile : le jour de la semaine en court, le numéro dessous ; la carte choisie
 * pleine. Le jour d'une publication programmée (studio, en blanc sur noir). La rangée s'ouvre sur le jour choisi.
 */
@Composable
fun DinizDayCards(
    days: List<LocalDate>,
    selected: LocalDate?,
    onSelect: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    ink: Color = DinizTheme.colors.textPrimary,
    selectedInk: Color = DinizTheme.colors.onPrimary,
    selectedFill: Color = DinizTheme.colors.textPrimary,
    outline: Color = DinizTheme.colors.border,
) {
    val state = rememberLazyListState()
    // Le jour choisi à l'écran (avec un ou deux jours avant lui), et à nouveau quand la liste change (autre mois).
    LaunchedEffect(days.firstOrNull(), days.size) {
        val index = days.indexOf(selected)
        state.scrollToItem(if (index > 2) index - 2 else 0)
    }
    LazyRow(state = state, contentPadding = contentPadding, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = modifier) {
        items(days.size) { k ->
            val value = days[k]
            val on = value == selected
            Column(
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                modifier = Modifier.size(46.dp, 62.dp).clip(RoundedCornerShape(12.dp))
                    .background(if (on) selectedFill else Color.Transparent)
                    .border(1.dp, if (on) Color.Transparent else outline, RoundedCornerShape(12.dp))
                    .semantics(mergeDescendants = true) { this.selected = on }
                    .clickable(role = Role.Button) { onSelect(value) },
            ) {
                val color = if (on) selectedInk else ink
                BasicText(value.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()), style = DinizTextStyles.ui(12.sp).copy(color = color))
                BasicText("${value.dayOfMonth}", style = DinizTextStyles.ui(18.sp, FontWeight.SemiBold).copy(color = color))
            }
        }
    }
}

package app.diniz.core.designsystem.component

import androidx.compose.foundation.horizontalScroll
import app.diniz.core.domain.tr
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.diniz.core.designsystem.label.label
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.domain.ArtDomain

/** Rangée défilante de filtres de domaine. `null` = « Tous ». */
@Composable
fun DomainChipRow(
    domains: List<ArtDomain>,
    selection: ArtDomain?,
    includesAll: Boolean,
    onSelect: (ArtDomain?) -> Unit,
    modifier: Modifier = Modifier,
    /** Libellé de la pastille « aucun domaine » : « Tous » pour un filtre, « Libre » pour une publication. */
    allLabel: String = tr("Tous"),
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(DinizSpacing.sm),
        modifier = modifier
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = DinizSpacing.xl),
    ) {
        if (includesAll) {
            DinizChip(allLabel, selected = selection == null, onClick = { onSelect(null) })
        }
        domains.forEach { domain ->
            DinizChip(domain.label, selected = selection == domain, onClick = { onSelect(domain) })
        }
    }
}

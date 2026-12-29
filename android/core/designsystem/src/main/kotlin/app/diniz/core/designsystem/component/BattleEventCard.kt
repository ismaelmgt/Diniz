package app.diniz.core.designsystem.component

import androidx.compose.foundation.background
import app.diniz.core.domain.trPlural
import app.diniz.core.domain.tr
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizGradient
import app.diniz.core.designsystem.theme.DinizRadius
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import java.time.Instant

/** Style du badge d'une carte d'événement : dégradé aura (battle) ou monochrome (appel à œuvres, palmarès). */
enum class EventBadgeStyle { AURA, PLAIN }

/** Carte d'événement d'un salon : badge, thème, ligne de détail. Carrousel du salon ; réutilisable en widget. */
@Composable
fun EventCard(badge: String, style: EventBadgeStyle, theme: String, detail: String, modifier: Modifier = Modifier) {
    val colors = DinizTheme.colors
    val shape = RoundedCornerShape(DinizRadius.md)
    Column(
        verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm),
        modifier = modifier
            .width(220.dp)
            .height(140.dp)
            .background(colors.surface, shape)
            .border(1.dp, colors.border, shape)
            .padding(DinizSpacing.lg),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(DinizSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .then(
                    if (style == EventBadgeStyle.AURA) {
                        Modifier.background(Brush.horizontalGradient(DinizGradient.aubeTexte), CircleShape)
                    } else {
                        Modifier.background(colors.textPrimary, CircleShape)
                    },
                )
                .padding(horizontal = DinizSpacing.sm, vertical = 4.dp),
        ) {
            if (style == EventBadgeStyle.AURA) AuraSparkle(size = 10.dp)
            BasicText(
                badge,
                style = DinizTextStyles.ui(DinizFontSize.label, FontWeight.SemiBold).copy(
                    color = if (style == EventBadgeStyle.AURA) Color.White else colors.onPrimary,
                    letterSpacing = 1.sp,
                ),
            )
        }
        Spacer(modifier = Modifier.weight(1f))
        BasicText(
            theme,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            style = DinizTextStyles.ui(DinizFontSize.workTitle, FontWeight.SemiBold).copy(color = colors.textPrimary),
        )
        BasicText(
            detail,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary),
        )
    }
}

/** Battle en cours d'un salon. */
@Composable
fun BattleEventCard(theme: String, endsAt: Instant, creators: Int, works: Int, modifier: Modifier = Modifier) {
    EventCard(
        badge = tr("BATTLE · %1\$s", remainingLabel(endsAt)),
        style = EventBadgeStyle.AURA,
        theme = theme,
        detail = trPlural("%1\$d créateurs", "%1\$d créateur", creators) + " · " + trPlural("%1\$d œuvres", "%1\$d œuvre", works),
        modifier = modifier,
    )
}

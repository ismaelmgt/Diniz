package app.diniz.core.designsystem.component

import androidx.compose.foundation.background
import app.diniz.core.domain.tr
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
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
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.domain.BattleTag
import java.time.Duration
import java.time.Instant

/** Bandeau posé sur une participation de battle : thème et temps restant. */
@Composable
fun BattleBanner(tag: BattleTag, modifier: Modifier = Modifier) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(DinizSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .background(Brush.horizontalGradient(DinizGradient.aubeTexte), CircleShape)
            .padding(horizontal = DinizSpacing.md, vertical = 6.dp),
    ) {
        AuraSparkle(size = 12.dp)
        BasicText(
            // Un duel de l'arène n'a pas de thème : « BATTLE · 23 H ».
            if (tag.theme.isEmpty()) tr("BATTLE · %1\$s", remainingLabel(tag.endsAt))
            else tr("BATTLE · %1\$s · %2\$s", tag.theme.uppercase(), remainingLabel(tag.endsAt)),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = DinizTextStyles.ui(DinizFontSize.label, FontWeight.SemiBold).copy(color = Color.White, letterSpacing = 1.sp),
        )
    }
}

/** « 31 H », « 45 MIN » ou « CLÔTURÉE ». */
fun remainingLabel(until: Instant, now: Instant = Instant.now()): String {
    val left = Duration.between(now, until)
    if (left.isNegative || left.isZero) return tr("CLÔTURÉE")
    val hours = left.toHours()
    return if (hours >= 1) "$hours H" else tr("%1\$s MIN", maxOf(1, left.toMinutes()))
}

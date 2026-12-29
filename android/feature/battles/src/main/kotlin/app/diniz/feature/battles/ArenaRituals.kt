package app.diniz.feature.battles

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.diniz.core.designsystem.component.DinizBottomPanel
import app.diniz.core.designsystem.label.label
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.Battle
import app.diniz.core.domain.BattleEntry
import app.diniz.core.domain.tr
import java.time.Instant

/** Mon œuvre entre en battle : je vois l'œuvre d'en face (sans son nom), je la laisse, ou je la retire avant le vote. */
@Composable
internal fun ArenaAnnouncedSheet(battle: Battle, isSending: Boolean, onIntent: (BattlesIntent) -> Unit) {
    val colors = DinizTheme.colors
    val mine = battle.entries.firstOrNull { it.mine }
    val other = battle.entries.firstOrNull { !it.mine }
    // « Le vote ouvre dans 58 min, pour 24 h » ; une fois l'heure passée, « Le vote est ouvert ».
    val left = DuelClock.left(battle.voteStartsAt ?: Instant.now())
    val voteLine = if (left == null) tr("Le vote est ouvert, pour 24 h. Les noms restent cachés jusqu'au résultat.")
    else tr("Le vote ouvre dans %1\$s, pour 24 h. Les noms restent cachés jusqu'au résultat.", left)
    DinizBottomPanel(onDismiss = { onIntent(BattlesIntent.KeepAnnounced) }) {
        Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.lg), modifier = Modifier.padding(top = DinizSpacing.md)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BasicText(
                    battle.domain.label.uppercase(),
                    style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.SemiBold).copy(color = colors.textSecondary, letterSpacing = 2.4.sp),
                )
                val title = mine?.work?.title?.takeIf { it.isNotEmpty() } ?: tr("sans titre")
                BasicText(
                    buildAnnotatedString {
                        append(tr("Ton œuvre "))
                        withStyle(SpanStyle(fontFamily = DinizTextStyles.oeuvre(26.sp).fontFamily, fontWeight = FontWeight.Normal, fontSize = 26.sp)) { append(title) }
                        append(tr(" entre en battle"))
                    },
                    maxLines = 3, overflow = TextOverflow.Ellipsis,
                    style = DinizTextStyles.ui(24.sp, FontWeight.Bold).copy(color = colors.textPrimary),
                    modifier = Modifier.semantics { heading() },
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DinizSpacing.sm)) {
                Cover(mine, tr("Ton œuvre"), Modifier.weight(1f))
                BasicText(tr("contre"), style = DinizTextStyles.oeuvre(22.sp).copy(color = colors.textSecondary))
                Cover(other, tr("Une œuvre de ton niveau"), Modifier.weight(1f))
            }
            Column(
                verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm),
                modifier = Modifier.fillMaxWidth().background(colors.surfaceRaised, RoundedCornerShape(14.dp)).padding(DinizSpacing.md),
            ) {
                Line(Icons.Outlined.Schedule, voteLine)
                Line(Icons.Outlined.VerifiedUser, tr("Une défaite ne s'affiche nulle part. Une victoire s'ajoute à ton profil."))
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(14.dp)).background(colors.textPrimary)
                        .clickable(role = Role.Button) { onIntent(BattlesIntent.KeepAnnounced) },
                ) {
                    BasicText(tr("Laisser en battle"), style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = colors.onPrimary))
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .clickable(enabled = !isSending, role = Role.Button) { onIntent(BattlesIntent.WithdrawAnnounced) },
                ) {
                    BasicText(tr("Retirer cette œuvre"), style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary))
                }
            }
        }
    }
}

@Composable
private fun Cover(entry: BattleEntry?, caption: String, modifier: Modifier) {
    val colors = DinizTheme.colors
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(14.dp)).background(colors.surfaceRaised)) {
            if (entry != null) EntryCover(entry.work, Modifier.fillMaxSize())
        }
        BasicText(caption, style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.SemiBold).copy(color = colors.textPrimary))
    }
}

@Composable
private fun Line(icon: ImageVector, text: String) {
    val colors = DinizTheme.colors
    Row(horizontalArrangement = Arrangement.spacedBy(DinizSpacing.sm)) {
        Image(rememberVectorPainter(icon), null, colorFilter = ColorFilter.tint(colors.textPrimary), modifier = Modifier.padding(top = 1.dp).size(18.dp))
        BasicText(text, style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textPrimary))
    }
}

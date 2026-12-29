package app.diniz.core.designsystem.component

import androidx.compose.foundation.Canvas
import app.diniz.core.domain.tr
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.diniz.core.designsystem.label.icon
import app.diniz.core.designsystem.label.label
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizGradient
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.DomainAura

/** Les paliers d'aura (règle du serveur) : de 1 à 12 dans chaque domaine. */
object DinizAuraScale {
    const val PALIERS = 12

    /** Le domaine où l'aura est la plus haute (palier, puis chiffre) ; null sans aura. */
    fun best(auras: List<DomainAura>): DomainAura? = auras.maxWithOrNull(compareBy({ it.palier }, { it.score }))
}

/**
 * La photo entourée de l'anneau d'aura : douze crans, un par palier ; les crans atteints en améthyste, les autres en gris.
 * Tous les profils l'ont, avec ou sans aura.
 */
@Composable
fun DinizAuraRing(url: String?, name: String, size: Dp, palier: Int, modifier: Modifier = Modifier) {
    val colors = DinizTheme.colors
    val stroke = maxOf(2.2.dp, size * 0.045f)
    val gap = size * 0.08f
    val side = size + (gap + stroke) * 2
    val aube = Brush.linearGradient(DinizGradient.aubeTexte)
    val empty = SolidColor(colors.border)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.size(side).semantics {
            contentDescription = if (palier > 0) tr("%1\$s, palier %2\$s sur %3\$s", name, palier, DinizAuraScale.PALIERS) else name
        },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val width = stroke.toPx()
            val inset = width / 2
            val arc = Size(this.size.width - width, this.size.height - width)
            val span = 360f / DinizAuraScale.PALIERS
            repeat(DinizAuraScale.PALIERS) { index ->
                drawArc(
                    brush = if (index < palier) aube else empty,
                    startAngle = -90f + index * span + span * 0.14f,
                    sweepAngle = span * 0.72f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arc,
                    style = Stroke(width = width, cap = StrokeCap.Round),
                )
            }
        }
        DinizAvatar(url, name, size)
    }
}

/** L'aura en une ligne, sous l'identifiant : « ✦ 7 en Photo · palier 8 sur 12 », ou « Pas encore d'aura ». */
@Composable
fun DinizAuraLine(auras: List<DomainAura>, modifier: Modifier = Modifier) {
    val colors = DinizTheme.colors
    val best = DinizAuraScale.best(auras)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = modifier) {
        AuraSparkle(11.dp, brush = SolidColor(if (best == null) colors.textMuted else colors.auraText))
        BasicText(
            buildAnnotatedString {
                if (best != null) {
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = colors.textPrimary)) { append("${best.score}") }
                    append(tr(" en %1\$s · palier %2\$s sur %3\$s", best.domain.label, best.palier, DinizAuraScale.PALIERS))
                } else {
                    append(tr("Pas encore d'aura"))
                }
            },
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = DinizTextStyles.ui(DinizFontSize.body).copy(color = if (best == null) colors.textMuted else colors.textSecondary),
        )
        BasicText("›", style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textMuted))
    }
}

/** Le détail de l'aura, domaine par domaine : le palier en crans, le chiffre, pairs et public ; et d'où vient l'aura. */
@Composable
fun DinizAuraPanel(name: String, url: String?, auras: List<DomainAura>, isMine: Boolean, onDismiss: () -> Unit) {
    val colors = DinizTheme.colors
    val best = DinizAuraScale.best(auras)
    DinizBottomPanel(onDismiss = onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm), modifier = Modifier.padding(top = DinizSpacing.sm)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md)) {
                DinizAuraRing(url, name, 44.dp, best?.palier ?: 0)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    BasicText(if (isMine) tr("Mon aura") else tr("L'aura de %1\$s", name), style = DinizTextStyles.ui(18.sp, FontWeight.Bold).copy(color = colors.textPrimary))
                    BasicText(
                        best?.let { tr("Palier le plus haut : %1\$s sur %2\$s, en %3\$s", it.palier, DinizAuraScale.PALIERS, it.domain.label) } ?: tr("Pas encore d'aura"),
                        style = DinizTextStyles.ui(13.sp).copy(color = colors.textSecondary),
                    )
                }
            }
            auras.sortedWith(compareByDescending<DomainAura> { it.palier }.thenByDescending { it.score }).forEach { AuraRow(it) }
            val source = if (isMine) tr("Ton aura naît des dons reçus sur tes œuvres, domaine par domaine.") else tr("L'aura vient des dons reçus sur ses œuvres, domaine par domaine.")
            val tail = if (auras.isEmpty() && isMine) tr(" Choisis un domaine en publiant pour allumer le premier cran.")
            else tr(" « Pairs » : l'aura donnée par d'autres créateurs ; « Public » : celle des autres membres.")
            BasicText(source + tail, style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textMuted), modifier = Modifier.padding(top = DinizSpacing.sm))
        }
    }
}

@Composable
private fun AuraRow(aura: DomainAura) {
    val colors = DinizTheme.colors
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md),
            modifier = Modifier.padding(vertical = DinizSpacing.sm),
        ) {
            Box(Modifier.size(40.dp).background(colors.surfaceRaised, CircleShape), contentAlignment = Alignment.Center) {
                Image(rememberVectorPainter(aura.domain.icon), null, colorFilter = ColorFilter.tint(colors.textPrimary), modifier = Modifier.size(18.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BasicText(
                    buildAnnotatedString {
                        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = colors.textPrimary)) { append(aura.domain.label) }
                        append(tr(" · palier %1\$s sur %2\$s", aura.palier, DinizAuraScale.PALIERS))
                    },
                    style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary),
                )
                Row(Modifier.widthIn(max = 180.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    repeat(DinizAuraScale.PALIERS) { index ->
                        Box(
                            Modifier.weight(1f).height(4.dp)
                                .background(if (index < aura.palier) colors.auraText else colors.border, RoundedCornerShape(2.dp)),
                        )
                    }
                }
                BasicText(
                    buildAnnotatedString {
                        append(tr("Pairs "))
                        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = colors.textPrimary)) { append(aura.peers.lowercase()) }
                        append(tr(" · Public "))
                        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = colors.textPrimary)) { append(aura.publicLevel.lowercase()) }
                    },
                    style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                AuraSparkle(14.dp, brush = SolidColor(colors.auraText))
                BasicText("${aura.score}", style = DinizTextStyles.oeuvre(30.sp).copy(color = colors.textPrimary))
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border))
    }
}

package app.diniz.core.designsystem.component

import app.diniz.core.designsystem.theme.thumbnailUrl

import androidx.compose.foundation.Image
import app.diniz.core.domain.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizRadius
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.MediaKind
import app.diniz.core.domain.Work
import app.diniz.core.domain.WorkMedia
import coil3.compose.AsyncImage

/**
 * Ligne d'œuvre compacte : vignette, titre en serif, créateur, aura + et − séparées.
 * Bibliothèque d'un salon ; réutilisable en widget (profil, tableau de bord).
 */
@Composable
fun WorkRow(work: Work, modifier: Modifier = Modifier, rank: Int? = null) {
    val colors = DinizTheme.colors
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(DinizSpacing.lg),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(vertical = DinizSpacing.md),
        ) {
            if (rank != null) {
                BasicText(
                    "$rank",
                    style = DinizTextStyles.ui(DinizFontSize.workTitle, FontWeight.Bold).copy(color = colors.textPrimary),
                    modifier = Modifier.width(24.dp),
                )
            }
            WorkThumbnail(work.media)
            Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.xs), modifier = Modifier.weight(1f)) {
                BasicText(
                    work.title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = DinizTextStyles.oeuvre(DinizFontSize.workTitle).copy(color = colors.textPrimary),
                )
                BasicText(
                    work.creatorName,
                    maxLines = 1,
                    style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary),
                )
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(DinizSpacing.xs)) {
                Row(horizontalArrangement = Arrangement.spacedBy(DinizSpacing.sm), verticalAlignment = Alignment.CenterVertically) {
                    BasicText(
                        "+ ${work.aura.plus}",
                        style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.Bold).copy(color = colors.textPrimary),
                    )
                    BasicText("− ${work.aura.minus}", style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary))
                }
                if (work.aura.contested) {
                    BasicText(
                        tr("CONTESTÉ"),
                        style = DinizTextStyles.label.copy(color = colors.auraText, letterSpacing = 1.sp),
                        modifier = Modifier.border(1.dp, colors.aura).padding(horizontal = DinizSpacing.sm, vertical = 2.dp),
                    )
                }
            }
        }
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(colors.border))
    }
}

/** Vignette d'œuvre : image recadrée, ou couleur dominante et symbole lecture pour une vidéo. */
@Composable
fun WorkThumbnail(media: WorkMedia, modifier: Modifier = Modifier) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .width(56.dp)
            .height(72.dp)
            .clip(RoundedCornerShape(DinizRadius.sm))
            .background(parseHexColor(media.dominantColorHex) ?: DinizTheme.colors.surfaceRaised),
    ) {
        if (media.kind == MediaKind.IMAGE) {
            AsyncImage(model = media.thumbnailUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Image(
                painter = rememberVectorPainter(Icons.Filled.PlayArrow),
                contentDescription = null,
                colorFilter = ColorFilter.tint(Color.White),
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

package app.diniz.core.designsystem.genese

import app.diniz.core.designsystem.theme.thumbnailUrl

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.diniz.core.designsystem.component.DinizAvatar
import app.diniz.core.designsystem.component.LocalLive
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.GenesisRailEntry
import app.diniz.core.domain.LiveStreamEntry
import app.diniz.core.domain.tr
import app.diniz.core.domain.trPlural
import coil3.compose.AsyncImage

/**
 * La rangée en haut de Messages : d'abord les directs en cours (contour rouge, « Direct »), puis les artistes que je
 * suis qui ont publié des stories (et les miennes) ; on en publie une depuis le « + » du profil. Des vignettes
 * verticales, pas des ronds, dont le contour est coupé en un arc par story. Rien quand il n'y a rien à montrer.
 */
@Composable
fun GenesisRail(modifier: Modifier = Modifier) {
    val center = LocalGenesis.current ?: return
    val streams = LocalStreams.current
    val liveScreens = LocalLive.current
    var watching by remember { mutableStateOf<GenesisRailEntry?>(null) }
    // L'identifiant du direct regardé, gardé à la rotation : son écran revient au lieu de le laisser tourner sans lui.
    var watchingLive by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(center) { center.loadRail() }
    // Les directs qui commencent ou finissent apparaissent d'eux-mêmes, tant que la rangée est à l'écran.
    if (liveScreens != null && streams != null) LaunchedEffect(streams) { streams.follow() }
    val lives = if (liveScreens != null) streams?.live.orEmpty().filter { !it.isMine } else emptyList()
    if (lives.isEmpty() && center.rail.isEmpty()) return
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md),
        // La pastille « Direct » dépasse du haut des vignettes.
        contentPadding = PaddingValues(start = DinizSpacing.xl, end = DinizSpacing.xl, top = 9.dp),
        modifier = modifier,
    ) {
        items(lives, key = { "live:${it.id}" }) { stream -> LiveCard(stream) { watchingLive = stream.id } }
        items(center.rail, key = { "story:${it.creator.handle}" }) { entry -> StoryCard(entry) { watching = entry } }
    }
    watching?.let { entry ->
        GenesisFullScreen(onDismiss = { watching = null }) {
            GenesisViewer(center, GenesisSource.Creator(entry.creator)) { watching = null }
        }
    }
    val streamId = watchingLive
    if (streamId != null && liveScreens != null) GenesisFullScreen(onDismiss = { watchingLive = null }) {
        liveScreens.Viewer(streamId) { watchingLive = null }
    }
}

private val CardShape = RoundedCornerShape(16.dp)

private fun firstName(name: String): String = name.split(" ").firstOrNull { it.isNotBlank() } ?: name

/** Un direct en cours : une image du direct (sa photo de profil en attendant), un contour rouge et « Direct ». */
@Composable
private fun LiveCard(stream: LiveStreamEntry, onClick: () -> Unit) {
    val colors = DinizTheme.colors
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.width(64.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .clearAndSetSemantics { role = Role.Button; contentDescription = tr("%1\$s est en direct", stream.creator.displayName) },
    ) {
        Box(contentAlignment = Alignment.TopCenter) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(64.dp, 92.dp).clip(CardShape).background(colors.surfaceRaised),
            ) {
                if (stream.creator.avatarUrl != null) {
                    AsyncImage(stream.creator.avatarUrl, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                } else {
                    DinizAvatar(null, stream.creator.displayName, 46.dp)
                }
                // Une image du direct, renouvelée toutes les dix secondes (sa photo dessous le temps qu'elle arrive).
                stream.snapshotUrl?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            }
            Box(Modifier.size(64.dp, 92.dp).border(2.5.dp, colors.live, CardShape))
            LiveTag(Modifier.offset(y = (-8).dp))
        }
        BasicText(
            firstName(stream.creator.displayName),
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.SemiBold).copy(color = colors.textPrimary),
        )
    }
}

@Composable
private fun StoryCard(entry: GenesisRailEntry, onClick: () -> Unit) {
    val colors = DinizTheme.colors
    val unseen = entry.unseen > 0
    val who = if (entry.isMe) tr("Ta story") else tr("Story de %1\$s", entry.creator.displayName)
    val label = if (unseen) "$who, ${trPlural("%1\$d à voir", "%1\$d à voir", entry.unseen)}" else who
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.width(64.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .clearAndSetSemantics { role = Role.Button; contentDescription = label },
    ) {
        Box {
            Box(Modifier.size(64.dp, 92.dp).clip(CardShape).background(colors.surfaceRaised)) {
                AsyncImage(entry.cover.posterUrl ?: entry.cover.thumbnailUrl, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            SegmentedBorder(entry.fragments, entry.fragments - entry.unseen, Modifier.size(64.dp, 92.dp))
        }
        BasicText(
            if (entry.isMe) tr("Toi") else firstName(entry.creator.displayName),
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = DinizTextStyles.ui(DinizFontSize.caption, if (unseen) FontWeight.SemiBold else FontWeight.Normal)
                .copy(color = if (unseen) colors.textPrimary else colors.textMuted),
        )
    }
}

/**
 * Le contour d'une vignette, coupé en autant d'arcs que de stories (douze au plus) : violets pour celles à voir, gris
 * pour celles déjà vues. Le nombre se lit dans le cadre, sans rien poser sur l'image.
 */
@Composable
private fun SegmentedBorder(total: Int, seen: Int, modifier: Modifier) {
    val colors = DinizTheme.colors
    val count = total.coerceIn(1, 12)
    val watched = seen.coerceIn(0, count)
    Canvas(modifier) {
        val width = (if (watched < count) 2.5.dp else 1.5.dp).toPx()
        val radius = 16.dp.toPx() - width / 2
        val outline = Path().apply {
            addRoundRect(RoundRect(width / 2, width / 2, size.width - width / 2, size.height - width / 2, CornerRadius(radius)))
        }
        val muted = colors.textMuted.copy(alpha = 0.45f)
        if (count == 1) {
            drawPath(outline, if (watched > 0) muted else colors.aura, style = Stroke(width))
            return@Canvas
        }
        val measure = PathMeasure().apply { setPath(outline, true) }
        val segment = measure.length / count
        // L'écart entre deux arcs, bouts arrondis compris (ils mangent la moitié de l'épaisseur de chaque côté).
        val gap = 6.5.dp.toPx() + width
        for (i in 0 until count) {
            val piece = Path()
            measure.getSegment(i * segment + gap / 2, (i + 1) * segment - gap / 2, piece, true)
            drawPath(piece, if (i < watched) muted else colors.aura, style = Stroke(width, cap = StrokeCap.Round))
        }
    }
}

/** La petite pastille « Direct », posée sur le haut d'une vignette ou d'une photo de profil. */
@Composable
internal fun LiveTag(modifier: Modifier = Modifier) {
    val colors = DinizTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier.height(18.dp)
            .border(2.dp, colors.background, CircleShape)
            .background(colors.live, CircleShape)
            .padding(horizontal = 7.dp),
    ) {
        Box(Modifier.size(5.dp).background(Color.White, CircleShape))
        BasicText(tr("Direct"), style = DinizTextStyles.ui(DinizFontSize.label, FontWeight.SemiBold).copy(color = Color.White))
    }
}

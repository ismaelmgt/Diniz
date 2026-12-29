package app.diniz.core.designsystem.component

import app.diniz.core.designsystem.theme.thumbnailUrl

import androidx.compose.material.icons.outlined.VisibilityOff
import app.diniz.core.domain.tr
import androidx.compose.ui.draw.blur
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import app.diniz.core.designsystem.theme.DinizRadius
import app.diniz.core.designsystem.label.label
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.MediaKind
import app.diniz.core.domain.Work
import coil3.compose.AsyncImage

/** Grille d'œuvres d'un atelier : trois colonnes, vignettes au format portrait. Réutilisable en widget. */
@Composable
fun WorkGrid(
    works: List<Work>,
    onOpen: (Work) -> Unit,
    modifier: Modifier = Modifier,
    onStats: ((Work) -> Unit)? = null,
    /** Œuvres épinglées en tête de l'atelier : un repère discret les signale. */
    pinned: List<String> = emptyList(),
    /** Épingler ou désépingler par un appui long, seulement dans mon propre atelier. */
    onPin: ((Work) -> Unit)? = null,
) {
    var pinning by remember { mutableStateOf<Work?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = modifier) {
        works.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                row.forEach { work ->
                    Cell(work, onOpen, onStats, work.id in pinned, if (onPin != null) ({ pinning = it }) else null, Modifier.weight(1f))
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
    pinning?.let { work ->
        DinizPinPanel(isPinned = work.id in pinned, onDismiss = { pinning = null }) { onPin?.invoke(work) }
    }
}

/**
 * L'appui long sur une vignette de mon profil (Public, Infinite) : « Épingler en haut » ou « Désépingler »,
 * en un mot. Le panneau se referme avant d'agir.
 */
@Composable
fun DinizPinPanel(isPinned: Boolean, onDismiss: () -> Unit, onToggle: () -> Unit) {
    DinizBottomPanel(onDismiss = onDismiss) {
        BasicText(
            if (isPinned) tr("Désépingler") else tr("Épingler en haut"),
            style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = DinizTheme.colors.textPrimary),
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .clickable(role = Role.Button) { onDismiss(); onToggle() }.padding(vertical = 12.dp),
        )
    }
}

/** Le repère d'une vignette épinglée, en haut à gauche : une épingle blanche dans un rond sombre. */
@Composable
fun DinizPinMark(modifier: Modifier = Modifier) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.padding(6.dp).size(22.dp)
            .background(Color.Black.copy(alpha = 0.45f), androidx.compose.foundation.shape.CircleShape)
            .semantics { contentDescription = tr("Épinglée") },
    ) {
        Image(rememberVectorPainter(Icons.Filled.PushPin), null, colorFilter = ColorFilter.tint(Color.White), modifier = Modifier.size(13.dp))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Cell(
    work: Work, onOpen: (Work) -> Unit, onStats: ((Work) -> Unit)?, isPinned: Boolean, onLongPress: ((Work) -> Unit)?, modifier: Modifier,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .aspectRatio(3f / 4f)
            .clipToBounds()
            .background(parseHexColor(work.media.dominantColorHex) ?: DinizTheme.colors.surfaceRaised)
            .combinedClickable(
                role = Role.Button,
                onLongClickLabel = if (onLongPress != null) (if (isPinned) tr("Désépingler") else tr("Épingler en haut")) else null,
                onLongClick = onLongPress?.let { { it(work) } },
            ) { onOpen(work) }
            .semantics { contentDescription = tr("%1\$s, %2\$s points d'aura", work.title, work.aura.plus) },
    ) {
        // Une œuvre sensible : floutée dans les grilles aussi (voile opaque là où Android ne sait pas flouter).
        val sensitive = work.warning != null
        Box(Modifier.fillMaxSize().then(if (sensitive) Modifier.blur(18.dp) else Modifier), contentAlignment = Alignment.Center) {
            if (work.habillage != null) {
                // Un morceau seul : on le reconnaît d'un coup d'œil, toujours le disque dans sa pochette (sa photo dessus),
                // quel que soit l'habillage de sa page.
                // Un fond clair : le disque noir s'y détache.
                Box(Modifier.fillMaxSize().background(Color(0xFFECE9E4)).padding(6.dp), contentAlignment = Alignment.Center) {
                    app.diniz.core.designsystem.studio.HabillageView(app.diniz.core.domain.Habillage.POCHETTE, null, work.media.thumbnailUrl, work.title, false)
                }
            } else if (work.media.kind == MediaKind.IMAGE) {
                AsyncImage(model = work.media.thumbnailUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                VideoThumbnail(work.media.thumbnailUrl)
            }
            if (sensitive && android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.S) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.92f)))
            }
        }
        if (sensitive) {
            androidx.compose.foundation.Image(
                androidx.compose.ui.graphics.vector.rememberVectorPainter(androidx.compose.material.icons.Icons.Outlined.VisibilityOff),
                tr("Contenu sensible"),
                colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Color.White),
                modifier = Modifier.size(22.dp),
            )
        }
        // L'aura d'abord, entière ; l'étiquette du domaine prend ce qui reste, sans la couvrir.
        Row(
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(DinizSpacing.xs),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
        ) {
            BasicText(
                "+ ${work.aura.plus}",
                style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.Bold)
                    .copy(color = Color.White, shadow = Shadow(Color.Black.copy(alpha = 0.6f), blurRadius = 6f)),
                maxLines = 1,
                modifier = Modifier.padding(end = DinizSpacing.xs),
            )
            // Étiquette discrète : le domaine de l'œuvre.
            work.domain?.let { domain ->
                BasicText(
                    domain.label,
                    style = DinizTextStyles.ui(DinizFontSize.label, FontWeight.SemiBold).copy(color = Color.White),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .background(Color.Black.copy(alpha = 0.45f), androidx.compose.foundation.shape.RoundedCornerShape(DinizRadius.pill))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
        }
        if (isPinned) {
            DinizPinMark(Modifier.align(Alignment.TopStart))
        } else if (work.gallery.size > 1) {
            Image(
                rememberVectorPainter(Icons.Filled.Collections), contentDescription = tr("%1\$s photos", work.gallery.size),
                colorFilter = ColorFilter.tint(Color.White), modifier = Modifier.align(Alignment.TopStart).padding(DinizSpacing.sm).size(16.dp),
            )
        }
        if (onStats != null) {
            // Petit bouton « statistiques », seulement dans mon propre atelier.
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(44.dp)
                    .clickable(role = Role.Button) { onStats(work) }
                    .semantics { contentDescription = tr("Statistiques de %1\$s", work.title) },
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(26.dp).background(Color.Black.copy(alpha = 0.45f), androidx.compose.foundation.shape.CircleShape),
                ) {
                    Image(
                        rememberVectorPainter(Icons.Filled.BarChart), null,
                        colorFilter = ColorFilter.tint(Color.White), modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
    }
}

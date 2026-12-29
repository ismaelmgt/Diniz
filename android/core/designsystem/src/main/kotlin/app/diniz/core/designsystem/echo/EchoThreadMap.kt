package app.diniz.core.designsystem.echo

import androidx.compose.foundation.Image
import app.diniz.core.domain.tr
import app.diniz.core.domain.trPlural
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.diniz.core.designsystem.component.DinizBottomPanel
import app.diniz.core.designsystem.component.DinizLoadFailure
import app.diniz.core.designsystem.component.DinizLoading
import app.diniz.core.designsystem.label.icon
import app.diniz.core.designsystem.label.label
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.EchoStep
import app.diniz.core.domain.EchoThread
import app.diniz.core.domain.EchoThreadNode

private val INDENT = 26.dp
private val ROW_HEIGHT = 76.dp
private val THUMB_WIDTH = 46.dp
private val THUMB_HEIGHT = 62.dp

/** La pastille du plan, en haut d'une œuvre de l'infini : elle ouvre l'arborescence du fil. */
@Composable
internal fun EchoMapPill(onMap: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier.size(38.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.42f)).border(1.dp, Color.White.copy(alpha = 0.12f), CircleShape)
            .clickable(role = Role.Button, onClickLabel = tr("Plan du fil"), onClick = onMap)
            .semantics { contentDescription = tr("Plan du fil") },
        contentAlignment = Alignment.Center,
    ) {
        Image(rememberVectorPainter(Icons.Outlined.AccountTree), null, colorFilter = ColorFilter.tint(Color.White), modifier = Modifier.size(17.dp))
    }
}

/**
 * Le plan d'un fil, en panneau par-dessus l'œuvre affichée : le départ, puis chaque chemin jusqu'au bout, en arbre.
 * Toucher une œuvre y va, le départ compris.
 */
@Composable
internal fun EchoThreadMap(workId: String, currentId: String?, onOpen: (String) -> Unit, onDismiss: () -> Unit) {
    val center = LocalEcho.current ?: return
    var thread by remember(workId) { mutableStateOf<EchoThread?>(null) }
    var failed by remember(workId) { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(workId, attempt) {
        failed = false
        runCatching { center.thread(workId) }.onSuccess { thread = it }.onFailure { failed = true }
    }
    val colors = DinizTheme.colors
    DinizBottomPanel(onDismiss = onDismiss) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                BasicText(tr("Plan du fil"), style = DinizTextStyles.ui(DinizFontSize.workTitle, FontWeight.Bold).copy(color = colors.textPrimary))
                thread?.let { found ->
                    found.nodes.firstOrNull()?.let { root ->
                        BasicText(summary(found, root.card.creatorName), style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary))
                    }
                }
            }
            Box(
                Modifier.size(44.dp).clickable(role = Role.Button, onClickLabel = tr("Fermer"), onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                Image(rememberVectorPainter(Icons.Filled.Close), null, colorFilter = ColorFilter.tint(colors.textPrimary), modifier = Modifier.size(20.dp))
            }
        }
        Spacer(Modifier.height(DinizSpacing.sm))
        val found = thread
        when {
            found != null -> Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                rows(found.nodes).forEach { row ->
                    MapRowView(row, isCurrent = row.node.id == currentId) {
                        onDismiss()
                        onOpen(row.node.id)
                    }
                }
            }
            failed -> Box(Modifier.fillMaxWidth().height(160.dp)) { DinizLoadFailure(tr("Impossible d'ouvrir le plan du fil"), onRetry = { attempt++ }) }
            else -> Box(Modifier.fillMaxWidth().height(160.dp)) { DinizLoading() }
        }
    }
}

@Composable
private fun MapRowView(row: MapRow, isCurrent: Boolean, onClick: () -> Unit) {
    val colors = DinizTheme.colors
    val line = colors.border
    Row(
        Modifier.fillMaxWidth().height(ROW_HEIGHT)
            .drawBehind {
                // Les traits de l'arbre : la ligne qui descend de l'œuvre continuée, le coude vers chaque suite, et les
                // lignes des chemins qui se poursuivent plus bas.
                val stroke = 1.5.dp.toPx()
                val mid = size.height / 2
                fun column(level: Int) = (level - 1) * INDENT.toPx() + 12.dp.toPx()
                for (level in 1 until row.node.depth) {
                    if (row.continues[level - 1]) drawLine(line, Offset(column(level), 0f), Offset(column(level), size.height), stroke)
                }
                if (row.node.depth > 0) {
                    val x = column(row.node.depth)
                    val bottom = if (row.continues[row.node.depth - 1]) size.height else mid
                    drawLine(line, Offset(x, 0f), Offset(x, bottom), stroke, cap = StrokeCap.Round)
                    drawLine(line, Offset(x, mid), Offset(row.node.depth * INDENT.toPx(), mid), stroke, cap = StrokeCap.Round)
                }
                if (row.hasChildren) {
                    val x = column(row.node.depth + 1)
                    drawLine(line, Offset(x, mid + THUMB_HEIGHT.toPx() / 2), Offset(x, size.height), stroke)
                }
            }
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = listOfNotNull(row.node.label, row.node.card.domain?.label, if (isCurrent) tr("affichée") else null).joinToString(", ")
            }
            .padding(start = INDENT * row.node.depth),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md),
    ) {
        val shape = RoundedCornerShape(9.dp)
        EchoThumb(
            row.node.card.media,
            Modifier.width(THUMB_WIDTH).height(THUMB_HEIGHT).clip(shape)
                .then(if (isCurrent) Modifier.border(2.dp, colors.textPrimary, shape) else Modifier),
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            BasicText(row.node.label, style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = colors.textPrimary))
            row.node.card.domain?.let { domain ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Image(rememberVectorPainter(domain.icon), null, colorFilter = ColorFilter.tint(colors.textSecondary), modifier = Modifier.size(12.dp))
                    BasicText(domain.label, style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary))
                }
            }
        }
        if (isCurrent) {
            BasicText(tr("Tu es ici"), style = DinizTextStyles.ui(DinizFontSize.label, FontWeight.SemiBold).copy(color = colors.textSecondary))
        }
        Image(
            rememberVectorPainter(Icons.AutoMirrored.Filled.KeyboardArrowRight), null,
            colorFilter = ColorFilter.tint(colors.textMuted), modifier = Modifier.size(18.dp),
        )
    }
}

private fun summary(thread: EchoThread, creator: String): String {
    val works = thread.nodes.size
    val parts = mutableListOf(creator, trPlural("%1\$d œuvres", "%1\$d œuvre", works))
    if (thread.paths > 1) parts += trPlural("%1\$d chemins", "%1\$d chemin", thread.paths)
    if (thread.levels > 0) parts += trPlural("%1\$d niveaux", "%1\$d niveau", thread.levels)
    return parts.joinToString(" · ")
}

/** Une ligne du plan, avec ce qu'il faut pour tracer l'arbre. */
private class MapRow(val node: EchoThreadNode, val continues: List<Boolean>, val hasChildren: Boolean)

/** Les nœuds arrivent dans l'ordre de lecture (chaque chemin jusqu'au bout) : on en déduit les traits. */
private fun rows(nodes: List<EchoThreadNode>): List<MapRow> = nodes.mapIndexed { index, node ->
    val later = nodes.drop(index + 1)
    val continues = (1..node.depth).map { level ->
        later.firstOrNull { it.depth <= level }?.depth == level
    }
    MapRow(node, continues, later.firstOrNull()?.depth == node.depth + 1)
}

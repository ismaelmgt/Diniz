package app.diniz.feature.messages

import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Share
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.diniz.core.designsystem.component.DinizAvatar
import app.diniz.core.designsystem.component.DinizBottomPanel
import app.diniz.core.designsystem.component.DinizSharedWork
import app.diniz.core.designsystem.component.LocalPeopleSearch
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizRadius
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.ChatConversation
import app.diniz.core.domain.ChatKind
import app.diniz.core.domain.tr
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Conversations récentes proposées avant toute recherche (les demandes exclues). */
private const val RECENT = 16

/** Une conversation existante, ou une personne avec qui en ouvrir une. */
private data class ShareTarget(
    val id: String,
    val name: String,
    val avatarUrl: String?,
    val conversationId: String?,
    val handle: String?,
    /** Un groupe se montre en carré arrondi, avec sa photo à lui (jamais le visage d'un membre). */
    val isGroup: Boolean = false,
)

/**
 * Partager une œuvre dans la messagerie (« Envoyer à… ») : l'œuvre en tête, les visages de ses conversations récentes
 * (ou de ceux qu'on cherche) à cocher, un mot facultatif, puis « Envoyer ». L'œuvre part en message, avec sa carte,
 * dans chaque conversation choisie. Sans personne de choisi : l'envoyer par une autre app, si l'œuvre a un lien.
 */
@Composable
fun ShareWorkSheet(viewModel: MessagesViewModel, work: DinizSharedWork, onDone: () -> Unit) {
    val search = LocalPeopleSearch.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var recent by remember { mutableStateOf<List<ChatConversation>?>(null) }
    var people by remember { mutableStateOf<List<ShareTarget>?>(null) }
    // Les destinataires cochés, dans l'ordre où on les a choisis.
    val picked = remember { mutableStateListOf<ShareTarget>() }
    var note by remember { mutableStateOf("") }
    var isSending by remember { mutableStateOf(false) }
    var sentTo by remember { mutableStateOf(emptyList<ShareTarget>()) }
    var message by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { recent = viewModel.forwardTargets().take(RECENT) }
    LaunchedEffect(query) {
        val text = query.trim().trim('@', ' ')
        people = null
        if (text.isEmpty()) return@LaunchedEffect
        delay(250)
        people = runCatching { search.find(text) }.getOrDefault(emptyList()).map { person ->
            ShareTarget(
                id = "p:" + person.handle, name = person.displayName.ifEmpty { "@" + person.handle },
                avatarUrl = person.avatarUrl, conversationId = null, handle = person.handle,
            )
        }
    }
    val isRecent = query.isBlank()
    val targets = if (isRecent) {
        recent?.map { conversation ->
            val isGroup = conversation.kind != ChatKind.DIRECT
            ShareTarget(
                id = "c:" + conversation.id, name = conversation.title,
                avatarUrl = if (isGroup) conversation.photoUrl else conversation.avatars.firstOrNull()?.avatarUrl,
                conversationId = conversation.id, handle = null, isGroup = isGroup,
            )
        }
    } else {
        people
    }

    // Un message par conversation choisie (le mot, s'il y en a un, et la carte de l'œuvre) ; une personne sans
    // conversation en ouvre une. Ce qui n'a pas pu partir reste coché, avec la raison.
    fun send() {
        if (isSending) return
        isSending = true
        message = null
        scope.launch {
            val text = note.trim()
            val done = mutableListOf<ShareTarget>()
            var failure: String? = null
            for (target in picked.toList()) {
                if (target.conversationId == null && target.handle == null) continue
                val refused = viewModel.sendWork(work.id, target.conversationId, target.handle, text)
                if (refused == null) done += target else failure = refused
            }
            picked.removeAll(done)
            isSending = false
            if (failure != null) {
                message = if (done.isEmpty()) failure else tr("Envoyée à %1\$d, pas aux autres : %2\$s", done.size, failure)
                return@launch
            }
            sentTo = done
            delay(1_200)
            onDone()
        }
    }

    DinizBottomPanel(onDismiss = onDone) {
        Header(work, onDone)
        if (sentTo.isEmpty()) {
            SearchField(query, { query = it }, placeholder = tr("Cherche un nom ou un @"), clearLabel = tr("Effacer la recherche"))
            Faces(targets, picked, isRecent) { target ->
                if (target in picked) picked.remove(target) else picked.add(target)
            }
            if (picked.isNotEmpty() || work.link != null || message != null) {
                BottomBar(work, picked.size, note, { note = it }, isSending, message, onSend = { send() })
            }
        } else {
            Sent(sentTo)
        }
    }
}

/** En tête : la vignette de l'œuvre, « Envoyer à… », son titre et son auteur, et « Fermer ». */
@Composable
private fun Header(work: DinizSharedWork, onClose: () -> Unit) {
    val colors = DinizTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md),
        modifier = Modifier.fillMaxWidth().padding(top = DinizSpacing.sm, bottom = DinizSpacing.md),
    ) {
        // L'œuvre elle-même, en tout petit : on voit ce qu'on envoie. Sans image, pas de vignette.
        work.imageUrl?.let { url ->
            val shape = RoundedCornerShape(6.dp)
            AsyncImage(
                url, null, contentScale = ContentScale.Crop,
                modifier = Modifier.size(42.dp, 52.dp).clip(shape).background(colors.surface).border(0.5.dp, colors.border, shape),
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            BasicText(
                tr("Envoyer à…"),
                style = DinizTextStyles.ui((DinizFontSize.bodyLarge.value + 2).sp, FontWeight.SemiBold).copy(color = colors.textPrimary),
            )
            BasicText(
                workLine(work), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary),
            )
        }
        BasicText(
            tr("Fermer"),
            style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textSecondary),
            modifier = Modifier.heightIn(min = 44.dp).clickable(role = Role.Button, onClick = onClose).padding(vertical = 12.dp),
        )
    }
}

/** « « titre » · @auteur » ; sans l'un ni l'autre, ce que l'on envoie. */
private fun workLine(work: DinizSharedWork): String {
    val title = work.title.lineSequence().firstOrNull()?.trim().orEmpty()
    val parts = listOf(if (title.isEmpty()) "" else "« $title »", if (work.creatorHandle.isEmpty()) "" else "@" + work.creatorHandle)
    val line = parts.filter { it.isNotEmpty() }.joinToString(" · ")
    return line.ifEmpty { tr("Ton œuvre, avec sa carte") }
}

/**
 * Les visages à cocher : 4 par ligne, le nom en dessous sur 2 lignes ; un anneau et une pastille ✓ quand on coche.
 * [targets] null : la liste n'est pas encore arrivée.
 */
@Composable
private fun ColumnScope.Faces(targets: List<ShareTarget>?, picked: List<ShareTarget>, isRecent: Boolean, onToggle: (ShareTarget) -> Unit) {
    val colors = DinizTheme.colors
    Column(
        verticalArrangement = Arrangement.spacedBy(DinizSpacing.lg),
        modifier = Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(top = DinizSpacing.md, bottom = DinizSpacing.xl),
    ) {
        if (targets != null && targets.isEmpty()) {
            BasicText(
                if (isRecent) tr("Pas encore de conversation. Cherche quelqu'un par son nom ou son @.") else tr("Personne à ce nom."),
                style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary),
                modifier = Modifier.padding(horizontal = DinizSpacing.sm).padding(top = DinizSpacing.sm),
            )
        }
        targets.orEmpty().chunked(4).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(DinizSpacing.sm), verticalAlignment = Alignment.Top) {
                row.forEach { target -> Face(target, target in picked, Modifier.weight(1f)) { onToggle(target) } }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun Face(target: ShareTarget, isPicked: Boolean, modifier: Modifier, onToggle: () -> Unit) {
    val colors = DinizTheme.colors
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier.toggleable(isPicked, role = Role.Checkbox) { onToggle() },
    ) {
        Box {
            // L'anneau suit la forme du portrait : carré arrondi pour un groupe, rond pour une personne.
            val shape = if (target.isGroup) RoundedCornerShape(19.dp) else CircleShape
            val ring = Modifier.border(2.dp, if (isPicked) colors.textPrimary else Color.Transparent, shape).padding(3.dp)
            if (target.isGroup) {
                GroupAvatar(target.name, target.avatarUrl, 60.dp, ring)
            } else {
                DinizAvatar(target.avatarUrl, target.name, 60.dp, ring)
            }
            if (isPicked) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.align(Alignment.BottomEnd).size(22.dp)
                        .background(colors.textPrimary, CircleShape).border(2.dp, colors.background, CircleShape),
                ) {
                    Image(rememberVectorPainter(Icons.Outlined.Check), null, colorFilter = ColorFilter.tint(colors.onPrimary), modifier = Modifier.size(13.dp))
                }
            }
        }
        BasicText(
            target.name, maxLines = 2, overflow = TextOverflow.Ellipsis,
            style = DinizTextStyles.ui(DinizFontSize.caption, if (isPicked) FontWeight.SemiBold else FontWeight.Normal)
                .copy(color = colors.textPrimary, textAlign = TextAlign.Center),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * En bas : personne de coché, l'envoyer par une autre app (« Copier le lien » est déjà dans le panneau de l'œuvre) ;
 * quelqu'un de coché, un mot facultatif et
 * « Envoyer » (ou « Envoyer à N »).
 */
@Composable
private fun BottomBar(
    work: DinizSharedWork,
    count: Int,
    note: String,
    onNote: (String) -> Unit,
    isSending: Boolean,
    message: String?,
    onSend: () -> Unit,
) {
    val colors = DinizTheme.colors
    val context = LocalContext.current
    Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.border))
    Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.md), modifier = Modifier.fillMaxWidth().padding(top = DinizSpacing.md)) {
        message?.let { BasicText(it, style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.auraText)) }
        if (count == 0) {
            val link = work.link
            if (link != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(DinizSpacing.xl)) {
                    Elsewhere(Icons.Outlined.Share, tr("Autres apps")) {
                        val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link)
                        context.startActivity(Intent.createChooser(intent, tr("Partager")))
                    }
                }
            }
        } else {
            val style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary)
            Box(
                Modifier.fillMaxWidth().background(colors.surface, RoundedCornerShape(DinizRadius.md))
                    .padding(horizontal = DinizSpacing.md, vertical = 11.dp),
            ) {
                if (note.isEmpty()) BasicText(tr("Un mot avec l'œuvre (facultatif)"), style = style.copy(color = colors.textMuted))
                BasicTextField(
                    note, onNote, textStyle = style, maxLines = 4, cursorBrush = SolidColor(colors.textPrimary),
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = tr("Un mot avec l'œuvre (facultatif)") },
                )
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).clip(CircleShape).background(colors.textPrimary)
                    .clickable(enabled = !isSending, role = Role.Button, onClick = onSend),
            ) {
                BasicText(
                    when {
                        isSending -> tr("Envoi…")
                        count == 1 -> tr("Envoyer")
                        else -> tr("Envoyer à %1\$d", count)
                    },
                    style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = colors.onPrimary),
                )
            }
        }
    }
}

@Composable
private fun Elsewhere(icon: ImageVector, title: String, onClick: () -> Unit) {
    val colors = DinizTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DinizSpacing.xs),
        modifier = Modifier.heightIn(min = 44.dp).clickable(role = Role.Button, onClick = onClick),
    ) {
        Image(rememberVectorPainter(icon), null, colorFilter = ColorFilter.tint(colors.textPrimary), modifier = Modifier.size(18.dp))
        BasicText(title, style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.Medium).copy(color = colors.textPrimary))
    }
}

/** Envoyé : « ✓ Envoyée à X. » (ou « … et N autres. »), le temps de le lire. */
@Composable
private fun Sent(sentTo: List<ShareTarget>) {
    val colors = DinizTheme.colors
    val first = sentTo.firstOrNull() ?: return
    val line = if (sentTo.size == 1) tr("Envoyée à %1\$s.", first.name) else tr("Envoyée à %1\$s et %2\$d autres.", first.name, sentTo.size - 1)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(DinizSpacing.md, Alignment.CenterVertically),
        modifier = Modifier.fillMaxWidth().heightIn(min = 240.dp).semantics(mergeDescendants = true) {},
    ) {
        Box(Modifier.size(52.dp).background(colors.textPrimary, CircleShape), contentAlignment = Alignment.Center) {
            Image(rememberVectorPainter(Icons.Outlined.Check), null, colorFilter = ColorFilter.tint(colors.onPrimary), modifier = Modifier.size(24.dp))
        }
        BasicText(line, style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = colors.textPrimary, textAlign = TextAlign.Center))
    }
}

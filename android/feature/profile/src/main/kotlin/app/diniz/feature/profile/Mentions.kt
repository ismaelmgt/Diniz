package app.diniz.feature.profile

import app.diniz.core.designsystem.component.DinizChoice
import app.diniz.core.designsystem.component.DinizChoicePanel
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.PersonRemove
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.foundation.Image
import app.diniz.core.domain.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import app.diniz.core.designsystem.echo.EchoViewer
import app.diniz.core.designsystem.studio.PublicationCenter
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.DinizFailure
import app.diniz.core.domain.Mention
import app.diniz.core.domain.ReportKind
import coil3.compose.AsyncImage
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.launch

/** Les sous-rubriques des Mentions. */
private enum class MentionFilter(val label: String, val kind: Mention.Kind?) {
    ALL(tr("Tout"), null), REMIX(tr("Remix"), Mention.Kind.REMIX), CREDITS(tr("Crédits"), Mention.Kind.CREDIT), SOUNDS(tr("Morceaux"), Mention.Kind.SOUND),
}

/**
 * L'onglet Mentions de mon profil (moi seul le vois) : les œuvres des autres qui reprennent mes sons, me créditent ou
 * remixent mes œuvres ; « ••• » sur chacune.
 */
@Composable
internal fun MentionsSection(publications: PublicationCenter, onSeen: () -> Unit) {
    val colors = DinizTheme.colors
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf(emptyList<Mention>()) }
    var loaded by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf(MentionFilter.ALL) }
    var message by remember { mutableStateOf<String?>(null) }
    var acting by remember { mutableStateOf<Mention?>(null) }
    var viewing by remember { mutableStateOf<String?>(null) }
    var reporting by remember { mutableStateOf<Mention?>(null) }
    suspend fun load() {
        runCatching { publications.repository.mentions() }.onSuccess { items = it.items }
        loaded = true
    }
    LaunchedEffect(Unit) {
        load()
        runCatching { publications.repository.markMentionsSeen() }
        onSeen()
    }
    fun run(action: suspend () -> Unit) = scope.launch {
        message = try {
            action()
            null
        } catch (rejected: DinizFailure.Rejected) {
            rejected.message
        } catch (_: Exception) {
            tr("Ça n'a pas abouti. Réessaie dans un instant.")
        }
        load()
    }
    Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.lg)) {
        Row(horizontalArrangement = Arrangement.spacedBy(DinizSpacing.lg)) {
            MentionFilter.entries.forEach { option ->
                val on = option == filter
                BasicText(
                    option.label,
                    style = DinizTextStyles.ui(DinizFontSize.body, if (on) FontWeight.SemiBold else FontWeight.Normal).copy(color = if (on) colors.textPrimary else colors.textMuted),
                    modifier = Modifier.heightIn(min = 36.dp).clickable(role = Role.Tab) { filter = option }.padding(vertical = 8.dp),
                )
            }
        }
        message?.let { BasicText(it, style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.auraText)) }
        val shown = items.filter { filter.kind == null || it.kind == filter.kind }
        if (shown.isEmpty() && loaded) {
            BasicText(
                when (filter) {
                    MentionFilter.ALL -> tr("Aucune mention pour l'instant.")
                    MentionFilter.REMIX -> tr("Aucun remix de tes œuvres pour l'instant.")
                    MentionFilter.CREDITS -> tr("Aucune œuvre ne te crédite encore.")
                    MentionFilter.SOUNDS -> tr("Personne n'a encore repris tes sons.")
                },
                style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary),
            )
        }
        shown.forEach { mention ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                // Toucher la mention ouvre l'œuvre ; « ••• » garde les autres choix.
                Row(
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f).clickable(role = Role.Button, onClickLabel = tr("Voir l'œuvre")) { viewing = mention.contentId },
                ) {
                Box(Modifier.size(40.dp, 52.dp).clip(RoundedCornerShape(6.dp)).background(colors.surfaceRaised)) {
                    AsyncImage(mention.thumbnailUrl, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    BasicText(sentence(mention), maxLines = 2, overflow = TextOverflow.Ellipsis, style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textPrimary))
                    BasicText(ago(mention.createdAt), style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textMuted))
                }
                if (mention.isNew) Box(Modifier.size(7.dp).background(colors.auraText, CircleShape))
                }
                Box(
                    Modifier.size(44.dp).clickable(role = Role.Button, onClickLabel = tr("Que faire de cette mention")) { acting = mention },
                    contentAlignment = Alignment.Center,
                ) {
                    Image(rememberVectorPainter(Icons.Filled.MoreHoriz), null, colorFilter = ColorFilter.tint(colors.textSecondary), modifier = Modifier.size(20.dp))
                }
            }
        }
    }
    acting?.let { mention ->
        val creditId = mention.id.removePrefix("credit:")
        DinizChoicePanel(
            title = sentence(mention),
            choices = buildList {
                if (mention.kind == Mention.Kind.CREDIT && mention.pending) {
                    add(DinizChoice(tr("Confirmer le crédit"), Icons.Outlined.CheckCircle) { run { publications.repository.answerCredit(creditId, true) } })
                }
                add(DinizChoice(tr("Voir l'œuvre"), Icons.Outlined.Visibility) { viewing = mention.contentId })
                add(DinizChoice(tr("Retirer mon nom"), Icons.Outlined.PersonRemove) { run { publications.repository.detachMention(mention.kind, mention.contentId) } })
                if (mention.kind == Mention.Kind.SOUND && mention.soundOpen) {
                    add(DinizChoice(tr("Fermer ce son pour la suite"), Icons.Outlined.Lock) { run { publications.repository.updateSound(mention.soundId, false, "") } })
                }
                add(DinizChoice(tr("Signaler"), Icons.Outlined.Flag, destructive = true) { reporting = mention })
            },
            onDismiss = { acting = null },
        )
    }
    viewing?.let { id -> EchoViewer(id) { viewing = null } }
    reporting?.let { mention ->
        ReportPanel(ReportKind.WORK, mention.contentId, tr("cette œuvre"), hiltViewModel<SupportViewModel>()) { reporting = null }
    }
}

private fun sentence(mention: Mention): String = when (mention.kind) {
    Mention.Kind.SOUND -> tr("@%1\$s utilise ton son « %2\$s »", mention.byHandle, mention.detail)
    Mention.Kind.CREDIT -> tr("@%1\$s te crédite · %2\$s", mention.byHandle, mention.detail) + if (mention.pending) tr(" · à confirmer") else ""
    Mention.Kind.REMIX -> tr("@%1\$s remixe ton œuvre", mention.byHandle)
}

private fun ago(at: Instant?): String {
    if (at == null) return ""
    val minutes = Duration.between(at, Instant.now()).toMinutes().coerceAtLeast(0)
    return when {
        minutes < 1 -> tr("à l'instant")
        minutes < 60 -> tr("il y a %1\$s min", minutes)
        minutes < 60 * 24 -> tr("il y a %1\$s h", minutes / 60)
        else -> tr("il y a %1\$s j", minutes / (60 * 24))
    }
}

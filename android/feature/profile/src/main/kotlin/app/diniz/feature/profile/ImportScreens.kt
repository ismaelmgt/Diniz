package app.diniz.feature.profile

import app.diniz.core.designsystem.component.DinizLayer
import app.diniz.core.designsystem.component.DinizLayerEffect
import androidx.compose.ui.graphics.SolidColor
import app.diniz.core.designsystem.i18n.localPattern
import app.diniz.core.domain.tr
import app.diniz.core.domain.trPlural
import androidx.compose.foundation.text.BasicTextField
import app.diniz.core.designsystem.component.VideoThumbnail
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.diniz.core.designsystem.component.DinizBottomPanel
import app.diniz.core.designsystem.component.DinizPrimaryButton
import app.diniz.core.designsystem.component.DinizTextField
import app.diniz.core.designsystem.component.DomainChipRow
import app.diniz.core.designsystem.label.label
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizRadius
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.ImportItem
import app.diniz.core.domain.MediaKind
import coil3.compose.AsyncImage
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val takenFormat = localPattern("dMMMMyyyy")

/** Importer depuis Instagram : l'archive .zip, puis le choix de ce qui arrive sur DINIZ. */
@Composable
internal fun ImportFlow(onClose: () -> Unit, onPublished: () -> Unit, viewModel: ImportViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val colors = DinizTheme.colors
    var editing by remember { mutableStateOf<ImportItem?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.send(uri.toString())
    }
    LaunchedEffect(Unit) { viewModel.start() }
    LaunchedEffect(state.step) { if (state.step == ImportStep.DONE) onPublished() }
    // Un import en cours : jamais refermé de lui-même (les Paramètres d'en dessous l'attendent).
    DinizLayerEffect(DinizLayer.WORK, onClose)
    BackHandler(onBack = onClose)
    Column(Modifier.fillMaxSize().background(colors.background)) {
        SettingsTopBar(title = tr("Importer depuis Instagram"), closes = true, onBack = onClose)
        when (state.step) {
            ImportStep.INTRO -> Intro(state.message) { picker.launch(arrayOf("application/zip", "application/x-zip-compressed")) }
            ImportStep.SENDING -> Sending()
            ImportStep.REVIEW -> Review(state, viewModel, onEdit = { editing = it })
            ImportStep.DONE -> Done(state, viewModel::continueImport, onClose)
        }
    }
    editing?.let { item ->
        EditPanel(state.title(item), state.domain(item), state, onDismiss = { editing = null }) { title, domain ->
            viewModel.edit(item.id, title, domain)
            editing = null
        }
    }
}

@Composable
private fun Intro(message: String?, onPick: () -> Unit) {
    val colors = DinizTheme.colors
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = DinizSpacing.xl).padding(bottom = DinizSpacing.xxl)) {
        BasicText(
            tr("Retrouve ton travail ici"),
            style = DinizTextStyles.ui(DinizFontSize.title, FontWeight.Bold).copy(color = colors.textPrimary),
            modifier = Modifier.padding(top = DinizSpacing.lg),
        )
        BasicText(
            tr("Tu choisis ce qui arrive sur Diniz. Rien n'est publié sans toi."),
            style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textSecondary),
            modifier = Modifier.padding(top = DinizSpacing.xs),
        )
        SettingsHeader(tr("DANS INSTAGRAM"))
        Step(1, tr("Paramètres → Espace Comptes → Vos informations et autorisations → Télécharger vos informations"))
        Step(2, tr("Exporter vers l'appareil, en ne gardant que les publications et les reels. HTML ou JSON : le JSON garde aussi tes légendes"))
        Step(3, tr("Instagram t'envoie un fichier .zip : enregistre-le sur ton téléphone"))
        if (message != null) {
            BasicText(
                message,
                style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.auraText),
                modifier = Modifier.padding(top = DinizSpacing.lg),
            )
        }
        Spacer(Modifier.height(DinizSpacing.xl))
        DinizPrimaryButton(tr("Choisir le fichier .zip"), onClick = onPick)
        BasicText(
            tr("Seuls tes photos, vidéos et légendes sont lus. Messages et abonnés sont ignorés."),
            style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textMuted, textAlign = TextAlign.Center),
            modifier = Modifier.fillMaxWidth().padding(top = DinizSpacing.sm),
        )
    }
}

@Composable
private fun Sending() {
    val colors = DinizTheme.colors
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(DinizSpacing.md, Alignment.CenterVertically),
        modifier = Modifier.fillMaxSize().padding(DinizSpacing.xl),
    ) {
        BasicText(tr("Lecture de l'archive…"), style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = colors.textPrimary))
        BasicText(
            tr("Une grosse archive peut prendre quelques minutes. Garde l'app ouverte."),
            style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary, textAlign = TextAlign.Center),
        )
    }
}

@Composable
private fun Review(state: ImportState, viewModel: ImportViewModel, onEdit: (ImportItem) -> Unit) {
    val colors = DinizTheme.colors
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = DinizSpacing.lg)) {
            Column(Modifier.padding(horizontal = DinizSpacing.xl)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = DinizSpacing.lg)) {
                    BasicText(
                        trPlural("%1\$d publications", "%1\$d publication", state.items.size),
                        style = DinizTextStyles.ui(DinizFontSize.workTitle, FontWeight.Bold).copy(color = colors.textPrimary),
                        modifier = Modifier.weight(1f),
                    )
                    BasicText(
                        if (state.selected.size == state.items.size) tr("Tout décocher") else tr("Tout cocher"),
                        style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.Medium).copy(color = colors.textSecondary),
                        modifier = Modifier.clickable(role = Role.Button, onClick = viewModel::toggleAll).padding(DinizSpacing.xs),
                    )
                }
                state.note?.let {
                    BasicText(it, style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textMuted))
                }
                SettingsHeader(tr("DOMAINE"))
            }
            DomainChipRow(state.domains, state.domain, includesAll = true, onSelect = viewModel::selectDomain, allLabel = tr("Libre"))
            Column(Modifier.padding(horizontal = DinizSpacing.xl)) {
                SettingsHeader(tr("TES PUBLICATIONS"))
                state.items.forEach { item -> ItemRow(item, state, viewModel, onEdit) }
            }
        }
        Column(
            verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm),
            modifier = Modifier.background(colors.background).padding(horizontal = DinizSpacing.xl, vertical = DinizSpacing.md),
        ) {
            state.message?.let {
                BasicText(
                    it,
                    style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.auraText, textAlign = TextAlign.Center),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            val count = state.selected.size
            DinizPrimaryButton(
                when {
                    state.isPublishing -> tr("Publication…")
                    count == 1 -> tr("Publier 1 œuvre")
                    else -> tr("Publier %1\$s œuvres", count)
                },
                onClick = viewModel::publish,
                enabled = count > 0 && !state.isPublishing,
            )
            if (count < state.items.size) Secondary(tr("Écarter les autres")) { viewModel.discardUnselected() }
        }
    }
}

@Composable
private fun ItemRow(item: ImportItem, state: ImportState, viewModel: ImportViewModel, onEdit: (ImportItem) -> Unit) {
    val colors = DinizTheme.colors
    val on = item.id in state.selected
    Column {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = DinizSpacing.xs)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md),
                modifier = Modifier.weight(1f).clickable(role = Role.Checkbox) { viewModel.toggle(item.id) },
            ) {
                Image(
                    rememberVectorPainter(if (on) Icons.Filled.CheckCircle else Icons.Outlined.Circle), null,
                    colorFilter = ColorFilter.tint(if (on) colors.textPrimary else colors.textMuted), modifier = Modifier.size(22.dp),
                )
                Thumb(item)
                Column(Modifier.weight(1f)) {
                    BasicText(
                        state.title(item), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold)
                            .copy(color = if (on) colors.textPrimary else colors.textSecondary),
                    )
                    BasicText(
                        takenFormat.format(item.takenAt.atZone(ZoneId.systemDefault())) + " · " + (state.domain(item)?.label ?: tr("Libre")),
                        style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary),
                    )
                }
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(44.dp).clickable(role = Role.Button) { onEdit(item) }
                    .semantics { contentDescription = tr("Modifier le titre et le domaine") },
            ) {
                Image(rememberVectorPainter(Icons.Outlined.Edit), null, colorFilter = ColorFilter.tint(colors.textSecondary), modifier = Modifier.size(20.dp))
            }
        }
        Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.border))
    }
}

@Composable
private fun Done(state: ImportState, onContinue: () -> Unit, onClose: () -> Unit) {
    val colors = DinizTheme.colors
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(DinizSpacing.md),
        modifier = Modifier.fillMaxSize().padding(DinizSpacing.xl),
    ) {
        Spacer(Modifier.weight(1f))
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(56.dp).background(colors.textPrimary, CircleShape)) {
            Image(rememberVectorPainter(Icons.Filled.Check), null, colorFilter = ColorFilter.tint(colors.onPrimary), modifier = Modifier.size(28.dp))
        }
        BasicText(
            trPlural("%1\$d œuvres publiées", "%1\$d œuvre publiée", state.published),
            style = DinizTextStyles.ui(DinizFontSize.title, FontWeight.Bold).copy(color = colors.textPrimary),
        )
        BasicText(
            if (state.items.isEmpty()) tr("Elles sont dans ton atelier et dans le fil.")
            else tr("Elles sont dans ton atelier et dans le fil. %1\$s t'attendent encore dans la liste d'import.", state.items.size),
            style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary, textAlign = TextAlign.Center),
        )
        Spacer(Modifier.weight(1f))
        if (state.items.isNotEmpty()) DinizPrimaryButton(tr("Continuer l'import"), onClick = onContinue)
        Secondary(tr("Terminé"), onClose)
    }
}

/** Modifier le titre et le domaine d'une publication. */
@Composable
private fun EditPanel(
    title: String,
    domain: app.diniz.core.domain.ArtDomain?,
    state: ImportState,
    onDismiss: () -> Unit,
    onSave: (String, app.diniz.core.domain.ArtDomain?) -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(title) }
    var chosen by remember { mutableStateOf(domain) }
    // L'édition d'un import : jamais refermée d'elle-même.
    DinizBottomPanel(onDismiss = onDismiss, layer = DinizLayer.WORK) {
        BasicText(
            tr("Texte et domaine"),
            style = DinizTextStyles.ui(DinizFontSize.workTitle, FontWeight.Bold).copy(color = DinizTheme.colors.textPrimary),
        )
        // Le texte complet de la publication (jusqu'à 2 200 caractères), sur plusieurs lignes.
        val colors = DinizTheme.colors
        BasicTextField(
            value = text,
            onValueChange = { text = it.take(2200) },
            textStyle = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary),
            cursorBrush = SolidColor(colors.textPrimary),
            minLines = 5,
            maxLines = 12,
            modifier = Modifier.fillMaxWidth()
                .border(1.dp, colors.border, RoundedCornerShape(DinizRadius.md))
                .padding(DinizSpacing.md),
        )
        BasicText(
            "${text.length} / 2 200",
            style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textMuted, textAlign = TextAlign.End),
            modifier = Modifier.fillMaxWidth(),
        )
        DomainChipRow(
            state.domains, chosen, includesAll = true, onSelect = { chosen = it },
            modifier = Modifier.padding(horizontal = 0.dp), allLabel = tr("Libre"),
        )
        DinizPrimaryButton(tr("Enregistrer"), onClick = { onSave(text, chosen) }, enabled = text.isNotBlank())
    }
}

@Composable
private fun Step(number: Int, text: String) {
    val colors = DinizTheme.colors
    Row(horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md), modifier = Modifier.padding(vertical = DinizSpacing.xs)) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(24.dp).background(colors.textPrimary, CircleShape)) {
            BasicText("$number", style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.Bold).copy(color = colors.onPrimary))
        }
        BasicText(text, style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textPrimary), modifier = Modifier.weight(1f))
    }
}

@Composable
private fun Secondary(title: String, onClick: () -> Unit) {
    val colors = DinizTheme.colors
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).border(1.dp, colors.border, CircleShape)
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        BasicText(title, style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = colors.textPrimary))
    }
}

@Composable
private fun Thumb(item: ImportItem) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(width = 44.dp, height = 58.dp).clip(RoundedCornerShape(DinizRadius.sm))
            .background(DinizTheme.colors.surfaceRaised),
    ) {
        if (item.media.kind == MediaKind.IMAGE) {
            AsyncImage(model = item.media.url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            VideoThumbnail(item.media.url)
        }
    }
}

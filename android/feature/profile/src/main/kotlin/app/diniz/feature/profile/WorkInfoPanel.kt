package app.diniz.feature.profile

import androidx.compose.material.icons.outlined.AutoAwesome
import app.diniz.core.designsystem.component.DinizConfirmLine
import app.diniz.core.designsystem.component.DinizConfirmPanel
import app.diniz.core.designsystem.component.DinizLayer
import app.diniz.core.designsystem.component.DinizLayerEffect
import app.diniz.core.designsystem.i18n.localPattern
import app.diniz.core.domain.tr
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalConfiguration
import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.AllInclusive
import androidx.compose.material.icons.outlined.Autorenew
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.PersonAddAlt
import androidx.compose.material.icons.outlined.PersonOff
import androidx.compose.material.icons.outlined.PersonRemove
import androidx.compose.material.icons.outlined.VisibilityOff
import app.diniz.core.designsystem.component.WorkPanelContext
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.heading
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.People
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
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
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.diniz.core.designsystem.component.DinizBottomPanel
import app.diniz.core.designsystem.component.DinizPrimaryButton
import app.diniz.core.designsystem.component.DinizTextArea
import app.diniz.core.designsystem.component.DinizTextField
import app.diniz.core.designsystem.component.VideoThumbnail
import app.diniz.core.designsystem.component.WORK_TEXT_LIMIT
import app.diniz.core.designsystem.label.label
import app.diniz.core.designsystem.label.salonLabel
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizGradient
import app.diniz.core.designsystem.theme.DinizRadius
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.ArtDomain
import app.diniz.core.domain.CreditDraft
import app.diniz.core.domain.MediaKind
import app.diniz.core.domain.ReportKind
import app.diniz.core.domain.Work
import app.diniz.core.domain.WorkDonor
import coil3.compose.AsyncImage
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private val dayFormat = localPattern("dMMMMyyyy")

private enum class InfoSub { NONE, DONORS, EDIT, DELETE, STATS, PLACE, WHY }

/**
 * Panneau « ••• » d'une œuvre, à la hauteur de son contenu : tout ce qu'on peut en faire, au même endroit (relayer,
 * partager et enregistrer sont dans la colonne de l'œuvre). Chez les autres : l'œuvre en tête, trois tuiles (remixer,
 * copier le lien, la voir sans les boutons), puis des cartes de lignes : le fil dans Infinite, l'artiste (suivre), ce
 * qu'on en sait (crédits, aura reçue, pourquoi) et ce qu'on écarte de ses fils (pas pour moi, masquer l'artiste,
 * signaler). Sur mes œuvres : statistiques, continuer, copier le lien ; aura reçue, son domaine, modifier ; ses remix ;
 * la voir seule ; supprimer.
 */

/** Points au plus d'un même membre sur une même œuvre (règle du serveur). */
private const val WORK_CAP = 5

/** Une ligne du panneau, décrite avant d'être posée dans sa carte. */
private class PanelRow(
    val icon: ImageVector,
    val title: String,
    val tone: Color? = null,
    val chevron: Boolean = true,
    val onClick: () -> Unit,
)

@Composable
fun WorkInfoPanel(work: Work, panel: WorkPanelContext, onDismiss: () -> Unit) {
    val viewModel: WorkInfoViewModel = hiltViewModel(key = "info:${work.id}")
    val state by viewModel.state.collectAsStateWithLifecycle()
    val colors = DinizTheme.colors
    val context = LocalContext.current
    val publications = app.diniz.core.designsystem.studio.LocalPublications.current
    var sub by remember { mutableStateOf(InfoSub.NONE) }
    var isReporting by remember { mutableStateOf(false) }
    var linkCopied by remember { mutableStateOf(false) }
    // Les stories : « Raconter sa naissance » depuis le panneau de mon œuvre publiée.
    val genesis = app.diniz.core.designsystem.genese.LocalGenesis.current
    var isAttachingGenesis by remember { mutableStateOf(false) }
    LaunchedEffect(work.id) { viewModel.start(work) }
    LaunchedEffect(work.id, state.isMine) { if (state.isMine) genesis?.loadMine() }
    if (isAttachingGenesis && genesis != null) {
        app.diniz.core.designsystem.genese.GenesisAttachSheet(genesis, work.id) { isAttachingGenesis = false }
    }
    DisposableEffect(Unit) { onDispose { viewModel.panelClosed() } }
    LaunchedEffect(state.isDeleted) { if (state.isDeleted) onDismiss() }
    // Pas pour moi, masquer l'artiste : c'est fait, le panneau se ferme et le fil se met à jour.
    LaunchedEffect(state.isSetAside) { if (state.isSetAside) onDismiss() }
    LaunchedEffect(state.savedCount) { if (state.savedCount > 0) sub = InfoSub.NONE }

    if (sub == InfoSub.STATS) {
        // Comme sur l'iPhone : les statistiques se referment après une minute dehors.
        DinizLayerEffect(DinizLayer.TRANSIENT, onDismiss)
        StatsFlow(onClose = { sub = InfoSub.NONE }, startWorkId = work.id)
        return
    }
    // Remixer : le studio s'ouvre en plein écran, au montage ; le refermer referme aussi le panneau.
    val remixDraft = state.remixDraft
    if (remixDraft != null && publications != null) {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { viewModel.closeRemix(); onDismiss() },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        ) {
            app.diniz.core.designsystem.studio.PublicationStudio(publications, state.openDomains, draft = remixDraft) {
                viewModel.closeRemix()
                onDismiss()
            }
        }
        return
    }
    val copyLink = {
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(tr("Lien"), work.media.url))
        linkCopied = true
    }
    // Fermer le panneau, puis ouvrir ce que la page sait montrer (le fil, l'œuvre seule…).
    val closeThen = { action: () -> Unit -> action(); onDismiss() }
    val hasArtist = work.creatorHandle.isNotEmpty()
    val workRows = buildList {
        // Sur mon œuvre, c'est la tuile « Infinite » qui y mène.
        if (!state.isMine) panel.openThread?.let { open -> add(PanelRow(Icons.Outlined.AllInclusive, tr("Voir le fil dans Infinite")) { closeThen(open) }) }
        // Chez les autres, c'est une tuile.
        if (state.isMine) add(PanelRow(Icons.Outlined.OpenInFull, tr("Voir sans les boutons"), chevron = false) { closeThen(panel.showBare) })
    }
    val copyLinkTitle = if (linkCopied) tr("Lien copié") else tr("Copier le lien")
    val copyLinkIcon = if (linkCopied) Icons.Outlined.Check else Icons.Outlined.Link
    // Comme sur iPhone : le panneau s'ouvre à mi-hauteur au plus, et son contenu défile.
    val maxHeight = (LocalConfiguration.current.screenHeightDp * 0.55f).dp
    DinizBottomPanel(onDismiss = onDismiss) {
        Column(
            verticalArrangement = Arrangement.spacedBy(DinizSpacing.lg),
            modifier = Modifier.heightIn(max = maxHeight).verticalScroll(rememberScrollState()).padding(top = DinizSpacing.sm),
        ) {
            // Chez les autres, l'œuvre en tête ; sur la mienne, les tuiles suffisent (Statistiques ouvre mes chiffres).
            if (!state.isMine) Header(work, state.text, about(work, state.isMine, state.duration, state.salon))
            val donors = state.donors
            if (!state.isMine && donors != null && donors.myPoints != 0.0) MyGift(donors.myPoints)
            when {
                state.isMine && sub == InfoSub.DELETE -> DeleteConfirmation(state.isWorking, onCancel = { sub = InfoSub.NONE }, onDelete = viewModel::delete)
                state.isMine -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(DinizSpacing.sm)) {
                        Tile(Icons.Outlined.BarChart, tr("Statistiques"), Modifier.weight(1f)) { sub = InfoSub.STATS }
                        // Déjà continuée : la tuile mène à son Infinite au lieu d'en proposer une autre suite.
                        val thread = panel.openThread
                        if (thread != null) {
                            Tile(Icons.Outlined.AllInclusive, tr("Infinite"), Modifier.weight(1f)) { closeThen(thread) }
                        } else {
                            panel.continueWork?.let { go -> Tile(Icons.Outlined.AllInclusive, tr("Continuer"), Modifier.weight(1f)) { closeThen(go) } }
                        }
                        Tile(copyLinkIcon, copyLinkTitle, Modifier.weight(1f), onClick = copyLink)
                        // Une œuvre en cours a des stories, et celle-ci n'en a pas encore : raconter sa naissance.
                        if (genesis != null && work.genesisFragments == 0 && genesis.openGeneses.any { it.fragments > 0 }) {
                            Tile(Icons.Outlined.AutoAwesome, tr("Stories"), Modifier.weight(1f)) { isAttachingGenesis = true }
                        }
                    }
                    InfoCard {
                        AuraRow(donors?.gave.orEmpty(), donors?.took.orEmpty(), divided = false) { sub = InfoSub.DONORS }
                        if (state.salon != null || state.openDomains.isNotEmpty()) {
                            InfoRow(Icons.Outlined.Palette, tr("Domaine"), divided = true, value = state.salon?.label ?: tr("Libre")) { sub = InfoSub.PLACE }
                        }
                        InfoRow(
                            Icons.Outlined.Edit,
                            if (work.page == null) tr("Modifier le texte, la description et les crédits") else tr("Modifier le texte et les crédits"),
                            divided = true,
                        ) { sub = InfoSub.EDIT }
                    }
                    RemixCard(
                        remixes = state.remixes,
                        remixOpen = state.remixOpen,
                        onOpen = panel.openProfile?.let { open -> { handle: String -> closeThen { open(handle) } } },
                        onToggle = viewModel::setRemixOpen,
                    )
                    RowsCard(workRows)
                    RowsCard(listOf(PanelRow(Icons.Outlined.Delete, tr("Supprimer"), tone = colors.textSecondary, chevron = false) { sub = InfoSub.DELETE }))
                }
                else -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(DinizSpacing.sm)) {
                        // Remixer : seulement une œuvre dont l'artiste est connu et qu'il a ouverte au remix.
                        if (hasArtist && work.remixOpen && publications != null) {
                            Tile(Icons.Outlined.Autorenew, tr("Remixer"), Modifier.weight(1f)) { viewModel.startRemix(publications) }
                        }
                        Tile(copyLinkIcon, copyLinkTitle, Modifier.weight(1f), onClick = copyLink)
                        Tile(Icons.Outlined.OpenInFull, tr("Voir sans les boutons"), Modifier.weight(1f)) { closeThen(panel.showBare) }
                    }
                    RowsCard(workRows)
                    if (hasArtist) {
                        RowsCard(buildList {
                            panel.follow?.let { follow ->
                                val title = when {
                                    follow.isFollowing -> tr("Ne plus suivre %1\$s", work.creatorName)
                                    follow.isRequested -> tr("Retirer ma demande")
                                    else -> tr("Suivre %1\$s", work.creatorName)
                                }
                                add(PanelRow(if (follow.isFollowing) Icons.Outlined.PersonRemove else Icons.Outlined.PersonAddAlt, title, chevron = false, onClick = follow.onToggle))
                            }
                        })
                    }
                    InfoCard {
                        if (state.credits.isNotEmpty()) {
                            InfoRow(Icons.Outlined.People, creditsText(state.credits), divided = false, chevron = false, onClick = null)
                        }
                        AuraRow(donors?.gave.orEmpty(), donors?.took.orEmpty(), divided = state.credits.isNotEmpty()) { sub = InfoSub.DONORS }
                        if (panel.why != null) {
                            InfoRow(Icons.AutoMirrored.Outlined.HelpOutline, tr("Pourquoi cette œuvre"), divided = true, chevron = false) { sub = InfoSub.WHY }
                        }
                    }
                    RowsCard(buildList {
                        add(PanelRow(Icons.Outlined.VisibilityOff, tr("Pas pour moi"), chevron = false, onClick = viewModel::hide))
                        if (hasArtist) add(PanelRow(Icons.Outlined.PersonOff, tr("Masquer cet artiste"), chevron = false, onClick = viewModel::mute))
                        add(PanelRow(Icons.Outlined.Flag, tr("Signaler"), tone = colors.textSecondary, chevron = false) { isReporting = true })
                    })
                }
            }
            state.message?.let { BasicText(it, style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.auraText)) }
        }
    }
    if (isReporting) {
        ReportPanel(ReportKind.WORK, work.id, tr("Œuvre de %1\$s", work.creatorName), hiltViewModel<SupportViewModel>()) { isReporting = false }
    }
    when (sub) {
        InfoSub.DONORS -> DonorsPanel(
            state.donors?.gave.orEmpty(),
            state.donors?.took.orEmpty(),
            // Toucher une personne : le panneau se referme et son profil s'ouvre.
            onOpen = panel.openProfile?.let { open -> { handle: String -> closeThen { open(handle) } } },
        ) { sub = InfoSub.NONE }
        InfoSub.PLACE -> PlacementPanel(state.salon, placements(state)) { domain ->
            sub = InfoSub.NONE
            if (domain != state.salon) viewModel.setSalon(domain)
        }
        InfoSub.EDIT -> EditPanel(
            state.text, if (work.page == null) state.altText else null, state.credits.map { CreditDraft(it.handle, it.role) },
            state.message, state.isWorking, onDismiss = { sub = InfoSub.NONE }, onSave = viewModel::save,
        )
        InfoSub.WHY -> DinizConfirmPanel(
            title = tr("Pourquoi cette œuvre ?"), lines = listOf(DinizConfirmLine(Icons.Outlined.AutoAwesome, panel.why.orEmpty())),
            action = tr("Compris"), showsCancel = false, onConfirm = { sub = InfoSub.NONE }, onDismiss = { sub = InfoSub.NONE },
        )
        else -> Unit
    }
}

/** Mon don sur l'œuvre d'un autre, sur 5 ; il se change avec le bouton Aura (appui long puis glisser). */
@Composable
private fun MyGift(points: Double) {
    val colors = DinizTheme.colors
    val given = kotlin.math.round(points).toInt()
    Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().background(colors.surface, CARD).border(1.dp, colors.border, CARD)
                .padding(horizontal = DinizSpacing.md, vertical = DinizSpacing.sm),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BasicText(
                    buildAnnotatedString {
                        append(tr("Ton aura "))
                        withStyle(SpanStyle(color = colors.auraText, fontWeight = FontWeight.SemiBold)) {
                            append((if (given > 0) "+ " else "− ") + kotlin.math.abs(given))
                        }
                        withStyle(SpanStyle(color = colors.textSecondary)) { append(tr(" sur %1\$s", WORK_CAP)) }
                    },
                    style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    repeat(WORK_CAP) { index ->
                        // Comme les crans du bouton : vert en positif, rouge en négatif, rempli à l'envers.
                        val lit = if (given < 0) index >= WORK_CAP - kotlin.math.abs(given) else index < given
                        Box(
                            Modifier.size(width = 22.dp, height = 4.dp).background(
                                if (lit) Brush.horizontalGradient(if (given < 0) DinizGradient.negative else DinizGradient.positive)
                                else SolidColor(colors.border),
                                CircleShape,
                            ),
                        )
                    }
                }
            }
        }
        BasicText(
            tr("Pour changer ton don, appuie longuement sur le bouton Aura et glisse. Jusqu'à %1\$s points par œuvre, en positif ou en négatif, jamais les deux.", WORK_CAP),
            style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textMuted),
        )
    }
}

/** Confirmation sur place, à la place des lignes : simple, et sans panneau par-dessus. */
@Composable
private fun DeleteConfirmation(isWorking: Boolean, onCancel: () -> Unit, onDelete: () -> Unit) {
    val colors = DinizTheme.colors
    Column(
        verticalArrangement = Arrangement.spacedBy(DinizSpacing.md),
        modifier = Modifier.fillMaxWidth().background(colors.surface, CARD).border(1.dp, colors.border, CARD).padding(DinizSpacing.md),
    ) {
        BasicText(tr("Supprimer cette œuvre ?"), style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = colors.textPrimary))
        BasicText(
            tr("Elle quitte ton atelier et le fil, avec son aura. C'est définitif."),
            style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary),
        )
        TwoButtons(tr("Annuler"), onCancel, if (isWorking) tr("Suppression…") else tr("Supprimer"), enabled = !isWorking, onDelete)
    }
}

@Composable
private fun TwoButtons(secondary: String, onSecondary: () -> Unit, primary: String, enabled: Boolean, onPrimary: () -> Unit) {
    val colors = DinizTheme.colors
    Row(horizontalArrangement = Arrangement.spacedBy(DinizSpacing.sm)) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.weight(1f).heightIn(min = 46.dp).border(1.dp, colors.border, CircleShape)
                .clickable(role = Role.Button, onClick = onSecondary),
        ) {
            BasicText(secondary, style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = colors.textPrimary))
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.weight(1f).heightIn(min = 46.dp).background(colors.textPrimary, CircleShape)
                .clickable(enabled = enabled, role = Role.Button, onClick = onPrimary),
        ) {
            BasicText(primary, style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = colors.onPrimary))
        }
    }
}

/** Mes œuvres : qui l'a remixée (un toucher ouvre son profil), et si les autres peuvent encore la remixer. */
@Composable
private fun RemixCard(
    remixes: List<app.diniz.core.domain.RemixLine>,
    remixOpen: Boolean,
    onOpen: ((String) -> Unit)?,
    onToggle: (Boolean) -> Unit,
) {
    val colors = DinizTheme.colors
    if (remixes.isNotEmpty()) {
        InfoCard {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
                    .padding(start = DinizSpacing.md, end = DinizSpacing.md, top = DinizSpacing.md, bottom = DinizSpacing.xs),
            ) {
                BasicText(
                    tr("Remixée par"),
                    style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = colors.textPrimary),
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                BasicText("${remixes.size}", style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary))
            }
            remixes.forEachIndexed { index, remix -> RemixLineRow(remix, divided = index > 0, onOpen = onOpen?.let { { it(remix.handle) } }) }
        }
    }
    InfoCard {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md),
            modifier = Modifier.fillMaxWidth().heightIn(min = 58.dp)
                .toggleable(value = remixOpen, role = Role.Switch, onValueChange = onToggle)
                .padding(horizontal = DinizSpacing.md),
        ) {
            Image(rememberVectorPainter(Icons.Outlined.Autorenew), null, colorFilter = ColorFilter.tint(colors.textPrimary), modifier = Modifier.size(20.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                BasicText(tr("Les autres peuvent la remixer"), style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary))
                BasicText(tr("Toujours avec ton nom dessus"), style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary))
            }
            app.diniz.core.designsystem.component.DinizToggle(remixOpen)
        }
    }
}

/** Un remix de mon œuvre : sa vignette, son titre, « @handle · il y a 2 jours ». */
@Composable
private fun RemixLineRow(remix: app.diniz.core.domain.RemixLine, divided: Boolean, onOpen: (() -> Unit)?) {
    val colors = DinizTheme.colors
    val shape = RoundedCornerShape(6.dp)
    val ago = remix.createdAt?.let {
        android.text.format.DateUtils.getRelativeTimeSpanString(it.toEpochMilli(), System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS).toString()
    }
    Column {
        if (divided) Box(Modifier.padding(start = 48.dp).fillMaxWidth().height(1.dp).background(colors.border))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md),
            modifier = Modifier.fillMaxWidth().heightIn(min = 58.dp)
                .then(if (onOpen != null) Modifier.clickable(role = Role.Button, onClick = onOpen) else Modifier)
                .padding(horizontal = DinizSpacing.md, vertical = DinizSpacing.xs)
                .semantics(mergeDescendants = true) {},
        ) {
            Box(Modifier.size(width = 36.dp, height = 46.dp).clip(shape).background(colors.surfaceRaised)) {
                remix.thumbnailUrl?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                BasicText(
                    remix.title.ifEmpty { tr("Sans titre") }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = DinizTextStyles.oeuvre(16.sp).copy(color = colors.textPrimary),
                )
                BasicText(
                    listOfNotNull("@${remix.handle}", ago).joinToString(" · "), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary),
                )
            }
            if (onOpen != null) Chevron()
        }
    }
}

/** Tuile du haut du panneau : une icône et un mot, dans un carré clair. */
@Composable
private fun Tile(icon: ImageVector, title: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = DinizTheme.colors
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(DinizSpacing.xs, Alignment.CenterVertically),
        modifier = modifier.heightIn(min = 68.dp).clip(CARD).background(colors.surface, CARD).border(1.dp, colors.border, CARD)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = DinizSpacing.xs, vertical = DinizSpacing.sm),
    ) {
        Image(rememberVectorPainter(icon), null, colorFilter = ColorFilter.tint(colors.textPrimary), modifier = Modifier.size(22.dp))
        BasicText(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.Medium).copy(color = colors.textPrimary))
    }
}

/** Une carte de lignes, chaque ligne après la première avec son filet ; rien si elle est vide. */
@Composable
private fun RowsCard(rows: List<PanelRow>) {
    if (rows.isEmpty()) return
    InfoCard {
        rows.forEachIndexed { index, row ->
            InfoRow(row.icon, row.title, divided = index > 0, tone = row.tone ?: DinizTheme.colors.textPrimary, chevron = row.chevron, onClick = row.onClick)
        }
    }
}

private fun about(work: Work, isMine: Boolean, duration: String?, salon: ArtDomain?): String = listOfNotNull(
    work.creatorName.takeIf { !isMine },
    work.publishedAt?.let { dayFormat.format(it.atZone(ZoneId.systemDefault())) },
    salon.salonLabel,
    duration,
    tr("%1\$s photos", work.gallery.size).takeIf { work.gallery.size > 1 },
).joinToString(" · ")

/** Dons publics d'une œuvre, en deux onglets. Toucher une personne ouvre son profil ([onOpen] `null` : rien). */
@Composable
private fun DonorsPanel(gave: List<WorkDonor>, took: List<WorkDonor>, onOpen: ((String) -> Unit)?, onDismiss: () -> Unit) {
    val colors = DinizTheme.colors
    var showsTook by remember { mutableStateOf(false) }
    DinizBottomPanel(onDismiss = onDismiss) {
        Row(Modifier.fillMaxWidth().background(colors.surface, CircleShape).padding(3.dp)) {
            listOf(false to tr("Ont donné · %1\$s", gave.size), true to tr("Ont retiré · %1\$s", took.size)).forEach { (value, title) ->
                val on = showsTook == value
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.weight(1f).heightIn(min = 34.dp)
                        .background(if (on) colors.textPrimary else Color.Transparent, CircleShape)
                        .clickable(role = Role.Tab) { showsTook = value },
                ) {
                    BasicText(title, style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = if (on) colors.onPrimary else colors.textSecondary))
                }
            }
        }
        (if (showsTook) took else gave).forEach { donor ->
            val open = onOpen?.takeIf { donor.handle.isNotEmpty() }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md),
                modifier = Modifier.fillMaxWidth()
                    .then(if (open != null) Modifier.clickable(role = Role.Button) { open(donor.handle) } else Modifier)
                    .padding(vertical = DinizSpacing.xs),
            ) {
                Ringed(donor.avatarUrl, donor.displayName, 28.dp, colors.surface)
                BasicText(donor.displayName, style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary), modifier = Modifier.weight(1f))
                BasicText(
                    (if (donor.points > 0) "+" else "−") + points(donor.points),
                    style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold)
                        .copy(color = if (donor.points > 0) colors.auraText else colors.textSecondary),
                )
            }
        }
    }
}

/** Modifier le texte, la description de l'image (sauf pour une page de texte : [altText] null) et les crédits de mon œuvre. */
@Composable
private fun EditPanel(
    text: String,
    altText: String?,
    credits: List<CreditDraft>,
    message: String?,
    isWorking: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, String?, List<CreditDraft>) -> Unit,
) {
    val colors = DinizTheme.colors
    var draft by remember { mutableStateOf(text) }
    var altDraft by remember { mutableStateOf(altText) }
    val rows = remember { mutableStateListOf<CreditDraft>().apply { addAll(credits) } }
    val valid = draft.isNotBlank() && draft.length <= WORK_TEXT_LIMIT && rows.all { it.handle.isNotBlank() && it.role.isNotBlank() }
    // La modification d'une œuvre : jamais refermée d'elle-même (le panneau ••• d'en dessous l'attend).
    DinizBottomPanel(onDismiss = onDismiss, layer = DinizLayer.WORK) {
        BasicText(tr("Modifier"), style = DinizTextStyles.ui(DinizFontSize.workTitle, FontWeight.Bold).copy(color = colors.textPrimary))
        DinizTextArea(draft, { draft = it }, tr("Le texte de ta publication"))
        BasicText(
            "${draft.length} / $WORK_TEXT_LIMIT",
            style = DinizTextStyles.ui(DinizFontSize.caption)
                .copy(color = if (draft.length > WORK_TEXT_LIMIT) colors.auraText else colors.textMuted, textAlign = TextAlign.End),
            modifier = Modifier.fillMaxWidth(),
        )
        altDraft?.let { alt ->
            BasicText(tr("DESCRIPTION DE L'IMAGE"), style = DinizTextStyles.ui(DinizFontSize.label, FontWeight.Medium).copy(color = colors.textMuted, letterSpacing = 2.sp))
            DinizTextArea(alt, { altDraft = it.take(1000) }, tr("Ce qu'on y voit, pour qui ne voit pas l'image"))
            BasicText(
                tr("Lue à voix haute à la place de l'image par le lecteur d'écran (VoiceOver, TalkBack)."),
                style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textMuted),
            )
        }
        BasicText(tr("CRÉDITS"), style = DinizTextStyles.ui(DinizFontSize.label, FontWeight.Medium).copy(color = colors.textMuted, letterSpacing = 2.sp))
        rows.forEachIndexed { index, row ->
            Row(horizontalArrangement = Arrangement.spacedBy(DinizSpacing.sm), verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm)) {
                    app.diniz.core.designsystem.component.PersonField(row.handle, { rows[index] = row.copy(handle = it) })
                    DinizTextField(row.role, { rows[index] = row.copy(role = it) }, tr("au son, à l'image…"), Modifier.fillMaxWidth())
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(40.dp).clickable(role = Role.Button) { rows.removeAt(index) }
                        .semantics { contentDescription = tr("Retirer ce crédit") },
                ) {
                    Image(rememberVectorPainter(Icons.Outlined.Close), null, colorFilter = ColorFilter.tint(colors.textMuted), modifier = Modifier.size(18.dp))
                }
            }
        }
        if (rows.size < 10) {
            BasicText(
                "+ " + tr("Ajouter une personne"),
                style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = colors.textPrimary),
                modifier = Modifier.clickable(role = Role.Button) { rows.add(CreditDraft("", "")) }.padding(vertical = DinizSpacing.xs),
            )
        }
        message?.let { BasicText(it, style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.auraText)) }
        DinizPrimaryButton(tr("Enregistrer"), onClick = { onSave(draft.trim(), altDraft?.trim(), rows.toList()) }, enabled = valid && !isWorking)
    }
}

@Composable
private fun Pill(title: String, enabled: Boolean, onClick: () -> Unit) {
    val colors = DinizTheme.colors
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.heightIn(min = 32.dp).border(1.dp, colors.border, CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = DinizSpacing.md),
    ) {
        BasicText(title, style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = colors.textPrimary))
    }
}

private val CARD = RoundedCornerShape(14.dp)

/** La vignette de l'œuvre (première photo, ou première image de la vidéo), son texte, puis date, domaine et durée. */
@Composable
private fun Header(work: Work, text: String, about: String) {
    val colors = DinizTheme.colors
    val first = work.gallery.firstOrNull() ?: work.media
    Row(horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(46.dp, 58.dp).clip(RoundedCornerShape(DinizRadius.sm)).background(colors.surfaceRaised)) {
            if (first.kind == MediaKind.IMAGE) {
                AsyncImage(first.url, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                VideoThumbnail(first.url)
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.xs)) {
            BasicText(
                text, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = DinizTextStyles.oeuvre(DinizFontSize.workTitle).copy(color = colors.textPrimary),
            )
            BasicText(about, maxLines = 1, overflow = TextOverflow.Ellipsis, style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textMuted))
        }
    }
}

@Composable
private fun Chevron() {
    Image(
        rememberVectorPainter(Icons.AutoMirrored.Filled.KeyboardArrowRight), null,
        colorFilter = ColorFilter.tint(DinizTheme.colors.textMuted), modifier = Modifier.size(20.dp),
    )
}

/** Carte de lignes ; chaque ligne après la première porte un filet en haut. */
@Composable
private fun InfoCard(content: @Composable () -> Unit) {
    val colors = DinizTheme.colors
    Column(Modifier.fillMaxWidth().clip(CARD).background(colors.surface).border(1.dp, colors.border, CARD)) { content() }
}

/** Une ligne de la fiche : icône, titre, valeur à droite, chevron quand elle ouvre quelque chose. */
@Composable
private fun InfoRow(
    icon: ImageVector,
    title: String,
    divided: Boolean,
    value: String? = null,
    tone: Color = DinizTheme.colors.textPrimary,
    chevron: Boolean = true,
    onClick: (() -> Unit)?,
) {
    val colors = DinizTheme.colors
    Column {
        if (divided) Box(Modifier.padding(start = 48.dp).fillMaxWidth().height(1.dp).background(colors.border))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md),
            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)
                .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
                .padding(horizontal = DinizSpacing.md, vertical = DinizSpacing.sm),
        ) {
            Image(rememberVectorPainter(icon), null, colorFilter = ColorFilter.tint(tone), modifier = Modifier.size(20.dp))
            BasicText(title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = tone), modifier = Modifier.weight(1f))
            value?.let { BasicText(it, style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textMuted)) }
            if (chevron && onClick != null) Chevron()
        }
    }
}

/** Qui a donné (ou retiré) de l'aura : leurs visages et leur nombre ; un toucher ouvre la liste. */
@Composable
private fun AuraRow(gave: List<WorkDonor>, took: List<WorkDonor>, divided: Boolean, onOpen: () -> Unit) {
    val colors = DinizTheme.colors
    val empty = gave.isEmpty() && took.isEmpty()
    Column {
        if (divided) Box(Modifier.padding(start = 48.dp).fillMaxWidth().height(1.dp).background(colors.border))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md),
            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)
                .clickable(enabled = !empty, role = Role.Button, onClick = onOpen)
                .padding(horizontal = DinizSpacing.md, vertical = DinizSpacing.sm)
                .semantics(mergeDescendants = true) {
                    contentDescription = if (empty) tr("Personne n'a encore donné d'aura") else tr("Aura reçue : %1\$s ont donné, %2\$s ont retiré", gave.size, took.size)
                },
        ) {
            Image(rememberVectorPainter(Icons.Filled.AutoAwesome), null, colorFilter = ColorFilter.tint(colors.auraText), modifier = Modifier.size(18.dp))
            BasicText(tr("Aura reçue"), style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary), modifier = Modifier.weight(1f))
            if (empty) {
                BasicText(tr("Personne encore"), style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textMuted))
            } else {
                val shown = gave.take(3)
                if (shown.isNotEmpty()) Box(Modifier.size(width = (28 + 20 * (shown.size - 1)).dp, height = 28.dp)) {
                    shown.forEachIndexed { index, donor ->
                        Ringed(donor.avatarUrl, donor.displayName, 28.dp, colors.surface, Modifier.offset(x = (20 * index).dp))
                    }
                }
                BasicText("${gave.size + took.size}", style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textMuted))
                Chevron()
            }
        }
    }
}

/** « Sami au son et Lina à l'image ». */
private fun creditsText(credits: List<app.diniz.core.domain.WorkCredit>): String {
    val parts = credits.map { "${it.displayName} ${it.role}" }
    return if (parts.size <= 1) parts.firstOrNull().orEmpty() else parts.dropLast(1).joinToString(", ") + " et " + parts.last()
}

/** Domaines proposés : les domaines ouverts, et celui de l'œuvre s'il n'en fait plus partie. */
private fun placements(state: WorkInfoState): List<ArtDomain> =
    state.openDomains + listOfNotNull(state.salon?.takeIf { it !in state.openDomains })

/** Le domaine de l'œuvre : publication libre ou un domaine, choisi d'un toucher. */
@Composable
private fun PlacementPanel(current: ArtDomain?, domains: List<ArtDomain>, onPick: (ArtDomain?) -> Unit) {
    val colors = DinizTheme.colors
    DinizBottomPanel(onDismiss = { onPick(current) }) {
        Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.lg), modifier = Modifier.padding(top = DinizSpacing.sm)) {
            Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.xs)) {
                BasicText(tr("Domaine"), style = DinizTextStyles.ui(18.sp, FontWeight.SemiBold).copy(color = colors.textPrimary))
                BasicText(
                    tr("Avec un domaine, son aura compte dans cet art et elle peut entrer en battle. Elle reste toujours sur ton profil."),
                    style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textMuted),
                )
            }
            InfoCard {
                (listOf<ArtDomain?>(null) + domains).forEachIndexed { index, domain ->
                    val on = domain == current
                    Column {
                        if (index > 0) Box(Modifier.padding(start = DinizSpacing.md).fillMaxWidth().height(1.dp).background(colors.border))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                                .selectable(selected = on, role = Role.RadioButton) { onPick(domain) }
                                .padding(horizontal = DinizSpacing.md, vertical = DinizSpacing.sm),
                        ) {
                            Column(Modifier.weight(1f)) {
                                BasicText(domain?.label ?: tr("Libre"), style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary))
                                if (domain == null) BasicText(tr("Ton profil et le fil Général"), style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textMuted))
                            }
                            if (on) Image(rememberVectorPainter(Icons.Filled.CheckCircle), null, colorFilter = ColorFilter.tint(colors.textPrimary), modifier = Modifier.size(22.dp))
                            else Box(Modifier.size(22.dp).border(1.5.dp, colors.border, CircleShape))
                        }
                    }
                }
            }
        }
    }
}

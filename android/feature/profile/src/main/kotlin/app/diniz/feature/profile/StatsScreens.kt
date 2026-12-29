package app.diniz.feature.profile

import app.diniz.core.designsystem.component.DinizAvatar
import app.diniz.core.designsystem.i18n.localPattern
import app.diniz.core.domain.tr
import app.diniz.core.domain.trPlural
import app.diniz.core.designsystem.label.salonLabel
import app.diniz.core.designsystem.component.VideoThumbnail
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Share
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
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
import androidx.core.content.FileProvider
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.diniz.core.designsystem.component.DinizLoadFailure
import app.diniz.core.designsystem.component.DinizLoading
import app.diniz.core.designsystem.label.label
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizRadius
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.LoadState
import app.diniz.core.domain.MediaKind
import app.diniz.core.domain.StatsPeriod
import app.diniz.core.domain.WorkMedia
import app.diniz.core.domain.WorkStats
import coil3.compose.AsyncImage
import java.io.File
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class StatsPage { OVERVIEW, DONORS, WORKS, WORK }

/**
 * Mes statistiques en plein écran : vue d'ensemble, donateurs, œuvres, métriques d'une œuvre.
 * [startWorkId] ouvre directement une œuvre (bouton de l'atelier) ; le retour ferme alors l'écran.
 */
@Composable
internal fun StatsFlow(onClose: () -> Unit, startWorkId: String? = null, viewModel: StatsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var page by rememberSaveable { mutableStateOf(if (startWorkId != null) StatsPage.WORK else StatsPage.OVERVIEW) }
    var workId by rememberSaveable { mutableStateOf(startWorkId) }
    val back = {
        when {
            page == StatsPage.OVERVIEW || (page == StatsPage.WORK && startWorkId != null) -> onClose()
            page == StatsPage.WORK -> page = StatsPage.WORKS
            else -> page = StatsPage.OVERVIEW
        }
    }
    BackHandler(onBack = back)
    Column(Modifier.fillMaxSize().background(DinizTheme.colors.background)) {
        SettingsTopBar(
            title = when (page) {
                StatsPage.OVERVIEW -> tr("Statistiques")
                StatsPage.DONORS -> tr("Aura reçue")
                StatsPage.WORKS -> tr("Par œuvre")
                StatsPage.WORK -> state.work?.takeIf { it.id == workId }?.title ?: tr("Œuvre")
            },
            closes = page == StatsPage.OVERVIEW || startWorkId != null,
            onBack = back,
        )
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = DinizSpacing.xl)
                .padding(bottom = DinizSpacing.xxl),
        ) {
            when (page) {
                StatsPage.OVERVIEW -> Overview(state, viewModel, onOpen = { page = it })
                StatsPage.DONORS -> Donors(state, viewModel)
                StatsPage.WORKS -> Works(state, viewModel) {
                    workId = it
                    page = StatsPage.WORK
                }
                StatsPage.WORK -> workId?.let { WorkDetail(state, viewModel, it) }
            }
        }
    }
}

@Composable
private fun Overview(state: StatsState, viewModel: StatsViewModel, onOpen: (StatsPage) -> Unit) {
    val colors = DinizTheme.colors
    LaunchedEffect(Unit) { viewModel.load() }
    Segmented(
        options = StatsPeriod.entries.map { it.label },
        selected = StatsPeriod.entries.indexOf(state.period),
        onSelect = { viewModel.select(StatsPeriod.entries[it]) },
    )
    val s = state.stats
    when {
        s != null -> {
            SettingsHeader(tr("MON AURA"))
            Tiles(
                listOf(
                    Tile(signed(s.auraReceived), tr("Aura reçue"), s.trendPercent),
                    Tile("${s.donorsCount}", tr("Ont donné")),
                    Tile(number(s.auraNegative), tr("Aura négative")),
                    Tile("${s.followersCount}", tr("Abonnés")),
                ),
            )
            SettingsHeader(tr("MES ŒUVRES"))
            Tiles(listOf(Tile("%,d".format(s.views), tr("Vues")), Tile(percent(s.completionRate), tr("Vues jusqu'au bout"))))
            SettingsHeader(tr("MA GÉNÉROSITÉ"))
            SettingsValue(tr("Aura donnée"), number(s.auraGiven))
            SettingsValue(tr("Créateurs soutenus"), "${s.creatorsSupported}")
            SettingsHeader(tr("DÉTAIL"))
            LinkRow(Icons.Outlined.AutoAwesome, tr("Qui m'a donné de l'aura")) { onOpen(StatsPage.DONORS) }
            LinkRow(Icons.Outlined.Image, tr("Par œuvre")) { onOpen(StatsPage.WORKS) }
            Export(state, viewModel)
            BasicText(
                tr("Le nombre d'abonnés est visible par toi seul."),
                style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textMuted),
                modifier = Modifier.padding(top = DinizSpacing.lg),
            )
        }
        state.loadState == LoadState.FAILED -> DinizLoadFailure(tr("Impossible de charger tes statistiques"), onRetry = viewModel::load)
        else -> DinizLoading()
    }
}

@Composable
private fun Export(state: StatsState, viewModel: StatsViewModel) {
    val colors = DinizTheme.colors
    val context = LocalContext.current
    val path = state.exportPath
    val share = {
        if (path != null) {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fichiers", File(path))
            val send = Intent(Intent.ACTION_SEND).setType("text/csv").putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(Intent.createChooser(send, tr("Exporter mes statistiques")))
        }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(top = DinizSpacing.xl)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DinizSpacing.sm, Alignment.CenterHorizontally),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .border(1.dp, colors.border, CircleShape)
                .clickable(enabled = !state.isExporting, role = Role.Button) { if (path != null) share() else viewModel.export() },
        ) {
            Image(
                rememberVectorPainter(if (path != null) Icons.Outlined.Share else Icons.Outlined.FileDownload), null,
                colorFilter = ColorFilter.tint(colors.textPrimary), modifier = Modifier.size(20.dp),
            )
            BasicText(
                when {
                    path != null -> tr("Partager le fichier CSV")
                    state.isExporting -> tr("Préparation…")
                    else -> tr("Exporter en CSV")
                },
                style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = colors.textPrimary),
            )
        }
        BasicText(
            state.message ?: tr("Aura, vues et œuvres · s'ouvre dans Excel, Numbers ou Sheets"),
            style = DinizTextStyles.ui(DinizFontSize.caption)
                .copy(color = if (state.message == null) colors.textSecondary else colors.auraText, textAlign = TextAlign.Center),
            modifier = Modifier.padding(top = DinizSpacing.xs),
        )
    }
}

@Composable
private fun Donors(state: StatsState, viewModel: StatsViewModel) {
    val colors = DinizTheme.colors
    LaunchedEffect(state.period) { viewModel.loadDonors() }
    Segmented(listOf(tr("Par personne"), tr("Récents")), if (state.donorsByRecent) 1 else 0) { viewModel.sortDonorsByRecent(it == 1) }
    SettingsHeader(tr("%1\$s · %2\$s DONATEURS", state.period.label.uppercase(), state.donors.size))
    if (state.donors.isEmpty()) {
        BasicText(
            tr("Personne ne t'a encore donné d'aura sur cette période."),
            style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary),
        )
    }
    state.sortedDonors.forEach { donor ->
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md),
                modifier = Modifier.padding(vertical = DinizSpacing.sm),
            ) {
                DinizAvatar(donor.avatarUrl, donor.displayName, 36.dp)
                Column(Modifier.weight(1f)) {
                    BasicText(donor.displayName, style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = colors.textPrimary))
                    BasicText(
                        (trPlural("%1\$d fois", "%1\$d fois", donor.giftsCount)) + if (donor.isClose) tr(" · proche") else "",
                        style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary),
                    )
                }
                BasicText(
                    signed(donor.aura),
                    style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold)
                        .copy(color = if (donor.aura >= 0) colors.auraText else colors.textSecondary),
                )
            }
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.border))
        }
    }
    BasicText(
        tr("L'aura donnée est publique : chacun voit aussi ce qu'il a donné."),
        style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textMuted),
        modifier = Modifier.padding(top = DinizSpacing.lg),
    )
}

@Composable
private fun Works(state: StatsState, viewModel: StatsViewModel, onOpen: (String) -> Unit) {
    val colors = DinizTheme.colors
    LaunchedEffect(Unit) { viewModel.loadWorks() }
    SettingsHeader(tr("DEPUIS LA PUBLICATION"))
    if (state.works.isEmpty()) {
        BasicText(tr("Aucune œuvre publiée pour l'instant."), style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary))
    }
    state.works.forEach { work ->
        Column(Modifier.clickable(role = Role.Button) { onOpen(work.id) }) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md),
                modifier = Modifier.padding(vertical = DinizSpacing.sm),
            ) {
                Thumb(work.media, Modifier.size(width = 44.dp, height = 58.dp))
                Column(Modifier.weight(1f)) {
                    BasicText(
                        work.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = colors.textPrimary),
                    )
                    BasicText(
                        if (work.donorsCount > 1) tr("%1\$s vues · %2\$s personnes ont donné", "%,d".format(work.views), work.donorsCount)
                        else tr("%1\$s vues · %2\$s personne a donné", "%,d".format(work.views), work.donorsCount),
                        style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary),
                    )
                }
                BasicText(signed(work.auraPositive), style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = colors.auraText))
                Image(
                    rememberVectorPainter(Icons.AutoMirrored.Filled.KeyboardArrowRight), null,
                    colorFilter = ColorFilter.tint(colors.textMuted), modifier = Modifier.size(20.dp),
                )
            }
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.border))
        }
    }
}

private val publishedFormat = localPattern("dMMMM")

@Composable
private fun WorkDetail(state: StatsState, viewModel: StatsViewModel, workId: String) {
    val colors = DinizTheme.colors
    LaunchedEffect(workId) { viewModel.open(workId) }
    val w: WorkStats = state.work?.takeIf { it.id == workId } ?: return DinizLoading()
    Thumb(w.media, Modifier.padding(top = DinizSpacing.md).fillMaxWidth().aspectRatio(16f / 9f))
    BasicText(
        tr("%1\$s · publiée le %2\$s", w.domain.salonLabel, publishedFormat.format(w.publishedAt.atZone(ZoneId.systemDefault()))),
        style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary),
        modifier = Modifier.padding(top = DinizSpacing.xs),
    )
    SettingsHeader(tr("RÉSUMÉ"))
    Tiles(
        listOf(
            Tile(signed(w.auraPositive + w.auraNegative), tr("Aura"), w.trendTodayPercent, " aujourd'hui"),
            Tile("${w.donorsCount}", tr("Ont donné")),
            Tile("%,d".format(w.views), tr("Vues")),
            Tile(percent(w.completionRate), tr("Jusqu'au bout")),
        ),
    )
    SettingsHeader(tr("D'OÙ VIENNENT LES VUES"))
    SourceBar(tr("Fil"), w.fromFeed)
    // Les vues venues d'un salon, du temps où il existait : montrées seulement s'il y en a.
    if (w.fromSalon > 0) SourceBar(tr("Salon"), w.fromSalon)
    SourceBar(tr("Profil"), w.fromProfile)
    SettingsHeader(tr("DONS SUR CETTE ŒUVRE"))
    SettingsValue(tr("Positifs"), signed(w.auraPositive))
    SettingsValue(tr("Négatifs"), number(w.auraNegative))
    BasicText(
        tr("Visible par toi seul."),
        style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textMuted),
        modifier = Modifier.padding(top = DinizSpacing.lg),
    )
}

// Éléments

private data class Tile(val value: String, val label: String, val trend: Double? = null, val trendSuffix: String = "")

/** Tuiles chiffrées deux par deux ; la tendance s'affiche en « ▲ 12 % », jamais en courbe. */
@Composable
private fun Tiles(tiles: List<Tile>) {
    val colors = DinizTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm)) {
        tiles.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(DinizSpacing.sm)) {
                row.forEach { tile ->
                    Column(
                        Modifier.weight(1f).background(colors.surface, RoundedCornerShape(DinizRadius.md)).padding(DinizSpacing.md),
                    ) {
                        BasicText(
                            tile.value, maxLines = 1,
                            style = DinizTextStyles.ui(DinizFontSize.title, FontWeight.Bold).copy(color = colors.textPrimary, letterSpacing = (-0.8).sp),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(DinizSpacing.xs)) {
                            BasicText(tile.label, style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary))
                            tile.trend?.let {
                                BasicText(
                                    "${if (it >= 0) "▲" else "▼"} ${abs(it).roundToInt()} %${tile.trendSuffix}",
                                    style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.SemiBold).copy(color = colors.textPrimary),
                                )
                            }
                        }
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val colors = DinizTheme.colors
    Row(
        Modifier.padding(top = DinizSpacing.md).fillMaxWidth().background(colors.surface, CircleShape).padding(3.dp),
    ) {
        options.forEachIndexed { index, option ->
            val on = index == selected
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.weight(1f).height(34.dp)
                    .background(if (on) colors.textPrimary else Color.Transparent, CircleShape)
                    .clickable(role = Role.Tab) { onSelect(index) },
            ) {
                BasicText(
                    option,
                    style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold)
                        .copy(color = if (on) colors.onPrimary else colors.textSecondary),
                )
            }
        }
    }
}

@Composable
private fun LinkRow(icon: ImageVector, title: String, onClick: () -> Unit) {
    val colors = DinizTheme.colors
    Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = DinizSpacing.md)) {
            Image(rememberVectorPainter(icon), null, colorFilter = ColorFilter.tint(colors.textPrimary), modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(DinizSpacing.md))
            BasicText(title, style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary), modifier = Modifier.weight(1f))
            Image(
                rememberVectorPainter(Icons.AutoMirrored.Filled.KeyboardArrowRight), null,
                colorFilter = ColorFilter.tint(colors.textMuted), modifier = Modifier.size(20.dp),
            )
        }
        Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.border))
    }
}

@Composable
private fun SourceBar(label: String, share: Double) {
    val colors = DinizTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md),
        modifier = Modifier.padding(vertical = DinizSpacing.xs).semantics { contentDescription = tr("%1\$s : %2\$s des vues", label, percent(share)) },
    ) {
        BasicText(label, style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textPrimary), modifier = Modifier.width(56.dp))
        Box(Modifier.weight(1f).height(6.dp).background(colors.border, CircleShape)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(share.toFloat().coerceIn(0f, 1f)).background(colors.textPrimary, CircleShape))
        }
        BasicText(
            percent(share),
            style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary, textAlign = TextAlign.End),
            modifier = Modifier.width(44.dp),
        )
    }
}

@Composable
private fun Thumb(media: WorkMedia, modifier: Modifier) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.clip(RoundedCornerShape(DinizRadius.sm)).background(DinizTheme.colors.surfaceRaised),
    ) {
        if (media.kind == MediaKind.IMAGE) {
            AsyncImage(model = media.url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            VideoThumbnail(media.url)
        }
    }
}

private fun number(value: Double): String {
    val rounded = (value * 10).roundToInt() / 10.0
    return if (rounded % 1.0 == 0.0) "${rounded.toInt()}" else "%.1f".format(rounded)
}

private fun signed(value: Double) = (if (value > 0) "+" else "") + number(value)

private fun percent(share: Double) = "${(share * 100).roundToInt()} %"

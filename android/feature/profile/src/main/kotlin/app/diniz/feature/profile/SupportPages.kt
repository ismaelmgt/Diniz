package app.diniz.feature.profile

import androidx.compose.foundation.text.TextAutoSize
import app.diniz.core.designsystem.component.DinizLayer
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.foundation.layout.size
import androidx.compose.ui.text.style.TextAlign
import android.content.Intent
import app.diniz.core.designsystem.i18n.localPattern
import app.diniz.core.domain.tr
import app.diniz.core.domain.trPlural
import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Report
import androidx.compose.material.icons.outlined.Share
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.diniz.core.designsystem.component.DinizBottomPanel
import app.diniz.core.designsystem.component.DinizPrimaryButton
import app.diniz.core.designsystem.component.DinizTextField
import androidx.compose.ui.draw.alpha
import app.diniz.core.designsystem.theme.DinizAutoplay
import app.diniz.core.designsystem.theme.DinizMediaQuality
import app.diniz.core.designsystem.theme.DinizNetworkKind
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizPreferences
import app.diniz.core.designsystem.theme.DinizRadius
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.designsystem.theme.DinizThemeChoice
import app.diniz.core.designsystem.theme.InfiniteAutoFork
import app.diniz.core.designsystem.theme.InfiniteAutoPath
import app.diniz.core.domain.ReportKind
import app.diniz.core.domain.ReportReason
import java.io.File
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Apparence : thème (système, clair, sombre). */
@Composable
internal fun AppearancePage() {
    SettingsHeader(tr("THÈME"))
    // Une ligne par thème, la coche sur celui en cours (comme l'iPhone).
    DinizThemeChoice.entries.forEach { option ->
        SettingsCheckRow(option.label, isOn = DinizPreferences.theme == option) { DinizPreferences.updateTheme(option) }
    }
    SettingsNote(tr("Système suit le réglage clair ou sombre du téléphone."))
}

/** Un choix parmi d'autres, en liste : son nom, la coche s'il est en cours, un filet dessous. */
@Composable
internal fun SettingsCheckRow(title: String, isOn: Boolean, onSelect: () -> Unit) {
    val colors = DinizTheme.colors
    Column(Modifier.fillMaxWidth().selectable(isOn, role = Role.RadioButton, onClick = onSelect)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = DinizSpacing.md)) {
            BasicText(title, style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary), modifier = Modifier.weight(1f))
            if (isOn) {
                Image(
                    rememberVectorPainter(Icons.Filled.Check), null,
                    colorFilter = ColorFilter.tint(colors.textPrimary), modifier = Modifier.size(20.dp),
                )
            }
        }
        Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.border))
    }
}

/** Lecture et données : défilement automatique du Général et de l'Infinite, lecture automatique, son au démarrage, cache. */
@Composable
internal fun PlaybackPage(support: SupportViewModel) {
    val state by support.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(Unit) { support.measureCache() }
    SettingsHeader(tr("DÉFILEMENT AUTOMATIQUE"))
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(vertical = DinizSpacing.md)
            .toggleable(DinizPreferences.autoScroll, role = Role.Switch) { DinizPreferences.updateAutoScroll(it) },
    ) {
        SettingsLabel(tr("Dans le Général"), tr("Chaque œuvre laisse place à la suivante"), Modifier.weight(1f))
        Switch(DinizPreferences.autoScroll)
    }
    if (DinizPreferences.autoScroll) {
        SettingsChoice(
            DinizPreferences.autoScrollPhotoChoices, DinizPreferences.autoScrollPhotoSeconds,
            { tr("%1\$d s", it) }, DinizPreferences::updateAutoScrollPhotoSeconds,
        )
        SettingsNote(tr("Une photo reste ce temps-là ; une vidéo va jusqu'au bout. Toucher l'écran met en pause."))
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(vertical = DinizSpacing.md)
            .toggleable(DinizPreferences.infiniteAuto, role = Role.Switch) { DinizPreferences.updateInfiniteAuto(it) },
    ) {
        SettingsLabel(tr("Dans l'Infinite"), tr("De suite en suite, puis le fil suivant"), Modifier.weight(1f))
        Switch(DinizPreferences.infiniteAuto)
    }
    if (DinizPreferences.infiniteAuto) {
        SettingsHeader(tr("LE CHEMIN"))
        SettingsChoice(InfiniteAutoPath.entries, DinizPreferences.infinitePath, { it.label }, DinizPreferences::updateInfinitePath)
        if (DinizPreferences.infinitePath == InfiniteAutoPath.DEPTH) {
            SettingsHeader(tr("AUX EMBRANCHEMENTS"))
            InfiniteAutoFork.entries.forEach { fork ->
                SettingsCheckRow(fork.label, isOn = DinizPreferences.infiniteFork == fork) { DinizPreferences.updateInfiniteFork(fork) }
            }
            SettingsHeader(tr("LA LONGUEUR D'UN FIL"))
            SettingsChoice(
                DinizPreferences.infiniteLengthChoices, DinizPreferences.infiniteLength,
                { if (it == 0) tr("Le fil entier") else trPlural("%1\$d œuvres", "%1\$d œuvre", it) }, DinizPreferences::updateInfiniteLength,
            )
        }
        SettingsNote(tr("Une œuvre déjà vue n'est jamais rejouée ; un fil compte 200 œuvres au plus."))
    }
    SettingsHeader(tr("QUALITÉ DES MÉDIAS"))
    val limited = DinizPreferences.limitedPlan
    SettingsLabel(tr("Wi‑Fi"), null, Modifier.padding(top = DinizSpacing.sm))
    SettingsChoice(DinizMediaQuality.entries, DinizPreferences.qualityWifi, { it.label }, { DinizPreferences.updateQuality(DinizNetworkKind.WIFI, it) })
    SettingsLabel(tr("Données mobiles"), null, Modifier.padding(top = DinizSpacing.sm))
    SettingsChoice(
        DinizMediaQuality.entries, DinizPreferences.qualityCellular, { it.label },
        { DinizPreferences.updateQuality(DinizNetworkKind.CELLULAR, it) }, enabled = !limited,
    )
    SettingsLabel(tr("À l'étranger"), tr("En itinérance, ou avec l'économiseur de données"), Modifier.padding(top = DinizSpacing.sm))
    SettingsChoice(
        DinizMediaQuality.entries, DinizPreferences.qualityAbroad, { it.label },
        { DinizPreferences.updateQuality(DinizNetworkKind.ABROAD, it) }, enabled = !limited,
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(vertical = DinizSpacing.md)
            .toggleable(limited, role = Role.Switch) { DinizPreferences.updateLimitedPlan(it) },
    ) {
        SettingsLabel(tr("Forfait limité"), tr("Carte prépayée : tout en économie hors Wi‑Fi"), Modifier.weight(1f))
        Switch(limited)
    }
    SettingsNote(tr("Adaptative : la vidéo suit le débit pendant la lecture. Économie : photos et vidéos plus légères, sans lecture automatique ni préchargement."))
    SettingsHeader(tr("LECTURE AUTOMATIQUE DES VIDÉOS"))
    SettingsChoice(DinizAutoplay.entries, DinizPreferences.autoplay, { it.label }, DinizPreferences::updateAutoplay)
    SettingsNote(tr("Wi‑Fi : sur le réseau mobile, une vidéo attend que tu la touches."))
    SettingsHeader(tr("SON"))
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(vertical = DinizSpacing.md)
            .toggleable(!DinizPreferences.muted, role = Role.Switch) { DinizPreferences.updateMuted(!it) },
    ) {
        SettingsLabel(tr("Son au démarrage"), tr("Le bouton muet d'une vidéo change aussi ce réglage"), Modifier.weight(1f))
        Switch(!DinizPreferences.muted)
    }
    SettingsHeader(tr("STOCKAGE"))
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = DinizSpacing.md)) {
        SettingsLabel(tr("Cache"), Formatter.formatShortFileSize(context, state.cacheBytes), Modifier.weight(1f))
        SettingsPill(tr("Vider"), enabled = state.cacheBytes > 0) { support.clearCache() }
    }
    SettingsNote(tr("Les œuvres déjà vues se rechargeront depuis le réseau."))
}

/**
 * Paramètres › Décrire les images : la description lue à la place d'une image par le lecteur d'écran (TalkBack),
 * le rappel avant de publier, et la pastille ALT en regardant.
 */
@Composable
internal fun ImageDescriptionsPage() {
    BasicText(
        tr("Une description dit ce qu'on voit sur l'image. Le lecteur d'écran la lit à voix haute aux personnes aveugles ou malvoyantes, à la place de l'image."),
        style = DinizTextStyles.ui(DinizFontSize.body).copy(color = DinizTheme.colors.textSecondary),
        modifier = Modifier.padding(vertical = DinizSpacing.lg),
    )
    SettingsHeader(tr("MES PUBLICATIONS"))
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(vertical = DinizSpacing.md)
            .toggleable(DinizPreferences.describeReminder, role = Role.Switch) { DinizPreferences.updateDescribeReminder(it) },
    ) {
        SettingsLabel(
            tr("Me rappeler de décrire"), tr("Avant de publier une image sans description, on te la demande une fois"), Modifier.weight(1f),
        )
        Switch(DinizPreferences.describeReminder)
    }
    SettingsNote(tr("Tu l'écris dans Diffuser, avant de publier. Ensuite : « ••• » sur ton œuvre, puis Modifier."))
    SettingsHeader(tr("EN REGARDANT"))
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(vertical = DinizSpacing.md)
            .toggleable(DinizPreferences.showDescriptions, role = Role.Switch) { DinizPreferences.updateShowDescriptions(it) },
    ) {
        SettingsLabel(
            tr("Montrer les descriptions"), tr("Une pastille ALT sur les images décrites ; la toucher affiche la description"), Modifier.weight(1f),
        )
        Switch(DinizPreferences.showDescriptions)
    }
}

/** Aide et signalement : signaler un problème, suivre ses signalements, relire la charte. */
@Composable
internal fun HelpPage(support: SupportViewModel, onCharter: () -> Unit) {
    val state by support.state.collectAsStateWithLifecycle()
    val colors = DinizTheme.colors
    var isReporting by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { support.loadReports() }
    SettingsHeader(tr("SIGNALER"))
    SettingsRow(Icons.Outlined.Report, tr("Signaler un problème"), tr("Un bug, quelque chose qui ne va pas")) { isReporting = true }
    SettingsNote(tr("Une œuvre : « i » puis Signaler. Un compte : « … » sur son profil."))
    SettingsHeader(tr("MES SIGNALEMENTS"))
    if (state.reports.isEmpty()) SettingsNote(tr("Aucun signalement envoyé."))
    val dates = remember { localPattern("dMMMyyyy").withZone(ZoneId.systemDefault()) }
    state.reports.forEach { report ->
        Column {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = DinizSpacing.md)) {
                SettingsLabel(report.targetLabel, "${report.reason.label} · ${dates.format(report.createdAt)}", Modifier.weight(1f))
                BasicText(
                    if (report.isReviewed) tr("Examiné") else tr("Reçu"),
                    style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.Medium).copy(color = colors.textSecondary),
                )
            }
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.border))
        }
    }
    SettingsHeader(tr("RÈGLES"))
    SettingsRow(Icons.AutoMirrored.Filled.MenuBook, tr("Charte de Diniz"), null, onClick = onCharter)
    if (isReporting) {
        ReportPanel(ReportKind.PROBLEM, "", tr("Décris ce qui ne va pas : l'équipe le lira."), support) {
            isReporting = false
            support.loadReports()
        }
    }
}

/** Mes données : télécharger son archive, importer depuis Instagram. */
@Composable
internal fun MyDataPage(support: SupportViewModel, onImport: () -> Unit) {
    val state by support.state.collectAsStateWithLifecycle()
    SettingsHeader(tr("EXPORTER"))
    ArchiveRow(support)
    SettingsNote(tr("Un fichier zip : tes œuvres en original, leurs textes et crédits, les auras reçues et données."))
    SettingsHeader(tr("IMPORTER"))
    SettingsRow(Icons.Outlined.FileDownload, tr("Importer depuis Instagram"), tr("Tes publications, avec ton accord"), onClick = onImport)
    state.message?.let { SettingsNote(it, alert = true) }
}

/** Supprimer le compte : ce qui disparaît, l'archive d'abord, puis confirmation par l'identifiant. */
@Composable
internal fun DeleteAccountPage(support: SupportViewModel, handle: String, onDeleted: () -> Unit) {
    val state by support.state.collectAsStateWithLifecycle()
    val colors = DinizTheme.colors
    var typed by remember { mutableStateOf("") }
    LaunchedEffect(state.isDeleted) { if (state.isDeleted) onDeleted() }
    val matches = typed.trim().lowercase().removePrefix("@") == handle
    Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm), modifier = Modifier.padding(top = DinizSpacing.lg)) {
        val body = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary)
        BasicText(
            tr("Tes œuvres, ton aura et tes abonnements disparaissent. Les auras que tu as données restent chez ceux qui les ont reçues."),
            style = body,
        )
        BasicText(
            tr("Ton compte devient invisible tout de suite et il est effacé dans 30 jours. Si tu te reconnectes d'ici là, tout revient."),
            style = body,
        )
    }
    SettingsHeader(tr("AVANT DE PARTIR"))
    ArchiveRow(support)
    SettingsHeader(tr("CONFIRMER"))
    DinizTextField(typed, { typed = it }, tr("Tape @%1\$s", handle))
    state.message?.let { SettingsNote(it, alert = true) }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.padding(top = DinizSpacing.xl).fillMaxWidth().heightIn(min = 48.dp)
            .background(if (matches) colors.live else colors.live.copy(alpha = 0.4f), CircleShape)
            .clickable(enabled = matches && !state.isDeleting, role = Role.Button) { support.deleteAccount(typed) },
    ) {
        BasicText(
            if (state.isDeleting) tr("Suppression…") else tr("Supprimer mon compte"),
            style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = colors.onLive),
        )
    }
}

/** Signaler un compte depuis un autre écran que son profil (le « ••• » d'une story) : la même feuille. */
@Composable
fun AccountReportPanel(handle: String, name: String, onDismiss: () -> Unit) {
    val support: SupportViewModel = androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel(key = "signaler-compte") // i18n: clé interne
    ReportPanel(ReportKind.ACCOUNT, handle, tr("Compte de %1\$s (@%2\$s)", name, handle), support, onDismiss)
}

/** Signaler une œuvre, un compte ou un problème : un motif, quelques mots si besoin, envoyer. */
@Composable
internal fun ReportPanel(kind: ReportKind, target: String, subject: String, support: SupportViewModel, onDismiss: () -> Unit) {
    val state by support.state.collectAsStateWithLifecycle()
    val colors = DinizTheme.colors
    var reason by remember { mutableStateOf<ReportReason?>(null) }
    var details by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { support.resetReport() }
    val close = { support.resetReport(); onDismiss() }
    // Une feuille de signalement : refermée après un quart d'heure dehors.
    DinizBottomPanel(onDismiss = close, scrollable = true, layer = DinizLayer.READING) {
        val title = DinizTextStyles.ui(DinizFontSize.workTitle, FontWeight.Bold).copy(color = colors.textPrimary)
        if (state.isSent) {
            // Comme l'iPhone : une coche, le merci, où le retrouver.
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(DinizSpacing.md),
                modifier = Modifier.fillMaxWidth().padding(top = DinizSpacing.xl),
            ) {
                Image(
                    rememberVectorPainter(Icons.Outlined.CheckCircle), contentDescription = null,
                    colorFilter = ColorFilter.tint(colors.textPrimary), modifier = Modifier.size(40.dp),
                )
                BasicText(tr("Merci, c'est reçu"), style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = colors.textPrimary))
                BasicText(
                    tr("Tu le retrouves dans Paramètres → Aide et signalement."),
                    style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary, textAlign = TextAlign.Center),
                )
                DinizPrimaryButton(tr("Fermer"), onClick = close)
            }
            return@DinizBottomPanel
        }
        BasicText(if (kind == ReportKind.PROBLEM) tr("Signaler un problème") else tr("Signaler"), style = title)
        BasicText(subject, style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary))
        SettingsHeader(tr("POURQUOI"))
        Column {
            kind.reasons.forEach { option ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().selectable(reason == option, role = Role.RadioButton) { reason = option }
                        .padding(vertical = DinizSpacing.md),
                ) {
                    BasicText(
                        option.label,
                        style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary),
                        modifier = Modifier.weight(1f),
                    )
                    if (reason == option) BasicText("✓", style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary))
                }
                Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.border))
            }
        }
        SettingsHeader(if (kind == ReportKind.PROBLEM) tr("CE QUI SE PASSE") else tr("PRÉCISIONS (FACULTATIF)"))
        BasicTextField(
            value = details,
            onValueChange = { details = it.take(1000) },
            textStyle = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary),
            cursorBrush = SolidColor(colors.textPrimary),
            minLines = 3,
            modifier = Modifier.fillMaxWidth().background(colors.surface, RoundedCornerShape(DinizRadius.md)).padding(DinizSpacing.md),
            decorationBox = { field ->
                if (details.isEmpty()) {
                    BasicText(
                        tr("Quelques mots"),
                        style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textMuted),
                    )
                }
                field()
            },
        )
        state.reportMessage?.let {
            BasicText(it, style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.auraText))
        }
        val canSend = reason != null && (kind != ReportKind.PROBLEM || details.isNotBlank())
        DinizPrimaryButton(
            if (state.isSending) tr("Envoi…") else tr("Envoyer"),
            onClick = { reason?.let { support.report(kind, target, it, details) } },
            enabled = canSend && !state.isSending,
        )
        BasicText(
            tr("Ton signalement reste privé : la personne signalée ne sait pas qu'il vient de toi."),
            style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textMuted),
        )
    }
}

// Éléments communs des pages

@Composable
private fun ArchiveRow(support: SupportViewModel) {
    val state by support.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val path = state.archivePath
    if (path != null) {
        SettingsRow(Icons.Outlined.Share, tr("Enregistrer mon archive"), tr("Prête")) {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fichiers", File(path))
            val send = Intent(Intent.ACTION_SEND).setType("application/zip").putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(Intent.createChooser(send, tr("Mon archive Diniz")))
        }
    } else {
        SettingsRow(
            Icons.Outlined.FileDownload, tr("Télécharger mon archive"),
            if (state.isPreparingArchive) tr("Préparation…") else null,
        ) { if (!state.isPreparingArchive) support.prepareArchive() }
    }
}

/** Choix exclusif en capsules (thème, taille, lecture auto). */
@Composable
private fun <T> SettingsChoice(
    options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit, enabled: Boolean = true,
) {
    val colors = DinizTheme.colors
    Row(
        horizontalArrangement = Arrangement.spacedBy(DinizSpacing.xs),
        modifier = Modifier.fillMaxWidth().padding(vertical = DinizSpacing.sm).alpha(if (enabled) 1f else 0.4f),
    ) {
        options.forEach { option ->
            val on = option == selected
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.weight(1f).heightIn(min = 36.dp)
                    .background(if (on) colors.textPrimary else colors.surface, CircleShape)
                    .selectable(on, enabled = enabled, role = Role.RadioButton) { onSelect(option) },
            ) {
                BasicText(
                    label(option),
                    maxLines = 1,
                    // Comme l'iPhone : une ligne, le texte rétrécit (jusqu'à 0,8) plutôt que d'être coupé.
                    autoSize = TextAutoSize.StepBased(minFontSize = DinizFontSize.body * 0.8f, maxFontSize = DinizFontSize.body),
                    style = DinizTextStyles.ui(DinizFontSize.body, if (on) FontWeight.SemiBold else FontWeight.Normal)
                        .copy(color = if (on) colors.onPrimary else colors.textPrimary),
                )
            }
        }
    }
}

@Composable
private fun SettingsLabel(title: String, detail: String?, modifier: Modifier = Modifier) {
    val colors = DinizTheme.colors
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        BasicText(title, style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary))
        if (detail != null) BasicText(detail, style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary))
    }
}

@Composable
internal fun SettingsNote(text: String, alert: Boolean = false) {
    val colors = DinizTheme.colors
    BasicText(
        text,
        style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = if (alert) colors.auraText else colors.textMuted),
        modifier = Modifier.padding(top = DinizSpacing.xs),
    )
}

@Composable
private fun SettingsPill(title: String, enabled: Boolean, onClick: () -> Unit) {
    val colors = DinizTheme.colors
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.height(32.dp).border(1.dp, colors.border, CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = DinizSpacing.md),
    ) {
        BasicText(title, style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = colors.textPrimary))
    }
}

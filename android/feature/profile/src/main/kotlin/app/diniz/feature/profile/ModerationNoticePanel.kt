package app.diniz.feature.profile

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.diniz.core.designsystem.component.DinizBottomPanel
import app.diniz.core.designsystem.component.DinizLayer
import app.diniz.core.designsystem.component.DinizLoadFailure
import app.diniz.core.designsystem.component.DinizLoading
import app.diniz.core.designsystem.component.DinizPrimaryButton
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizRadius
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.ModerationNotice
import app.diniz.core.domain.ModerationNotice.Action
import app.diniz.core.domain.ModerationNotice.Target
import app.diniz.core.domain.tr
import app.diniz.core.domain.trPlural
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.launch

/**
 * Une décision de modération qui me concerne, lue depuis l'activité (comme `ModerationNoticeSheet` sur l'iPhone).
 * L'auteur lit la règle et la motivation, et peut contester pendant six mois ; celui qui avait signalé lit la suite
 * donnée. Jamais qui a modéré, ni qui a signalé. Un glissé vers le bas referme d'abord le clavier, puis le panneau.
 */
@Composable
internal fun ModerationNoticePanel(viewModel: NotificationsViewModel, decisionId: String, onDismiss: () -> Unit) {
    val colors = DinizTheme.colors
    val scope = rememberCoroutineScope()
    var notice by remember { mutableStateOf<ModerationNotice?>(null) }
    var failed by remember { mutableStateOf(false) }
    var appealing by remember { mutableStateOf(false) }
    var statement by remember { mutableStateOf("") }
    var refusal by remember { mutableStateOf<String?>(null) }
    var sending by remember { mutableStateOf(false) }
    val writing = remember { FocusRequester() }

    suspend fun load() {
        failed = false
        val found = viewModel.moderationNotice(decisionId)
        if (found != null) notice = found else if (notice == null) failed = true
    }

    LaunchedEffect(decisionId) { load() }
    LaunchedEffect(appealing) { if (appealing) runCatching { writing.requestFocus() } }

    DinizBottomPanel(onDismiss = onDismiss, scrollable = true, layer = DinizLayer.WORK) {
        Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.lg), modifier = Modifier.padding(top = DinizSpacing.md)) {
            val n = notice
            when {
                n != null -> {
                    BasicText(
                        title(n),
                        style = DinizTextStyles.ui(22.sp, FontWeight.Bold).copy(color = colors.textPrimary, letterSpacing = (-0.4).sp),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.md)) {
                        if (n.targetLabel.isNotEmpty()) NoticeLine(Icons.Outlined.Description, "« ${n.targetLabel} »")
                        NoticeLine(Icons.Outlined.CalendarToday, date(n.createdAt, FormatStyle.LONG))
                        if (n.isAuthor) {
                            if (n.isAutomated) {
                                NoticeLine(Icons.Outlined.Memory, tr("Décision de l'examen automatique. Si tu la contestes, une personne la revoit."))
                            }
                            if (n.rule.isNotEmpty()) NoticeLine(Icons.AutoMirrored.Outlined.MenuBook, n.rule)
                        } else {
                            NoticeLine(Icons.Outlined.Flag, outcome(n))
                        }
                    }
                    if (n.isAuthor && n.statement.isNotEmpty()) {
                        BasicText(
                            n.statement,
                            style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary),
                            modifier = Modifier.fillMaxWidth().background(colors.surface, RoundedCornerShape(DinizRadius.md)).padding(DinizSpacing.md),
                        )
                    }
                    n.appeal?.let { AppealState(it) }
                    if (appealing) {
                        val trimmed = statement.trim()
                        val canSend = !sending && trimmed.length >= ModerationNotice.MIN_APPEAL_LENGTH
                        Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm)) {
                            BasicTextField(
                                value = statement,
                                onValueChange = { statement = it.take(2000) },
                                textStyle = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary),
                                cursorBrush = SolidColor(colors.textPrimary),
                                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                                minLines = 3,
                                maxLines = 8,
                                modifier = Modifier.fillMaxWidth().focusRequester(writing)
                                    .background(colors.surface, RoundedCornerShape(DinizRadius.md)).padding(DinizSpacing.md),
                                decorationBox = { field ->
                                    if (statement.isEmpty()) {
                                        BasicText(
                                            tr("Pourquoi cette décision te paraît injuste ?"),
                                            style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textMuted),
                                        )
                                    }
                                    field()
                                },
                            )
                            BasicText(
                                refusal ?: tr("Une phrase au moins. Une personne de l'équipe lira ta réponse."),
                                style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = if (refusal == null) colors.textSecondary else colors.live),
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.xs)) {
                            DinizPrimaryButton(
                                tr("Envoyer le recours"),
                                enabled = canSend,
                                modifier = Modifier.heightIn(min = 52.dp),
                                onClick = {
                                    scope.launch {
                                        sending = true
                                        refusal = viewModel.appeal(n.id, trimmed)
                                        sending = false
                                        if (refusal == null) {
                                            appealing = false
                                            statement = ""
                                            load()
                                        }
                                    }
                                },
                            )
                            SecondaryButton(tr("Annuler")) {
                                appealing = false
                                refusal = null
                            }
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.xs), modifier = Modifier.padding(top = DinizSpacing.sm)) {
                            val until = n.appealUntil
                            if (n.canAppeal && until != null) {
                                DinizPrimaryButton(tr("Contester"), modifier = Modifier.heightIn(min = 52.dp), onClick = { appealing = true })
                                BasicText(
                                    tr("Tu peux contester jusqu'au %1\$s.", date(until, FormatStyle.LONG)),
                                    style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary, textAlign = TextAlign.Center),
                                    modifier = Modifier.fillMaxWidth().padding(bottom = DinizSpacing.xs),
                                )
                                SecondaryButton(tr("Fermer"), onDismiss)
                            } else {
                                DinizPrimaryButton(tr("Fermer"), modifier = Modifier.heightIn(min = 52.dp), onClick = onDismiss)
                            }
                        }
                    }
                }
                failed -> DinizLoadFailure(
                    tr("Impossible de charger cette décision"),
                    onRetry = { scope.launch { load() } },
                    modifier = Modifier.height(200.dp),
                )
                else -> DinizLoading(Modifier.fillMaxWidth().height(120.dp))
            }
        }
    }
}

@Composable
private fun NoticeLine(icon: ImageVector, text: String) {
    val colors = DinizTheme.colors
    Row(horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md)) {
        Box(contentAlignment = Alignment.TopCenter, modifier = Modifier.width(22.dp)) {
            Image(
                rememberVectorPainter(icon), contentDescription = null,
                colorFilter = ColorFilter.tint(colors.textSecondary), modifier = Modifier.padding(top = 1.dp).size(17.dp),
            )
        }
        BasicText(text, style = DinizTextStyles.ui((DinizFontSize.body.value + 1).sp).copy(color = colors.textSecondary))
    }
}

/** Mon recours : en examen, ou son issue motivée. */
@Composable
private fun AppealState(appeal: ModerationNotice.Appeal) {
    val colors = DinizTheme.colors
    Column(
        verticalArrangement = Arrangement.spacedBy(DinizSpacing.xs),
        modifier = Modifier.fillMaxWidth().border(1.dp, colors.border, RoundedCornerShape(DinizRadius.md)).padding(DinizSpacing.md),
    ) {
        val title = when (appeal.outcome) {
            null -> tr("Ton recours du %1\$s est en examen.", date(appeal.createdAt, FormatStyle.MEDIUM))
            ModerationNotice.Appeal.Outcome.UPHELD -> tr("Recours examiné : la décision est maintenue.")
            ModerationNotice.Appeal.Outcome.OVERTURNED -> tr("Recours examiné : la décision est levée.")
        }
        BasicText(title, style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = colors.textPrimary))
        if (appeal.response.isNotEmpty()) {
            BasicText(appeal.response, style = DinizTextStyles.ui((DinizFontSize.body.value + 1).sp).copy(color = colors.textSecondary))
        }
    }
}

@Composable
private fun SecondaryButton(title: String, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick),
    ) {
        BasicText(title, style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.Medium).copy(color = DinizTheme.colors.textPrimary))
    }
}

private fun date(at: Instant, style: FormatStyle): String =
    DateTimeFormatter.ofLocalizedDate(style).withZone(ZoneId.systemDefault()).format(at)

private fun title(n: ModerationNotice): String {
    if (!n.isAuthor) return tr("Ton signalement a été examiné")
    return when (n.action) {
        Action.REMOVE -> if (n.target == Target.SOUND) tr("Ton son a été retiré") else tr("Ton œuvre a été retirée")
        Action.MASK -> if (n.target == Target.SOUND) tr("Ton son est coupé le temps de l'examen") else tr("Ton œuvre est masquée le temps de l'examen")
        Action.BLUR -> tr("Ton œuvre est floutée derrière un avertissement")
        Action.WARN -> tr("Un avertissement de l'équipe")
        Action.SUSPEND -> n.days?.let { trPlural("Ton compte est suspendu %1\$d jours", "Ton compte est suspendu %1\$d jour", it) }
            ?: tr("Ton compte est suspendu")
        Action.RESTORE ->
            if (n.target == Target.ACCOUNT || n.target == Target.MESSAGE) tr("Ta suspension est levée") else tr("Ton œuvre est rendue")
        Action.DISMISS -> tr("Rien n'a été retiré")
    }
}

/** Ce que lit celui qui avait signalé : la suite donnée, sans la motivation. */
private fun outcome(n: ModerationNotice): String = when (n.action) {
    Action.REMOVE -> tr("Ce que tu as signalé a été retiré.")
    Action.MASK -> tr("Ce que tu as signalé est masqué le temps de l'examen.")
    Action.BLUR -> tr("Ce que tu as signalé est désormais flouté derrière un avertissement.")
    Action.WARN -> tr("Son auteur a reçu un avertissement.")
    Action.SUSPEND -> tr("Le compte en cause a été suspendu.")
    Action.RESTORE -> tr("Après examen, ce que tu as signalé a été rendu.")
    Action.DISMISS -> tr("Après examen, rien n'a été retiré : cela respecte les règles de Diniz.")
}

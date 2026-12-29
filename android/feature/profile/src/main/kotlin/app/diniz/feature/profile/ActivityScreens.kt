package app.diniz.feature.profile

import androidx.activity.compose.BackHandler
import app.diniz.core.domain.tr
import app.diniz.core.domain.trPlural
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Balance
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.diniz.core.designsystem.component.DinizAvatar
import app.diniz.core.designsystem.component.DinizLoadFailure
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.ActivityItem
import app.diniz.core.domain.ActivityItem.Kind
import app.diniz.core.domain.LoadState
import app.diniz.core.domain.NotificationSettings
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Cloche du Profil : un simple point quand il y a du nouveau, jamais de chiffre. */
@Composable
internal fun ActivityBell(hasUnread: Boolean, onClick: () -> Unit) {
    val colors = DinizTheme.colors
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(44.dp).clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = if (hasUnread) tr("Activité, du nouveau") else tr("Activité") },
    ) {
        Image(rememberVectorPainter(Icons.Outlined.Notifications), null, colorFilter = ColorFilter.tint(colors.textPrimary), modifier = Modifier.size(24.dp))
        if (hasUnread) {
            Box(Modifier.offset(x = 8.dp, y = (-8).dp).size(8.dp).background(colors.textPrimary, CircleShape))
        }
    }
}

/** Mon activité : aujourd'hui, cette semaine, plus ancien. */
@Composable
internal fun ActivityFlow(onClose: () -> Unit, viewModel: NotificationsViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val colors = DinizTheme.colors
    // Une ligne de modération ouverte : la décision qu'elle désigne.
    var readingNotice by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { viewModel.open() }
    BackHandler(onBack = onClose)
    Column(Modifier.fillMaxSize().background(colors.background)) {
        SettingsTopBar(title = tr("Activité"), closes = true, onBack = onClose)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = DinizSpacing.xl).padding(bottom = DinizSpacing.xxl)) {
            when {
                state.loadState == LoadState.FAILED -> DinizLoadFailure(tr("Impossible de charger ton activité"), onRetry = { viewModel.open() })
                state.items.isEmpty() && state.loadState == LoadState.LOADED -> BasicText(
                    tr("Rien de nouveau pour l'instant. L'aura reçue, les défis et les demandes arriveront ici."),
                    style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary),
                    modifier = Modifier.padding(top = DinizSpacing.xl),
                )
            }
            val zone = ZoneId.systemDefault()
            val today = LocalDate.now(zone)
            val weekAgo = Instant.now().minus(Duration.ofDays(7))
            listOf(
                tr("AUJOURD'HUI") to state.items.filter { it.createdAt.atZone(zone).toLocalDate() == today },
                tr("CETTE SEMAINE") to state.items.filter { it.createdAt.atZone(zone).toLocalDate() != today && it.createdAt >= weekAgo },
                tr("PLUS ANCIEN") to state.items.filter { it.createdAt < weekAgo },
            ).filter { it.second.isNotEmpty() }.forEach { (title, items) ->
                SettingsHeader(title)
                items.forEach { item ->
                    // Le bouton au bout de la ligne : lire une décision de modération.
                    val action: Pair<String, () -> Unit>? =
                        if (item.kind in moderationKinds && item.ref.isNotEmpty()) tr("Lire") to { readingNotice = item.ref } else null
                    // Glisser une ligne vers la droite l'efface, sans confirmation ; ses boutons restent actifs.
                    key(item.id) {
                        SwipeToErase(onErase = { viewModel.remove(item) }) { ActivityRow(item, action) }
                    }
                }
            }
        }
    }
    readingNotice?.let { id -> ModerationNoticePanel(viewModel, id, onDismiss = { readingNotice = null }) }
}

/**
 * Une ligne de l'activité qu'on efface d'un glissé vers la droite (dans toutes les langues : la disposition ne se
 * retourne pas) : la corbeille apparaît derrière elle ; lâchée assez loin, elle est effacée, sinon elle revient.
 */
@Composable
private fun SwipeToErase(onErase: () -> Unit, content: @Composable () -> Unit) {
    val colors = DinizTheme.colors
    val threshold = with(LocalDensity.current) { 96.dp.toPx() }
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    Box(Modifier.fillMaxWidth()) {
        if (offset.value > 0f) {
            Box(contentAlignment = AbsoluteAlignment.CenterLeft, modifier = Modifier.matchParentSize().background(colors.live)) {
                Image(
                    rememberVectorPainter(Icons.Outlined.Delete), contentDescription = null,
                    colorFilter = ColorFilter.tint(Color.White), modifier = Modifier.padding(start = DinizSpacing.lg).size(22.dp),
                )
            }
        }
        Box(
            Modifier
                .absoluteOffset { IntOffset(offset.value.roundToInt(), 0) }
                .background(colors.background)
                .draggable(
                    orientation = Orientation.Horizontal,
                    state = rememberDraggableState { delta ->
                        val wasPast = offset.value > threshold
                        val next = (offset.value + delta).coerceAtLeast(0f)
                        scope.launch { offset.snapTo(next) }
                        if ((next > threshold) != wasPast) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    },
                    onDragStopped = {
                        if (offset.value > threshold) onErase()
                        offset.animateTo(0f)
                    },
                )
                .semantics { customActions = listOf(CustomAccessibilityAction(tr("Effacer")) { onErase(); true }) },
        ) {
            content()
        }
    }
}

/** Les lignes qui ouvrent une décision de modération ([ActivityItem.ref] : son identifiant). */
private val moderationKinds = setOf(Kind.MODERATION_DECISION, Kind.REPORT_OUTCOME, Kind.APPEAL_OUTCOME)

@Composable
private fun ActivityRow(item: ActivityItem, action: Pair<String, () -> Unit>? = null) {
    val colors = DinizTheme.colors
    Column {
        Row(
            horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md),
            verticalAlignment = if (action == null) Alignment.Top else Alignment.CenterVertically,
            modifier = Modifier.padding(vertical = DinizSpacing.sm),
        ) {
            if (item.actorName.isEmpty()) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.size(34.dp).background(colors.surface, CircleShape)) {
                    val icon = when (item.kind) {
                        Kind.BATTLE_RESULT -> Icons.Outlined.Flag
                        Kind.NEW_LOGIN -> Icons.Outlined.Shield
                        Kind.MODERATION_DECISION -> Icons.Outlined.Shield
                        Kind.REPORT_OUTCOME -> Icons.Outlined.Flag
                        Kind.APPEAL_OUTCOME -> Icons.Outlined.Balance
                        else -> Icons.Outlined.Notifications
                    }
                    Image(rememberVectorPainter(icon), null, colorFilter = ColorFilter.tint(colors.textPrimary), modifier = Modifier.size(18.dp))
                }
            } else {
                DinizAvatar(item.actorAvatarUrl, item.actorName, 34.dp)
            }
            Column(Modifier.weight(1f)) {
                BasicText(sentence(item), style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary))
                BasicText(ago(item.createdAt), style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary))
            }
            if (action != null) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.heightIn(min = 44.dp).clickable(role = Role.Button, onClick = action.second),
                ) {
                    BasicText(
                        action.first,
                        style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.SemiBold).copy(color = colors.textPrimary),
                        modifier = Modifier.height(30.dp).border(1.dp, colors.border, CircleShape)
                            .padding(horizontal = DinizSpacing.md).wrapContentHeight(Alignment.CenterVertically),
                    )
                }
            } else if (item.isUnread) {
                Box(Modifier.padding(top = 8.dp).size(7.dp).background(colors.textPrimary, CircleShape))
            }
        }
        Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.border))
    }
}

/** Les marques des valeurs d'une phrase du catalogue, remplacées ensuite par leur texte mis en forme (le nom en gras). */
private val MARKS = listOf("\u0001", "\u0002", "\u0003")

/** Une phrase entière, traduite avec ses accords, où chaque marque de [MARKS] devient la valeur de même rang. */
private fun phrase(text: String, vararg values: AnnotatedString): AnnotatedString = buildAnnotatedString {
    var rest = text
    while (rest.isNotEmpty()) {
        val next = MARKS.withIndex().mapNotNull { (i, mark) -> rest.indexOf(mark).takeIf { it >= 0 }?.let { it to i } }.minByOrNull { it.first }
        if (next == null) {
            append(rest)
            break
        }
        append(rest.substring(0, next.first))
        values.getOrNull(next.second)?.let { append(it) }
        rest = rest.substring(next.first + 1)
    }
}

/** « 1er », « 2e », « 1st », « 2.º » : le rang, à la manière de la langue de l'app. */
private fun ordinal(rank: Int): String =
    runCatching { android.icu.text.MessageFormat("{0,ordinal}", Locale.getDefault()).format(arrayOf(rank)) }.getOrDefault("$rank")

private fun sentence(item: ActivityItem): AnnotatedString {
    val (m1, m2, m3) = MARKS
    // Le nom entre guillemets : une œuvre publiée sans texte est « Sans titre », un duel de l'arène (sans thème) est
    // « Arène ».
    val titleText = item.title.ifEmpty { if (item.kind == Kind.BATTLE_RESULT) tr("Arène") else tr("Sans titre") }
    val title = AnnotatedString(titleText)
    // Le nom de qui a agi, en gras, suivi de « et 2 autres » s'il n'est pas seul : la phrase entière, avec ses accords,
    // vient du catalogue.
    val name = buildAnnotatedString { withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(item.actorName) } }
    val who = if (item.othersCount > 0) phrase(trPlural("%2\$s et %1\$d autres", "%2\$s et %1\$d autre", item.othersCount, m1), name) else name
    val points = abs(item.points).let { if (it % 1.0 == 0.0) "${it.roundToInt()}" else "%.1f".format(it) }
    val rank = ordinal(item.rank)
    return when (item.kind) {
        Kind.AURA_RECEIVED, Kind.AURA_NEGATIVE -> {
            val signed = AnnotatedString((if (item.points >= 0) "+" else "−") + points)
            if (item.othersCount > 0) phrase(tr("%1\$s ont donné %2\$s à « %3\$s »", m1, m2, m3), who, signed, title)
            else phrase(tr("%1\$s a donné %2\$s à « %3\$s »", m1, m2, m3), who, signed, title)
        }
        Kind.CHALLENGE -> phrase(tr("%1\$s te défie : « %2\$s »", m1, m2), who, title)
        // L'arène : DINIZ a mis mon œuvre en duel, sans nom d'en face (il tombe au résultat).
        Kind.DUEL_STARTED -> if (item.actorHandle.isEmpty()) {
            AnnotatedString(tr("Ton œuvre « %1\$s » entre en battle", titleText))
        } else {
            phrase(tr("%1\$s commence un duel avec toi : « %2\$s »", m1, m2), who, title)
        }
        Kind.DUEL_WITHDRAWN -> if (item.rank == 1) {
            phrase(tr("%1\$s se retire : tu gagnes « %2\$s » par forfait", m1, m2), who, title)
        } else {
            phrase(tr("%1\$s se retire du duel « %2\$s »", m1, m2), who, title)
        }
        Kind.BATTLE_RESULT -> AnnotatedString(tr("Battle « %1\$s » terminée : tu es %2\$s", titleText, rank))
        Kind.FOLLOW_REQUEST -> phrase(tr("%1\$s demande à s'abonner", m1), who)
        Kind.NEW_WORK -> phrase(tr("%1\$s a publié « %2\$s »", m1, m2), who, title)
        Kind.MODERATION_DECISION -> AnnotatedString(tr("Décision de modération : « %1\$s »", titleText))
        Kind.REPORT_OUTCOME -> AnnotatedString(tr("Ton signalement a été examiné : « %1\$s »", titleText))
        Kind.APPEAL_OUTCOME -> AnnotatedString(tr("Ton recours a été examiné : « %1\$s »", titleText))
        // Une connexion à mon compte : si ce n'était pas moi, Paramètres → Sécurité pour déconnecter l'appareil.
        Kind.NEW_LOGIN -> {
            val device = item.title.ifEmpty { tr("un appareil") }
            AnnotatedString(
                if (item.ref == "recovery") tr("Mot de passe changé avec un code de secours, sur %1\$s", device)
                else tr("Nouvelle connexion à ton compte, sur %1\$s", device),
            )
        }
    }
}

private fun ago(at: Instant): String {
    val minutes = Duration.between(at, Instant.now()).toMinutes()
    return when {
        minutes < 1 -> tr("à l'instant")
        minutes < 60 -> tr("il y a %1\$s min", minutes)
        minutes < 24 * 60 -> tr("il y a %1\$s h", minutes / 60)
        else -> tr("il y a %1\$s j", minutes / (24 * 60))
    }
}

/** Paramètres → Notifications : un interrupteur par type. */
@Composable
internal fun NotificationSettingsPage(viewModel: NotificationsViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val colors = DinizTheme.colors
    LaunchedEffect(Unit) { viewModel.loadSettings() }
    val s = state.settings ?: return
    SettingsHeader(tr("AURA"))
    Toggle(tr("Aura reçue"), tr("Regroupée : une ligne par œuvre et par heure"), s.auraReceived) { v -> viewModel.update { it.copy(auraReceived = v) } }
    Toggle(tr("Aura négative reçue"), null, s.auraNegative) { v -> viewModel.update { it.copy(auraNegative = v) } }
    SettingsHeader(tr("BATTLES"))
    Toggle(tr("Défis reçus"), null, s.challenge) { v -> viewModel.update { it.copy(challenge = v) } }
    Toggle(tr("Résultats et podiums"), null, s.results) { v -> viewModel.update { it.copy(results = v) } }
    SettingsHeader(tr("ABONNEMENTS"))
    Toggle(tr("Demandes d'abonnement"), null, s.followRequest) { v -> viewModel.update { it.copy(followRequest = v) } }
    Toggle(tr("Nouvelle œuvre d'un créateur suivi"), null, s.newWork) { v -> viewModel.update { it.copy(newWork = v) } }
    SettingsHeader(tr("E-MAIL"))
    Toggle(
        tr("Résumé de la semaine"),
        tr("Le dimanche, l'aura reçue et les œuvres de tes artistes, à ton adresse vérifiée"),
        s.weeklyMail,
    ) { v -> viewModel.update { it.copy(weeklyMail = v) } }
    state.message?.let {
        BasicText(it, style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.auraText), modifier = Modifier.padding(top = DinizSpacing.md))
    }
    BasicText(
        tr("Diniz ne t'envoie jamais de relance pour te faire revenir, ni d'alerte sur tes abonnés."),
        style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textMuted),
        modifier = Modifier.padding(top = DinizSpacing.xl),
    )
}

@Composable
private fun Toggle(title: String, detail: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    val colors = DinizTheme.colors
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange).padding(vertical = DinizSpacing.sm),
        ) {
            Column(Modifier.weight(1f)) {
                BasicText(title, style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary))
                detail?.let { BasicText(it, style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary)) }
            }
            Spacer(Modifier.width(DinizSpacing.md))
            Box(
                contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
                modifier = Modifier.size(width = 44.dp, height = 26.dp).background(if (checked) colors.textPrimary else colors.border, CircleShape).padding(3.dp),
            ) {
                Box(Modifier.size(20.dp).background(if (checked) colors.onPrimary else colors.textMuted, CircleShape))
            }
        }
        Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.border))
    }
}

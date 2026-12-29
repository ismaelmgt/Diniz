package app.diniz.feature.messages

import app.diniz.core.designsystem.theme.thumbnailUrl
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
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
import app.diniz.core.designsystem.component.DinizLayer
import app.diniz.core.designsystem.component.DinizEmptyState
import app.diniz.core.designsystem.component.DinizPrimaryButton
import app.diniz.core.designsystem.component.DinizTextField
import app.diniz.core.designsystem.component.dismissKeyboardOnSwipeDown
import app.diniz.core.designsystem.component.LocalPeopleSearch
import app.diniz.core.designsystem.echo.EchoViewer
import androidx.compose.ui.geometry.Offset
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizRadius
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.ChatConversation
import app.diniz.core.domain.ChatKind
import app.diniz.core.domain.ChatMedia
import app.diniz.core.domain.ChatMessage
import app.diniz.core.domain.ChatPerson
import app.diniz.core.domain.ChatShared
import app.diniz.core.domain.Person
import app.diniz.core.domain.tr
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ---------------------------------------------------------------- thème des bulles

/**
 * Le thème d'une conversation : tout son fond, mes bulles et celles des autres ; « » : celui de DINIZ (les couleurs de
 * l'app, en clair comme en sombre). Un thème coloré impose son mode (sombre sur un fond profond, clair sur le sable),
 * pour que textes, barre du haut et champ d'écriture restent lisibles dessus (comme l'iPhone, MessageBubble.swift).
 * Les dégradés vont du coin haut-gauche au coin bas-droit, dans toutes les langues : rien ne bouge.
 */
internal data class ChatTheme(val key: String) {
    val name: String
        get() = when (key) {
            "aube" -> tr("Aube")
            "nuit" -> tr("Nuit")
            "sable" -> tr("Sable")
            "ocean" -> tr("Océan")
            else -> tr("Diniz")
        }

    /** Le fond de toute la conversation ; null : celui de l'app. */
    val background: Brush?
        get() = when (key) {
            "aube" -> gradient(0xFF24184F, 0xFF4A2A78, 0xFF7A3B78)
            "nuit" -> gradient(0xFF0B1026, 0xFF1A2350)
            "sable" -> gradient(0xFFF6EBDD, 0xFFEAD6BC)
            "ocean" -> gradient(0xFF062A33, 0xFF0E4C5A)
            else -> null
        }

    /** Le mode qu'impose le fond (vrai : sombre) ; null : celui du téléphone. */
    val dark: Boolean?
        get() = when (key) {
            "aube", "nuit", "ocean" -> true
            "sable" -> false
            else -> null
        }

    @Composable
    fun mine(): Brush = when (key) {
        "aube" -> gradient(0xFF7B4FD0, 0xFFC2569B)
        "nuit" -> SolidColor(Color(0xFF3F5BD6))
        "sable" -> SolidColor(Color(0xFF9C6B3F))
        "ocean" -> SolidColor(Color(0xFF157F95))
        else -> SolidColor(DinizTheme.colors.textPrimary)
    }

    @Composable
    fun onMine(): Color = when (key) {
        "aube", "nuit", "ocean", "sable" -> Color.White
        else -> DinizTheme.colors.onPrimary
    }

    /** Les bulles des autres : un voile sur le fond du thème, ou la surface de l'app. */
    @Composable
    fun theirs(): Color = when (key) {
        "aube", "nuit", "ocean" -> Color.White.copy(alpha = 0.14f)
        "sable" -> Color.White.copy(alpha = 0.78f)
        else -> DinizTheme.colors.surfaceRaised
    }

    companion object {
        val all = listOf("", "aube", "nuit", "sable", "ocean")

        /** Un dégradé du coin haut-gauche au coin bas-droit, quelle que soit la langue. */
        private fun gradient(vararg colors: Long): Brush = Brush.linearGradient(
            colors.map { Color(it) },
            start = Offset.Zero,
            end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY),
        )
    }
}

/** Les pages d'une conversation ouverte, au-delà des messages. */
internal sealed interface ThreadPage {
    data object Chat : ThreadPage
    data object Details : ThreadPage

    /** « Qui écrit » : le groupe que j'anime. */
    data object Writers : ThreadPage
    data object Search : ThreadPage
    data class Shared(val what: ChatShared) : ThreadPage
    data object Settings : ThreadPage
}

private fun ephemeralLabel(seconds: Int): String = when (seconds) {
    0 -> tr("Désactivés")
    86_400 -> tr("24 heures")
    else -> tr("7 jours")
}

// ---------------------------------------------------------------- détails

private enum class DetailsPanel { THEME, NICKNAMES, EPHEMERAL, OPTIONS, ADD_PEOPLE, NEW_GROUP, TITLE }

/**
 * Les détails d'une conversation : profil, recherche, sourdine, thème, surnoms, messages éphémères, confidentialité,
 * groupe, ce qui a été partagé (comme l'iPhone).
 */
@Composable
internal fun ConversationDetailsPage(
    thread: ThreadState,
    viewModel: MessagesViewModel,
    onBack: () -> Unit,
    onOpen: (ThreadPage) -> Unit,
    onOpenProfile: (String) -> Unit,
) {
    val colors = DinizTheme.colors
    val conversation = thread.conversation ?: return
    var panel by remember { mutableStateOf<DetailsPanel?>(null) }
    // Thème, surnoms, nom, membres : dans un groupe animé, son créateur seul les règle.
    val canManage = !conversation.isAnimated || conversation.isOwner
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().background(colors.background)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = DinizSpacing.sm, vertical = DinizSpacing.xs)) {
            IconButton(Icons.AutoMirrored.Outlined.ArrowBack, tr("Retour"), onClick = onBack)
        }
        Column(
            verticalArrangement = Arrangement.spacedBy(DinizSpacing.xl),
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = DinizSpacing.xl).padding(bottom = DinizSpacing.xxl),
        ) {
            // L'en-tête : la conversation, en grand.
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm)) {
                ConversationAvatar(conversation, 84.dp)
                BasicText(
                    conversation.title,
                    style = (if (conversation.kind == ChatKind.PROJECT) DinizTextStyles.oeuvre(30.sp) else DinizTextStyles.ui(23.sp, FontWeight.Bold))
                        .copy(color = colors.textPrimary, textAlign = TextAlign.Center),
                )
                BasicText(conversation.subtitle, style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary, textAlign = TextAlign.Center))
                // Quelques mots sur le groupe, écrits par son créateur.
                if (conversation.about.isNotEmpty()) {
                    BasicText(
                        conversation.about,
                        style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary, textAlign = TextAlign.Center),
                        modifier = Modifier.padding(top = DinizSpacing.xs),
                    )
                }
            }
            // Les gestes rapides.
            Row(horizontalArrangement = Arrangement.spacedBy(DinizSpacing.sm), modifier = Modifier.fillMaxWidth()) {
                val other = conversation.other
                if (other != null) Quick(tr("Profil"), Icons.Outlined.Person, Modifier.weight(1f)) { onOpenProfile(other.handle) }
                Quick(tr("Rechercher"), Icons.Outlined.Search, Modifier.weight(1f)) { onOpen(ThreadPage.Search) }
                Quick(
                    if (conversation.muted) tr("Réactiver") else tr("Sourdine"),
                    if (conversation.muted) Icons.Outlined.Notifications else Icons.Outlined.NotificationsOff,
                    Modifier.weight(1f),
                ) { viewModel.mute(!conversation.muted) }
                if (conversation.kind == ChatKind.DIRECT) {
                    Quick(tr("Options"), Icons.Outlined.MoreHoriz, Modifier.weight(1f)) { panel = DetailsPanel.OPTIONS }
                } else if (conversation.kind == ChatKind.GROUP && canManage) {
                    Quick(tr("Ajouter"), Icons.Outlined.PersonAdd, Modifier.weight(1f)) { panel = DetailsPanel.ADD_PEOPLE }
                }
            }
            thread.notice?.let { BasicText(it, style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.auraText)) }
            if (conversation.kind != ChatKind.DIRECT) {
                Section(tr("MEMBRES")) {
                    conversation.members.forEach { member ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                                .clickable(enabled = !member.isMe, role = Role.Button) { onOpenProfile(member.person.handle) }
                                .padding(horizontal = DinizSpacing.lg),
                        ) {
                            DinizAvatar(member.person.avatarUrl, member.person.displayName, 36.dp)
                            Column(Modifier.weight(1f)) {
                                BasicText(
                                    member.nickname.ifEmpty { member.person.displayName }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.Medium).copy(color = colors.textPrimary),
                                )
                                BasicText(
                                    if (member.isMe) tr("Toi") else "@${member.person.handle}",
                                    style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary),
                                )
                            }
                            // Pas sur ma propre ligne : « Toi · Invitation envoyée » se lirait comme si je l'avais envoyée.
                            if (member.pending && !member.isMe) BasicText(tr("Invitation envoyée"), style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textMuted))
                        }
                    }
                }
            }
            // Un groupe animé : son créateur seul le règle.
            if (canManage) {
                Section(tr("PERSONNALISER")) {
                    if (conversation.kind == ChatKind.GROUP && conversation.isOwner) {
                        Line(tr("Qui écrit"), conversation.writeMode.label) { onOpen(ThreadPage.Writers) }
                    }
                    Line(tr("Thème de la conversation"), ChatTheme(conversation.theme).name) { panel = DetailsPanel.THEME }
                    Line(tr("Surnoms")) { panel = DetailsPanel.NICKNAMES }
                    Line(tr("Messages éphémères"), ephemeralLabel(conversation.ephemeralSeconds)) { panel = DetailsPanel.EPHEMERAL }
                    if (conversation.kind == ChatKind.GROUP) Line(tr("Nom du groupe"), conversation.title) { panel = DetailsPanel.TITLE }
                }
            }
            Section(tr("CONFIDENTIALITÉ ET SÉCURITÉ")) {
                Line(tr("Accusés de lecture")) { onOpen(ThreadPage.Settings) }
                conversation.other?.let { other ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                            .clickable(role = Role.Switch) { viewModel.restrict(other.handle, !conversation.restricted) }
                            .padding(horizontal = DinizSpacing.lg),
                    ) {
                        BasicText(
                            tr("Restreindre %1\$s", other.displayName), Modifier.weight(1f),
                            style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.Medium).copy(color = colors.textPrimary),
                        )
                        ChatToggle(conversation.restricted)
                    }
                    Line(tr("Bloquer ou supprimer")) { panel = DetailsPanel.OPTIONS }
                }
            }
            Section(tr("PARTAGÉS DANS LA CONVERSATION")) {
                Line(tr("Œuvres partagées")) { onOpen(ThreadPage.Shared(ChatShared.WORKS)) }
                Line(tr("Photos et vidéos")) { onOpen(ThreadPage.Shared(ChatShared.MEDIA)) }
                Line(tr("Liens")) { onOpen(ThreadPage.Shared(ChatShared.LINKS)) }
            }
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(DinizRadius.md)).background(colors.surface)) {
                conversation.other?.let { other -> Line(tr("Créer un groupe avec %1\$s", other.displayName)) { panel = DetailsPanel.NEW_GROUP } }
                if (conversation.kind == ChatKind.GROUP) Line(tr("Quitter le groupe"), destructive = true) { viewModel.leave() }
                conversation.other?.let { Line(tr("Signaler un problème"), destructive = true) { panel = DetailsPanel.OPTIONS } }
            }
        }
    }
    when (panel) {
        DetailsPanel.THEME -> ChoicePanel(
            tr("Thème de la conversation"), "", ChatTheme.all.map { it to ChatTheme(it).name }, conversation.theme,
            onPick = { viewModel.setTheme(it) }, onDismiss = { panel = null },
        )
        DetailsPanel.EPHEMERAL -> ChoicePanel(
            tr("Messages éphémères"), tr("Les nouveaux messages s'effacent d'eux-mêmes pour tout le monde, sans trace."),
            listOf(0, 86_400, 604_800).map { it.toString() to ephemeralLabel(it) }, conversation.ephemeralSeconds.toString(),
            onPick = { viewModel.setEphemeral(it.toIntOrNull() ?: 0) }, onDismiss = { panel = null },
        )
        DetailsPanel.NICKNAMES -> NicknamesPanel(conversation, viewModel) { panel = null }
        DetailsPanel.TITLE -> TitlePanel(conversation.title, onSave = { viewModel.setTitle(it) }) { panel = null }
        DetailsPanel.OPTIONS -> ConversationOptionsPanel(conversation, viewModel, onOpenProfile) { panel = null }
        DetailsPanel.ADD_PEOPLE -> PeoplePickerPanel(tr("Ajouter au groupe"), tr("Ajouter"), allowsGroupTitle = false, onDismiss = { panel = null }) { handles, _ ->
            viewModel.addMembers(handles)
        }
        DetailsPanel.NEW_GROUP -> PeoplePickerPanel(
            tr("Nouveau groupe"), tr("Créer"), allowsGroupTitle = true,
            preselected = conversation.other?.let { listOf(Person(it.handle, it.displayName, it.avatarUrl)) }.orEmpty(),
            // Un groupe qu'on crée : une nouvelle conversation, jamais refermée d'elle-même.
            layer = DinizLayer.WORK,
            onDismiss = { panel = null },
        ) { handles, title -> viewModel.startGroup(handles, title) }
        null -> Unit
    }
}

@Composable
private fun Quick(title: String, icon: ImageVector, modifier: Modifier, onClick: () -> Unit) {
    val colors = DinizTheme.colors
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
        modifier = modifier.heightIn(min = 64.dp).clip(RoundedCornerShape(DinizRadius.md)).background(colors.surface)
            .clickable(role = Role.Button, onClick = onClick).padding(vertical = DinizSpacing.sm),
    ) {
        Image(rememberVectorPainter(icon), null, colorFilter = ColorFilter.tint(colors.textPrimary), modifier = Modifier.size(20.dp))
        BasicText(title, maxLines = 1, style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.Medium).copy(color = colors.textPrimary))
    }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    val colors = DinizTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm)) {
        BasicText(title, style = DinizTextStyles.ui(DinizFontSize.label, FontWeight.SemiBold).copy(color = colors.textSecondary, letterSpacing = 2.sp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(DinizRadius.md)).background(colors.surface), content = content)
    }
}

@Composable
private fun Line(title: String, value: String = "", destructive: Boolean = false, onClick: () -> Unit) {
    val colors = DinizTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DinizSpacing.sm),
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = DinizSpacing.lg),
    ) {
        BasicText(
            title, Modifier.weight(1f), maxLines = 2,
            style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.Medium).copy(color = if (destructive) colors.live else colors.textPrimary),
        )
        if (value.isNotEmpty()) {
            BasicText(value, maxLines = 1, overflow = TextOverflow.Ellipsis, style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary), modifier = Modifier.weight(0.6f, fill = false))
        }
        Image(
            rememberVectorPainter(Icons.AutoMirrored.Outlined.KeyboardArrowRight), null,
            colorFilter = ColorFilter.tint(colors.textMuted), modifier = Modifier.size(18.dp),
        )
    }
}

// ---------------------------------------------------------------- feuilles

/** Choisir une valeur dans une courte liste (thème, messages éphémères). */
@Composable
private fun ChoicePanel(
    title: String,
    detail: String,
    options: List<Pair<String, String>>,
    selected: String,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = DinizTheme.colors
    DinizBottomPanel(onDismiss = onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.lg), modifier = Modifier.padding(top = DinizSpacing.md)) {
            BasicText(title, style = DinizTextStyles.ui(DinizFontSize.workTitle, FontWeight.SemiBold).copy(color = colors.textPrimary))
            if (detail.isNotEmpty()) BasicText(detail, style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(DinizRadius.md)).background(colors.surface)) {
                options.forEach { (key, label) ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                            .clickable(role = Role.RadioButton) { onPick(key); onDismiss() }
                            .padding(horizontal = DinizSpacing.lg),
                    ) {
                        BasicText(label, Modifier.weight(1f), style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.Medium).copy(color = colors.textPrimary))
                        if (key == selected) BasicText("✓", style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.Bold).copy(color = colors.textPrimary))
                    }
                }
            }
        }
    }
}

/** Les surnoms des membres dans la conversation (vide : leur nom). */
@Composable
private fun NicknamesPanel(conversation: ChatConversation, viewModel: MessagesViewModel, onDismiss: () -> Unit) {
    val colors = DinizTheme.colors
    val names = remember { mutableStateMapOf<String, String>() }
    DinizBottomPanel(onDismiss = onDismiss, scrollable = true) {
        Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.lg), modifier = Modifier.padding(top = DinizSpacing.md)) {
            BasicText(tr("Surnoms"), style = DinizTextStyles.ui(DinizFontSize.workTitle, FontWeight.SemiBold).copy(color = colors.textPrimary))
            conversation.members.forEach { member ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    BasicText(
                        if (member.isMe) tr("Toi") else member.person.displayName,
                        style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.SemiBold).copy(color = colors.textSecondary),
                    )
                    DinizTextField(names[member.person.handle] ?: member.nickname, { names[member.person.handle] = it.take(40) }, member.person.displayName)
                }
            }
            DinizPrimaryButton(tr("Enregistrer"), onClick = {
                conversation.members.forEach { member ->
                    val name = names[member.person.handle]
                    if (name != null && name != member.nickname) viewModel.setNickname(member.person.handle, name.trim())
                }
                onDismiss()
            })
        }
    }
}

/** Le nom d'un groupe. */
@Composable
private fun TitlePanel(current: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    val colors = DinizTheme.colors
    var title by remember { mutableStateOf(current) }
    DinizBottomPanel(onDismiss = onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.lg), modifier = Modifier.padding(top = DinizSpacing.md)) {
            BasicText(tr("Nom du groupe"), style = DinizTextStyles.ui(DinizFontSize.workTitle, FontWeight.SemiBold).copy(color = colors.textPrimary))
            DinizTextField(title, { title = it.take(80) }, tr("Nom du groupe"))
            DinizPrimaryButton(tr("Enregistrer"), onClick = { onSave(title.trim()); onDismiss() })
        }
    }
}

/** « ••• » d'une conversation à deux : voir le profil, supprimer de mon côté, bloquer, supprimer et bloquer, signaler. */
@Composable
internal fun ConversationOptionsPanel(
    conversation: ChatConversation,
    viewModel: MessagesViewModel,
    onOpenProfile: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = DinizTheme.colors
    val scope = rememberCoroutineScope()
    val other = conversation.other ?: return
    var reporting by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    // Le panneau ••• se referme après une minute dehors ; ouvert sur le signalement, après un quart d'heure.
    DinizBottomPanel(onDismiss = onDismiss, scrollable = true, layer = if (reporting) DinizLayer.READING else DinizLayer.TRANSIENT) {
        Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.lg), modifier = Modifier.padding(top = DinizSpacing.md)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md)) {
                DinizAvatar(other.avatarUrl, other.displayName, 52.dp)
                Column(Modifier.weight(1f)) {
                    BasicText(other.displayName, style = DinizTextStyles.ui(DinizFontSize.workTitle, FontWeight.SemiBold).copy(color = colors.textPrimary))
                    BasicText("@${other.handle}", style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary))
                }
                BasicText(
                    tr("Voir le profil"),
                    style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = colors.textPrimary),
                    modifier = Modifier.clickable(role = Role.Button) { onDismiss(); onOpenProfile(other.handle) }.padding(8.dp),
                )
            }
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(DinizRadius.md)).background(colors.surface)) {
                if (reporting) {
                    chatReportReasons.forEach { reason ->
                        Option(reason.label, "") {
                            scope.launch {
                                notice = viewModel.reportAccount(other.handle, reason)
                                    ?: tr("Merci : l'équipe a reçu ton signalement. La personne n'en sait rien.")
                                reporting = false
                            }
                        }
                    }
                } else {
                    Option(tr("Supprimer la conversation"), tr("De ton côté seulement : %1\$s garde la sienne.", other.displayName)) {
                        onDismiss()
                        viewModel.removeForMe()
                    }
                    if (!conversation.blockedByMe) {
                        Option(tr("Bloquer %1\$s", other.displayName), tr("Cette personne ne peut plus t'écrire. La conversation reste.")) {
                            scope.launch {
                                notice = viewModel.block(other.handle)
                                if (notice == null) onDismiss()
                            }
                        }
                    }
                    Option(tr("Supprimer et bloquer"), tr("La conversation disparaît des deux côtés, définitivement."), destructive = true) {
                        onDismiss()
                        viewModel.removeAndBlock()
                    }
                    Option(tr("Signaler %1\$s", other.displayName), "", destructive = true) { reporting = true }
                }
            }
            notice?.let { BasicText(it, style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.auraText)) }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onDismiss),
            ) { BasicText(tr("Annuler"), style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = colors.textPrimary)) }
        }
    }
}

@Composable
private fun Option(title: String, detail: String, destructive: Boolean = false, onClick: () -> Unit) {
    val colors = DinizTheme.colors
    Column(
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = DinizSpacing.lg, vertical = DinizSpacing.sm),
    ) {
        BasicText(title, style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.Medium).copy(color = if (destructive) colors.live else colors.textPrimary))
        if (detail.isNotEmpty()) BasicText(detail, style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary))
    }
}

/**
 * Choisir à qui écrire (une personne : la conversation à deux ; plusieurs : un groupe), ou qui ajouter au groupe ;
 * les personnes choisies en pastilles, qu'un toucher retire.
 */
@Composable
internal fun PeoplePickerPanel(
    title: String,
    action: String,
    allowsGroupTitle: Boolean,
    preselected: List<Person> = emptyList(),
    layer: DinizLayer = DinizLayer.TRANSIENT,
    onDismiss: () -> Unit,
    onDone: (List<String>, String) -> Unit,
) {
    val colors = DinizTheme.colors
    val chosen = remember { mutableStateListOf<Person>().apply { addAll(preselected) } }
    var groupTitle by remember { mutableStateOf("") }
    DinizBottomPanel(onDismiss = onDismiss, scrollable = true, layer = layer) {
        Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.md), modifier = Modifier.padding(top = DinizSpacing.sm)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText(
                    tr("Annuler"), style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary),
                    modifier = Modifier.clickable(role = Role.Button, onClick = onDismiss).padding(vertical = 8.dp),
                )
                BasicText(
                    title, Modifier.weight(1f),
                    style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = colors.textPrimary, textAlign = TextAlign.Center),
                )
                val ready = chosen.isNotEmpty()
                BasicText(
                    action,
                    style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.Bold).copy(color = if (ready) colors.textPrimary else colors.textMuted),
                    modifier = Modifier.clickable(enabled = ready, role = Role.Button) {
                        onDone(chosen.map { it.handle }, groupTitle.trim())
                        onDismiss()
                    }.padding(vertical = 8.dp),
                )
            }
            PeoplePicker(chosen, groupTitle, { groupTitle = it }, allowsGroupTitle)
        }
    }
}

/**
 * Chercher des personnes et en choisir : le champ, celles qui sont choisies (en pastilles, qu'un toucher retire), puis
 * les résultats à cocher. [allowsGroupTitle] : plusieurs personnes choisies, le nom du groupe qu'elles forment, facultatif.
 */
@Composable
internal fun PeoplePicker(chosen: SnapshotStateList<Person>, groupTitle: String, onGroupTitle: (String) -> Unit, allowsGroupTitle: Boolean) {
    val colors = DinizTheme.colors
    val search = LocalPeopleSearch.current
    var query by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<Person>>(emptyList()) }
    LaunchedEffect(query) {
        val text = query.trim()
        if (text.isEmpty()) {
            found = chosen.toList()
            return@LaunchedEffect
        }
        delay(200)
        found = runCatching { search.find(text) }.getOrDefault(emptyList())
    }
    Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.md)) {
            SearchField(query, { query = it }, placeholder = tr("Nom ou @identifiant"))
            if (chosen.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(DinizSpacing.sm)) {
                    chosen.toList().forEach { person ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.height(32.dp).background(colors.textPrimary, CircleShape)
                                .clickable(role = Role.Button) { chosen.removeAll { it.handle == person.handle } }
                                .semantics { contentDescription = tr("Retirer %1\$s", person.displayName) }
                                .padding(horizontal = DinizSpacing.md),
                        ) {
                            BasicText(person.displayName, style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = colors.onPrimary))
                            Image(rememberVectorPainter(Icons.Outlined.Close), null, colorFilter = ColorFilter.tint(colors.onPrimary), modifier = Modifier.size(12.dp))
                        }
                    }
                }
            }
            if (allowsGroupTitle && chosen.size > 1) DinizTextField(groupTitle, { onGroupTitle(it.take(80)) }, tr("Nom du groupe (facultatif)"))
            found.forEach { person ->
                val isChosen = chosen.any { it.handle == person.handle }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(role = Role.Checkbox) {
                        if (isChosen) chosen.removeAll { it.handle == person.handle } else chosen.add(person)
                    },
                ) {
                    DinizAvatar(person.avatarUrl, person.displayName, 44.dp)
                    Column(Modifier.weight(1f)) {
                        BasicText(person.displayName, style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = colors.textPrimary))
                        BasicText("@${person.handle}", style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary))
                    }
                    Image(
                        rememberVectorPainter(if (isChosen) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked), null,
                        colorFilter = ColorFilter.tint(colors.textPrimary), modifier = Modifier.size(22.dp),
                    )
                }
            }
    }
}

/** Transférer un message : choisir les conversations où il part, de ma part ; « Envoyer » le transfère à toutes. */
@Composable
internal fun ForwardPanel(message: ChatMessage, viewModel: MessagesViewModel, onDismiss: () -> Unit) {
    val colors = DinizTheme.colors
    val scope = rememberCoroutineScope()
    var targets by remember { mutableStateOf<List<ChatConversation>>(emptyList()) }
    val chosen = remember { mutableStateListOf<String>() }
    var sending by remember { mutableStateOf(false) }
    // Toutes les conversations où l'on peut écrire, celle-ci comprise (comme l'iPhone).
    LaunchedEffect(Unit) { targets = viewModel.forwardTargets() }
    DinizBottomPanel(onDismiss = onDismiss) {
        BasicText(tr("Transférer à…"), style = DinizTextStyles.ui(DinizFontSize.workTitle, FontWeight.SemiBold).copy(color = colors.textPrimary))
        Column(Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
            targets.forEach { conversation ->
                val on = conversation.id in chosen
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                        .toggleable(value = on, role = Role.Checkbox) { if (on) chosen.remove(conversation.id) else chosen.add(conversation.id) },
                ) {
                    ConversationAvatar(conversation, 40.dp)
                    BasicText(
                        conversation.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.Medium).copy(color = colors.textPrimary),
                    )
                    Image(
                        rememberVectorPainter(if (on) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked), null,
                        colorFilter = ColorFilter.tint(colors.textPrimary), modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
        val ready = chosen.isNotEmpty() && !sending
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(top = DinizSpacing.md).fillMaxWidth().heightIn(min = 50.dp)
                .alpha(if (chosen.isEmpty()) 0.5f else 1f)
                .background(colors.textPrimary, CircleShape)
                .clickable(enabled = ready, role = Role.Button) {
                    sending = true
                    scope.launch {
                        if (viewModel.forward(message, chosen.toList())) onDismiss()
                        sending = false
                    }
                },
        ) {
            if (sending) {
                SendingWheel(colors.onPrimary)
            } else {
                BasicText(tr("Envoyer"), style = DinizTextStyles.ui((DinizFontSize.bodyLarge.value + 1).sp, FontWeight.Bold).copy(color = colors.onPrimary))
            }
        }
    }
}

/** La roue d'un envoi en cours, à la place du mot. */
@Composable
private fun SendingWheel(tint: Color) {
    val turn by rememberInfiniteTransition(label = "roue").animateFloat(
        initialValue = 0f, targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart), label = "tour",
    )
    Canvas(Modifier.size(20.dp).graphicsLayer { rotationZ = turn }.semantics { contentDescription = tr("Envoi…") }) {
        drawArc(color = tint, startAngle = -90f, sweepAngle = 280f, useCenter = false, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
    }
}

// ---------------------------------------------------------------- recherche et partagés

/** Chercher dans les messages d'une conversation. */
@Composable
internal fun ChatSearchPage(viewModel: MessagesViewModel, onBack: () -> Unit) {
    val colors = DinizTheme.colors
    var query by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<ChatMessage>>(emptyList()) }
    BackHandler(onBack = onBack)
    LaunchedEffect(query) {
        delay(250)
        found = if (query.isBlank()) emptyList() else viewModel.searchIn(query.trim())
    }
    Column(Modifier.fillMaxSize().background(colors.background).dismissKeyboardOnSwipeDown()) {
        PageBar(tr("Rechercher"), onBack)
        SearchField(query, { query = it }, Modifier.padding(horizontal = DinizSpacing.xl), placeholder = tr("Rechercher dans la conversation"))
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = DinizSpacing.xl)) {
            found.forEach { message ->
                Column(Modifier.fillMaxWidth().padding(vertical = DinizSpacing.md), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    BasicText(
                        "${message.author?.displayName.orEmpty()} · ${ChatFormat.inboxDate(message.createdAt)}",
                        style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.SemiBold).copy(color = colors.textSecondary),
                    )
                    BasicText(message.text, style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary))
                }
                Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.border))
            }
        }
    }
}

/** Ce qui a été partagé dans la conversation : œuvres, photos et vidéos, ou liens. */
@Composable
internal fun SharedPage(viewModel: MessagesViewModel, what: ChatShared, onBack: () -> Unit) {
    val colors = DinizTheme.colors
    var messages by remember { mutableStateOf<List<ChatMessage>?>(null) }
    var viewing by remember { mutableStateOf<ChatMessage?>(null) }
    var openedWork by remember { mutableStateOf<String?>(null) }
    BackHandler(onBack = onBack)
    LaunchedEffect(what) { messages = viewModel.shared(what) }
    Column(Modifier.fillMaxSize().background(colors.background)) {
        PageBar(
            when (what) {
                ChatShared.WORKS -> tr("Œuvres partagées")
                ChatShared.MEDIA -> tr("Photos et vidéos")
                ChatShared.LINKS -> tr("Liens")
            },
            onBack,
        )
        val list = messages
        if (list != null && list.isEmpty()) {
            DinizEmptyState(tr("Rien de partagé pour l'instant"), icon = Icons.Outlined.Inbox)
            return@Column
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            when (what) {
                ChatShared.MEDIA -> list.orEmpty().flatMap { m -> m.media.map { m to it } }.chunked(3).forEach { row ->
                    Row(Modifier.fillMaxWidth().padding(bottom = 2.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        row.forEach { (message, item) ->
                            AsyncImage(
                                item.posterUrl ?: item.thumbnailUrl, null, contentScale = ContentScale.Crop,
                                modifier = Modifier.weight(1f).aspectRatio(1f).background(colors.surfaceRaised).clickable(role = Role.Image) { viewing = message },
                            )
                        }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                ChatShared.WORKS -> Column(Modifier.padding(DinizSpacing.lg), verticalArrangement = Arrangement.spacedBy(DinizSpacing.md)) {
                    list.orEmpty().forEach { message -> message.work?.let { WorkCard(it) { openedWork = it.id } } }
                }
                ChatShared.LINKS -> Column(Modifier.padding(horizontal = DinizSpacing.xl)) {
                    list.orEmpty().forEach { message ->
                        BasicText(message.text, style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary), modifier = Modifier.padding(vertical = DinizSpacing.md))
                        Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.border))
                    }
                }
            }
        }
    }
    viewing?.let { message -> ChatMediaViewer(message.media, startId = null) { viewing = null } }
    openedWork?.let { id -> EchoViewer(id) { openedWork = null } }
}

@Composable
internal fun PageBar(title: String, onBack: () -> Unit) {
    val colors = DinizTheme.colors
    Box(Modifier.fillMaxWidth().padding(horizontal = DinizSpacing.sm, vertical = DinizSpacing.xs), contentAlignment = Alignment.Center) {
        Box(Modifier.align(Alignment.CenterStart)) { IconButton(Icons.AutoMirrored.Outlined.ArrowBack, tr("Retour"), onClick = onBack) }
        BasicText(title, style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = colors.textPrimary))
    }
}

/** Le visage d'une personne de la messagerie, pour les pastilles. */
internal fun ChatPerson.asPerson() = Person(handle, displayName, avatarUrl)

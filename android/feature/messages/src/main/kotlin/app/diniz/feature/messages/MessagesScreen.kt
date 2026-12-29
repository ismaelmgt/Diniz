package app.diniz.feature.messages

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.outlined.RadioButtonChecked
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import app.diniz.core.designsystem.i18n.spacedFor
import app.diniz.core.designsystem.component.DinizRefreshBox
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import app.diniz.core.designsystem.component.dismissKeyboardOnSwipeDown
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Create
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.automirrored.outlined.ExitToApp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.diniz.core.designsystem.component.DinizAvatar
import app.diniz.core.designsystem.component.dinizHorizontalPan
import app.diniz.core.designsystem.component.DinizBottomPanel
import app.diniz.core.designsystem.component.DinizConfirmLine
import app.diniz.core.designsystem.component.DinizConfirmPanel
import app.diniz.core.designsystem.component.DinizEmptyState
import app.diniz.core.designsystem.component.DinizLoadFailure
import app.diniz.core.designsystem.component.DinizLoading
import app.diniz.core.designsystem.component.DinizTabs
import app.diniz.core.designsystem.theme.paragraph
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizRadius
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.ChatConversation
import app.diniz.core.domain.ChatFolder
import app.diniz.core.domain.ChatKind
import app.diniz.core.domain.LoadState
import app.diniz.core.domain.tr
import coil3.compose.AsyncImage
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * La messagerie, sous son onglet : la boîte, ou la conversation ouverte (plein écran, sans la barre d'onglets). Le
 * geste « retour » d'Android referme la conversation.
 */
@Composable
fun MessagesPage(viewModel: MessagesViewModel, onOpenProfile: (String) -> Unit, modifier: Modifier = Modifier) {
    val thread by viewModel.thread.collectAsStateWithLifecycle()
    Box(modifier.fillMaxSize().background(DinizTheme.colors.background)) {
        val current = thread
        if (current != null) {
            BackHandler { viewModel.close() }
            ConversationScreen(current, viewModel, onBack = viewModel::close, onOpenProfile = onOpenProfile)
        } else {
            // La boîte s'arrête sous la barre d'état, comme les autres onglets (une conversation, elle, y pose le fond de son thème).
            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
                Inbox(viewModel)
            }
        }
    }
}

/** La page des réglages de la messagerie, ouverte depuis les Paramètres (Qui voit quoi → Messages). */
@Composable
fun MessagesSettingsPage(viewModel: MessagesViewModel, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    ChatSettingsPage(viewModel, onBack)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Inbox(viewModel: MessagesViewModel) {
    val colors = DinizTheme.colors
    val state by viewModel.inbox.collectAsStateWithLifecycle()
    var isComposing by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<ChatConversation?>(null) }
    var pinning by remember { mutableStateOf<ChatConversation?>(null) }
    LaunchedEffect(Unit) { viewModel.load() }
    val conversations = state.lists[state.folder].orEmpty()
    // Tirer vers le bas recharge la boîte ouverte, et la rangée des stories et des directs (comme l'iPhone).
    val genesis = app.diniz.core.designsystem.genese.LocalGenesis.current
    val streams = app.diniz.core.designsystem.genese.LocalStreams.current
    val live = app.diniz.core.designsystem.component.LocalLive.current
    DinizRefreshBox(refresh = {
        coroutineScope {
            launch {
                genesis?.loadRail()
                if (live != null) streams?.load()
            }
            viewModel.load().join()
        }
    }) {
        LazyColumn(Modifier.fillMaxSize().dismissKeyboardOnSwipeDown()) {
            item {
                Row(
                    horizontalArrangement = Arrangement.End,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = DinizSpacing.md, vertical = DinizSpacing.xs),
                ) {
                    IconButton(Icons.Outlined.Create, tr("Écrire ou créer un groupe")) { isComposing = true }
                }
                BasicText(
                    tr("Messages"),
                    style = DinizTextStyles.ui(32.sp, FontWeight.Bold).copy(color = colors.textPrimary, letterSpacing = (-0.8).sp).spacedFor(tr("Messages")),
                    modifier = Modifier.padding(horizontal = DinizSpacing.xl).padding(bottom = DinizSpacing.lg),
                )
                // Entre « Messages » et « Rechercher » : la rangée des stories et des directs ; tirer la boîte vers le bas
                // la recharge aussi.
                app.diniz.core.designsystem.genese.GenesisRail(Modifier.padding(bottom = DinizSpacing.lg))
                SearchField(state.query, viewModel::search, Modifier.padding(horizontal = DinizSpacing.xl).padding(bottom = DinizSpacing.lg), label = tr("Rechercher une conversation"))
                // Tout · Groupes · Demandes : les onglets soulignés de l'app, le nombre de demandes en clair, sans pastille.
                DinizTabs(
                    options = ChatFolder.entries,
                    selected = state.folder,
                    label = { folder ->
                        when (folder) {
                            ChatFolder.ALL -> tr("Tout")
                            ChatFolder.GROUPS -> tr("Groupes")
                            ChatFolder.REQUESTS -> if (state.summary.requests > 0) "${tr("Demandes")} ${state.summary.requests}" else tr("Demandes")
                        }
                    },
                    inset = DinizSpacing.xl,
                    onSelect = viewModel::select,
                )
                state.notice?.let {
                    BasicText(
                        it,
                        style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.auraText),
                        modifier = Modifier.padding(horizontal = DinizSpacing.xl, vertical = DinizSpacing.sm),
                    )
                }
                if (state.folder == ChatFolder.REQUESTS) {
                    BasicText(
                        tr("Des personnes que tu ne suis pas t'écrivent ici. Ouvre une demande pour tout lire : la personne ne sait pas que tu as lu tant que tu n'as pas accepté."),
                        style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textSecondary),
                        modifier = Modifier.padding(horizontal = DinizSpacing.xl, vertical = DinizSpacing.lg),
                    )
                }
            }
            if (conversations.isEmpty()) {
                item {
                    Box(Modifier.fillMaxWidth().heightIn(min = 280.dp), contentAlignment = Alignment.Center) {
                        when (state.loadStates[state.folder]) {
                            LoadState.FAILED -> DinizLoadFailure(tr("Impossible de charger tes messages"), onRetry = { viewModel.load() })
                            LoadState.LOADED -> when (state.folder) {
                                ChatFolder.REQUESTS -> DinizEmptyState(tr("Aucune demande pour l'instant"), icon = Icons.Outlined.Inbox)
                                ChatFolder.GROUPS -> DinizEmptyState(tr("Crée un groupe avec le crayon, en haut"), icon = Icons.Outlined.Groups)
                                ChatFolder.ALL -> DinizEmptyState(tr("Écris à quelqu'un avec le crayon, en haut"), icon = Icons.AutoMirrored.Outlined.Send)
                            }
                            else -> DinizLoading()
                        }
                    }
                }
            } else {
                items(conversations, key = { it.id }) { conversation ->
                    SwipeToRemove(
                        onOpen = { viewModel.open(conversation.id) },
                        onLongPress = { if (!conversation.isRequest) pinning = conversation },
                        onRemove = { removing = conversation },
                        removeLabel = tr("Supprimer la conversation"),
                    ) {
                        ConversationRow(conversation)
                    }
                }
            }
            item { Spacer(Modifier.height(DinizSpacing.xxl)) }
        }
    }
    // Le crayon : écrire à quelqu'un, ou créer un groupe.
    if (isComposing) NewConversationPanel(viewModel) { isComposing = false }
    pinning?.let { conversation ->
        DinizConfirmPanel(
            title = conversation.title,
            lines = listOf(
                if (conversation.pinned) DinizConfirmLine(Icons.Outlined.PushPin, tr("Elle reprend sa place dans ta boîte, selon la date de son dernier message."))
                else DinizConfirmLine(Icons.Outlined.PushPin, tr("Elle reste en haut de ta boîte, trois au plus. Les autres n'en savent rien.")),
            ),
            action = if (conversation.pinned) tr("Retirer l'épingle") else tr("Épingler"),
            onConfirm = { viewModel.pin(conversation, !conversation.pinned) },
            onDismiss = { pinning = null },
            header = { ConversationAvatar(conversation, 56.dp) },
        )
    }
    removing?.let { conversation ->
        DinizConfirmPanel(
            title = removalTitle(conversation),
            lines = removalConsequences(conversation),
            action = tr("Supprimer"),
            destructive = true,
            onConfirm = { viewModel.remove(conversation) },
            onDismiss = { removing = null },
            header = { ConversationAvatar(conversation, 56.dp) },
        )
    }
}

/** Ce que l'on s'apprête à supprimer. */
private fun removalTitle(conversation: ChatConversation): String = when {
    conversation.isRequest -> tr("Supprimer la demande de %1\$s ?", conversation.title)
    conversation.kind == ChatKind.DIRECT -> tr("Supprimer la conversation avec %1\$s ?", conversation.title)
    conversation.kind == ChatKind.GROUP -> tr("Supprimer le groupe « %1\$s » de ta boîte ?", conversation.title)
    else -> tr("Supprimer la conversation du projet « %1\$s » ?", conversation.title)
}

/** Et ce que cela change, pour moi et pour les autres, une conséquence par ligne. */
private fun removalConsequences(conversation: ChatConversation): List<DinizConfirmLine> {
    val name = conversation.title
    if (conversation.isRequest) {
        return listOf(
            DinizConfirmLine(Icons.Outlined.Inbox, tr("Elle disparaît de tes demandes.")),
            DinizConfirmLine(Icons.Outlined.VisibilityOff, tr("%1\$s n'en sait rien et ne voit pas que tu l'as lue.", name)),
        )
    }
    return when (conversation.kind) {
        ChatKind.DIRECT -> listOf(
            DinizConfirmLine(Icons.Outlined.Inbox, tr("Elle disparaît de ta boîte avec tous ses messages, de ton côté seulement.")),
            DinizConfirmLine(Icons.Outlined.PersonOutline, tr("%1\$s garde la sienne et n'en sait rien.", name)),
            DinizConfirmLine(Icons.AutoMirrored.Outlined.Undo, tr("Si cette personne t'écrit de nouveau, la conversation revient, vide.")),
        )
        ChatKind.GROUP -> listOf(
            DinizConfirmLine(Icons.Outlined.Inbox, tr("Ses messages disparaissent de ton côté seulement.")),
            DinizConfirmLine(Icons.Outlined.Groups, tr("Tu restes membre : le prochain message le fera revenir.")),
            DinizConfirmLine(Icons.AutoMirrored.Outlined.ExitToApp, tr("Pour ne plus rien recevoir, quitte le groupe depuis ses détails.")),
        )
        ChatKind.PROJECT -> listOf(
            DinizConfirmLine(Icons.Outlined.Inbox, tr("Ses messages disparaissent de ton côté seulement.")),
            DinizConfirmLine(Icons.Outlined.Groups, tr("L'équipe garde les siens.")),
            DinizConfirmLine(Icons.AutoMirrored.Outlined.Undo, tr("Tu restes dans l'équipe : le prochain message la fera revenir.")),
        )
    }
}

/**
 * Une ligne de la boîte : la toucher l'ouvre, l'appui long propose de l'épingler ; la glisser vers la droite fait
 * apparaître la corbeille derrière elle, et lâchée assez loin, la suppression est proposée, puis la ligne revient.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SwipeToRemove(onOpen: () -> Unit, onLongPress: () -> Unit, onRemove: () -> Unit, removeLabel: String, content: @Composable () -> Unit) {
    val colors = DinizTheme.colors
    val threshold = with(LocalDensity.current) { 96.dp.toPx() }
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    Box(Modifier.fillMaxWidth()) {
        if (offset.value > 0f) {
            // La corbeille, derrière la ligne : la ligne qui glisse la découvre.
            Box(contentAlignment = AbsoluteAlignment.CenterLeft, modifier = Modifier.matchParentSize().background(colors.live)) {
                Image(
                    rememberVectorPainter(Icons.Outlined.Delete), contentDescription = null,
                    colorFilter = ColorFilter.tint(Color.White), modifier = Modifier.padding(start = DinizSpacing.xl).size(22.dp),
                )
            }
        }
        Box(
            Modifier
                .absoluteOffset { IntOffset(offset.value.roundToInt(), 0) }
                .background(colors.background)
                .combinedClickable(onClick = onOpen, onLongClick = onLongPress)
                // Vers la droite seulement, et franchement à l'horizontale : le reste va au défilement de la boîte,
                // et un glissé vers la gauche, à la page (retour au fil).
                .dinizHorizontalPan(
                    accepts = { towardsRight, _ -> towardsRight },
                    onDrag = { delta ->
                        val wasPast = offset.value > threshold
                        val next = (offset.value + delta).coerceAtLeast(0f)
                        scope.launch { offset.snapTo(next) }
                        if ((next > threshold) != wasPast) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    },
                    onRelease = {
                        if (offset.value > threshold) onRemove()
                        scope.launch { offset.animateTo(0f) }
                    },
                )
                .semantics { customActions = listOf(CustomAccessibilityAction(removeLabel) { onRemove(); true }) },
        ) {
            content()
        }
    }
}

@Composable
private fun ConversationRow(conversation: ChatConversation) {
    val colors = DinizTheme.colors
    val unread = conversation.unread > 0
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md),
        modifier = Modifier.fillMaxWidth().padding(horizontal = DinizSpacing.xl, vertical = 11.dp),
    ) {
        ConversationAvatar(conversation, 52.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DinizSpacing.sm)) {
                BasicText(
                    conversation.title,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = if (conversation.kind == ChatKind.PROJECT) DinizTextStyles.oeuvre(21.sp).copy(color = colors.textPrimary)
                    else DinizTextStyles.ui(16.sp, if (unread) FontWeight.SemiBold else FontWeight.Medium).copy(color = colors.textPrimary),
                    modifier = Modifier.weight(1f),
                )
                BasicText(ChatFormat.inboxDate(conversation.lastAt), style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textMuted))
            }
            // Un groupe : qui y écrit et combien ils sont, sous son nom.
            if (conversation.kind == ChatKind.GROUP) {
                BasicText(
                    groupLine(conversation), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textMuted),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DinizSpacing.sm)) {
                BasicText(
                    conversation.lastText,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = DinizTextStyles.ui(14.sp).copy(color = if (unread) colors.textPrimary else colors.textSecondary),
                    modifier = Modifier.weight(1f),
                )
                if (conversation.muted) SmallIcon(Icons.Outlined.NotificationsOff)
                if (conversation.pinned) SmallIcon(Icons.Outlined.PushPin, tr("Épinglée"))
                if (unread) CountBadge(conversation.unread)
            }
        }
    }
}

@Composable
private fun SmallIcon(icon: ImageVector, label: String? = null) {
    Image(
        rememberVectorPainter(icon), contentDescription = label,
        colorFilter = ColorFilter.tint(DinizTheme.colors.textMuted), modifier = Modifier.size(14.dp),
    )
}

/** Le nombre de non-lus, en pastille pleine, aux couleurs de l'aura. */
@Composable
internal fun CountBadge(count: Int) {
    val colors = DinizTheme.colors
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.defaultMinSize(minWidth = 20.dp, minHeight = 20.dp).background(colors.aura, CircleShape).padding(horizontal = 6.dp),
    ) {
        BasicText(
            if (count > 99) "99+" else "$count",
            style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.Bold).copy(color = colors.onAura),
        )
    }
}

/**
 * La photo d'une conversation : la personne en rond ; un groupe en carré arrondi (sa photo, sinon ses initiales) ; la
 * couverture d'un ancien projet.
 */
@Composable
internal fun ConversationAvatar(conversation: ChatConversation, size: Dp) {
    val colors = DinizTheme.colors
    when (conversation.kind) {
        ChatKind.PROJECT -> Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(size).clip(RoundedCornerShape(size * 0.27f)).background(colors.surfaceRaised),
        ) {
            Image(
                rememberVectorPainter(Icons.Outlined.Movie), contentDescription = null,
                colorFilter = ColorFilter.tint(colors.textSecondary), modifier = Modifier.size(size * 0.4f),
            )
            conversation.project?.coverUrl?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        }
        ChatKind.GROUP -> GroupAvatar(conversation.title, conversation.photoUrl, size)
        ChatKind.DIRECT -> {
            val person = conversation.avatars.firstOrNull()
            DinizAvatar(person?.avatarUrl, person?.displayName ?: conversation.title, size)
        }
    }
}

@Composable
internal fun SearchField(
    query: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = tr("Rechercher"),
    label: String = placeholder,
    clearLabel: String = tr("Effacer"),
) {
    val colors = DinizTheme.colors
    val style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DinizSpacing.sm),
        modifier = modifier.fillMaxWidth().height(38.dp).background(colors.surface, RoundedCornerShape(DinizRadius.md))
            .padding(horizontal = DinizSpacing.md),
    ) {
        Image(rememberVectorPainter(Icons.Outlined.Search), null, colorFilter = ColorFilter.tint(colors.textSecondary), modifier = Modifier.size(18.dp))
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) BasicText(placeholder, Modifier.fillMaxWidth(), style = style.paragraph().copy(color = colors.textMuted))
            BasicTextField(query, onChange, singleLine = true, textStyle = style.paragraph(), cursorBrush = SolidColor(colors.textPrimary), modifier = Modifier.fillMaxWidth().semantics { contentDescription = label })
        }
        if (query.isNotEmpty()) {
            Image(
                rememberVectorPainter(Icons.Outlined.Close), contentDescription = clearLabel,
                colorFilter = ColorFilter.tint(colors.textMuted),
                modifier = Modifier.size(18.dp).clickable(role = Role.Button) { onChange("") },
            )
        }
    }
}

/** Une icône seule à toucher, en trait, sans bulle : 44 dp de zone. */
@Composable
internal fun IconButton(icon: ImageVector, label: String, tint: Color = DinizTheme.colors.textPrimary, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(44.dp).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label },
    ) {
        Image(rememberVectorPainter(icon), contentDescription = null, colorFilter = ColorFilter.tint(tint), modifier = Modifier.size(22.dp))
    }
}

/** Une ligne d'action dans un panneau : icône, titre, et une précision en dessous. */
@Composable
internal fun PanelRow(title: String, icon: ImageVector, detail: String = "", destructive: Boolean = false, onClick: () -> Unit) {
    val colors = DinizTheme.colors
    val tint = if (destructive) colors.live else colors.textPrimary
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md),
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Button, onClick = onClick),
    ) {
        Image(rememberVectorPainter(icon), contentDescription = null, colorFilter = ColorFilter.tint(tint), modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f)) {
            BasicText(title, style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.Medium).copy(color = tint))
            if (detail.isNotEmpty()) BasicText(detail, style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary))
        }
    }
}

/** Les réglages : qui peut m'écrire, accusés de lecture, photos des inconnus. */
@Composable
internal fun ChatSettingsPage(viewModel: MessagesViewModel, onBack: () -> Unit) {
    val colors = DinizTheme.colors
    val state by viewModel.inbox.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.loadSettings() }
    Column(Modifier.fillMaxSize().background(colors.background)) {
        Row(Modifier.padding(horizontal = DinizSpacing.sm, vertical = DinizSpacing.xs)) {
            IconButton(Icons.AutoMirrored.Outlined.ArrowBack, tr("Retour"), onClick = onBack)
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = DinizSpacing.xl).padding(bottom = DinizSpacing.xl),
            verticalArrangement = Arrangement.spacedBy(DinizSpacing.lg),
        ) {
            BasicText(
                tr("Messages"),
                style = DinizTextStyles.ui(32.sp, FontWeight.Bold).copy(color = colors.textPrimary, letterSpacing = (-0.8).sp).spacedFor(tr("Messages")),
            )
            val settings = state.settings
            if (settings == null) {
                val message = state.settingsMessage
                if (message != null) DinizLoadFailure(message, onRetry = { viewModel.loadSettings() }) else DinizLoading()
                return@Column
            }
            // Chaque rubrique en carte, les choix en boutons radio (comme l'iPhone).
            SettingsCard(tr("QUI PEUT M'ÉCRIRE")) {
                app.diniz.core.domain.WhoCanWrite.entries.forEach { option ->
                    val on = settings.whoCanWrite == option
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp)
                            .selectable(on, role = Role.RadioButton) { viewModel.saveSettings(settings.copy(whoCanWrite = option)) }
                            .padding(horizontal = DinizSpacing.lg),
                    ) {
                        Column(Modifier.weight(1f).padding(vertical = DinizSpacing.sm)) {
                            BasicText(option.label, style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.Medium).copy(color = colors.textPrimary))
                            BasicText(option.detail, style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary))
                        }
                        Image(
                            rememberVectorPainter(if (on) Icons.Outlined.RadioButtonChecked else Icons.Outlined.RadioButtonUnchecked), null,
                            colorFilter = ColorFilter.tint(colors.textPrimary), modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
            SettingsCard(tr("LECTURE")) {
                Box(Modifier.padding(horizontal = DinizSpacing.lg, vertical = DinizSpacing.md)) {
                    ToggleRow(
                        tr("Accusés de lecture"),
                        tr("Les autres voient « Vu » sous leurs messages, et toi sous les tiens"),
                        settings.readReceipts,
                    ) { viewModel.saveSettings(settings.copy(readReceipts = it)) }
                }
            }
            SettingsCard(tr("PROTECTION")) {
                Box(Modifier.padding(horizontal = DinizSpacing.lg, vertical = DinizSpacing.md)) {
                    ToggleRow(
                        tr("Flouter les photos des inconnus"),
                        tr("Une photo reçue en demande reste floutée tant que tu ne l'ouvres pas"),
                        settings.blurUnknown,
                    ) { viewModel.saveSettings(settings.copy(blurUnknown = it)) }
                }
            }
        }
    }
}

/** Une rubrique des réglages : son titre, puis ses lignes dans une carte. */
@Composable
private fun SettingsCard(title: String, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    val colors = DinizTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm)) {
        BasicText(title, style = DinizTextStyles.label.copy(color = colors.textSecondary))
        Column(Modifier.fillMaxWidth().background(colors.surface, RoundedCornerShape(DinizRadius.md)), content = content)
    }
}

@Composable
private fun ToggleRow(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val colors = DinizTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md),
        modifier = Modifier.fillMaxWidth().clickable(role = Role.Switch) { onChange(!checked) },
    ) {
        Column(Modifier.weight(1f)) {
            BasicText(title, style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.Medium).copy(color = colors.textPrimary))
            BasicText(detail, style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary))
        }
        ChatToggle(checked)
    }
}

/** L'interrupteur de la messagerie (sa pastille seule ; la ligne entière se touche). */
@Composable
internal fun ChatToggle(checked: Boolean) {
    val colors = DinizTheme.colors
    Box(
        contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
        modifier = Modifier.size(width = 44.dp, height = 26.dp)
            .background(if (checked) colors.textPrimary else colors.border, CircleShape).padding(3.dp),
    ) {
        Box(Modifier.size(20.dp).background(if (checked) colors.onPrimary else colors.textMuted, CircleShape))
    }
}

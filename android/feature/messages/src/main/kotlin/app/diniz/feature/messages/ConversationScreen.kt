package app.diniz.feature.messages

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import app.diniz.core.designsystem.component.DinizSystemBarsBackground
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.ui.text.font.FontFamily
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.automirrored.outlined.Forward
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Call
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import app.diniz.core.domain.VoicePerson
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.ui.graphics.Brush
import app.diniz.core.designsystem.component.LoopingVideo
import app.diniz.core.designsystem.theme.shownUrl
import app.diniz.core.designsystem.theme.thumbnailUrl
import app.diniz.core.designsystem.echo.EchoViewer
import app.diniz.core.designsystem.i18n.localPattern
import app.diniz.core.designsystem.label.label
import app.diniz.core.domain.ChatProject
import app.diniz.core.domain.ChatWork
import app.diniz.core.designsystem.theme.paragraph
import app.diniz.core.designsystem.theme.DinizRadius
import android.content.ClipData
import android.media.MediaPlayer
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Close
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.diniz.core.designsystem.component.DinizAvatar
import app.diniz.core.designsystem.component.DinizBottomPanel
import app.diniz.core.designsystem.component.DinizLayer
import app.diniz.core.designsystem.component.DinizLayerEffect
import app.diniz.core.designsystem.component.DinizLoadFailure
import app.diniz.core.designsystem.component.DinizLoading
import app.diniz.core.designsystem.component.dismissKeyboardOnSwipeDown
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.ChatConversation
import app.diniz.core.domain.ChatKind
import app.diniz.core.domain.ChatMedia
import app.diniz.core.domain.ChatMessage
import app.diniz.core.domain.ChatMessageKind
import app.diniz.core.domain.ChatReply
import app.diniz.core.domain.LoadState
import app.diniz.core.domain.MediaUpload
import app.diniz.core.domain.ReportReason
import app.diniz.core.domain.tr
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Les motifs proposés pour signaler un message. */
internal val chatReportReasons = listOf(ReportReason.HARASSMENT, ReportReason.INAPPROPRIATE, ReportReason.SPAM, ReportReason.IMPERSONATION, ReportReason.OTHER)
private val emojis = listOf("❤️", "😂", "😮", "😢", "🔥", "👏")

/** Une conversation : à deux ou en groupe (animé par son créateur, ou non) ; une demande s'y lit avant d'être acceptée. */
@Composable
internal fun ConversationScreen(thread: ThreadState, viewModel: MessagesViewModel, onBack: () -> Unit, onOpenProfile: (String) -> Unit) {
    val colors = DinizTheme.colors
    val conversation = thread.conversation
    var page by remember(thread.id) { mutableStateOf<ThreadPage>(ThreadPage.Chat) }
    var acting by remember { mutableStateOf<ChatMessage?>(null) }
    var viewing by remember { mutableStateOf<Pair<ChatMessage, String>?>(null) }
    var forwarding by remember { mutableStateOf<ChatMessage?>(null) }
    var openedWork by remember { mutableStateOf<String?>(null) }
    var options by remember { mutableStateOf(false) }
    // Un appel audio, dans une conversation à deux qu'on peut écrire (ni demande en attente, ni personne bloquée) ;
    // seulement dans la version de dev (les appels n'existent pas dans l'APK de prod).
    val calls = hiltViewModel<CallButtonViewModel>().calls
    val callee = conversation?.takeIf { it.kind == ChatKind.DIRECT && !it.isRequest && it.canWrite && !it.blockedByMe }
        ?.members?.firstOrNull { !it.isMe }?.person
    val onCall = if (calls != null && callee != null) calls.rememberCall(VoicePerson(callee.handle, callee.displayName, callee.avatarUrl)) else null
    // Les pages d'une conversation, comme sur l'iPhone : les détails, puis la recherche, les partagés ou les réglages.
    // Ces pages commencent sous la barre d'état ; seule la conversation y pose son fond.
    val belowStatusBar = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
    when (val current = page) {
        ThreadPage.Details -> {
            Box(belowStatusBar) { ConversationDetailsPage(thread, viewModel, onBack = { page = ThreadPage.Chat }, onOpen = { page = it }, onOpenProfile = onOpenProfile) }
            return
        }
        ThreadPage.Writers -> {
            Box(belowStatusBar) { GroupWritersPage(thread, viewModel, onBack = { page = ThreadPage.Chat }, onOpenProfile = onOpenProfile) }
            return
        }
        ThreadPage.Search -> {
            Box(belowStatusBar) { ChatSearchPage(viewModel) { page = ThreadPage.Details } }
            return
        }
        is ThreadPage.Shared -> {
            Box(belowStatusBar) { SharedPage(viewModel, current.what) { page = ThreadPage.Details } }
            return
        }
        ThreadPage.Settings -> {
            BackHandler { page = ThreadPage.Details }
            Box(belowStatusBar) { ChatSettingsPage(viewModel) { page = ThreadPage.Details } }
            return
        }
        ThreadPage.Chat -> Unit
    }
    // Le thème de la conversation : son fond couvre tout l'écran (sous la barre d'état et la barre de gestes), son mode
    // vaut pour la barre du haut, les messages et l'écriture (pas pour les panneaux qu'elle ouvre).
    val theme = ChatTheme(conversation?.theme.orEmpty())
    DinizSystemBarsBackground(theme.dark)
    Box(Modifier.fillMaxSize().background(theme.background ?: SolidColor(colors.background))) {
    DinizTheme(darkTheme = theme.dark ?: isSystemInDarkTheme()) {
    Column(
        Modifier.fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .navigationBarsPadding().imePadding(),
    ) {
        Header(
            conversation, onBack,
            // Le groupe que j'anime : son nom ouvre « Qui écrit » ; les détails restent sous « ••• ».
            onDetails = { page = if (conversation?.kind == ChatKind.GROUP && conversation.isOwner) ThreadPage.Writers else ThreadPage.Details },
            onMore = { if (conversation?.kind == ChatKind.DIRECT) options = true else page = ThreadPage.Details },
            onCall = onCall,
        )
        when {
            conversation != null -> {
                if (conversation.isRequest) RequestBanner(conversation)
                Messages(
                    thread, conversation, Modifier.weight(1f),
                    onAct = { acting = it },
                    onOpenMedia = { message, media -> viewing = message to media.id },
                    onOpenWork = { openedWork = it },
                    onLoadEarlier = viewModel::loadEarlier,
                )
                Footer(thread, conversation, viewModel, onMore = { options = true })
            }
            thread.loadState == LoadState.FAILED -> Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                DinizLoadFailure(tr("Impossible d'ouvrir la conversation"), onRetry = viewModel::retry)
            }
            else -> Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { DinizLoading() }
        }
    }
    }
    }
    acting?.let { message -> MessageActions(message, conversation, viewModel, onForward = { forwarding = message }) { acting = null } }
    forwarding?.let { message -> ForwardPanel(message, viewModel) { forwarding = null } }
    viewing?.let { (message, start) -> ChatMediaViewer(message.media, start) { viewing = null } }
    openedWork?.let { id -> EchoViewer(id) { openedWork = null } }
    if (options && conversation != null) ConversationOptionsPanel(conversation, viewModel, onOpenProfile) { options = false }
}

@Composable
private fun Header(conversation: ChatConversation?, onBack: () -> Unit, onDetails: () -> Unit, onMore: () -> Unit, onCall: (() -> Unit)?) {
    val colors = DinizTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DinizSpacing.sm),
        modifier = Modifier.fillMaxWidth().padding(horizontal = DinizSpacing.sm, vertical = DinizSpacing.xs),
    ) {
        IconButton(Icons.AutoMirrored.Outlined.ArrowBack, tr("Retour"), onClick = onBack)
        if (conversation != null) {
            val opensWriters = conversation.kind == ChatKind.GROUP && conversation.isOwner
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
                    .clickable(role = Role.Button, onClickLabel = if (opensWriters) tr("Qui écrit") else tr("Détails de la conversation"), onClick = onDetails),
            ) {
                ConversationAvatar(conversation, if (conversation.kind == ChatKind.GROUP) 38.dp else 34.dp)
                Column(Modifier.weight(1f)) {
                    BasicText(
                        conversation.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = if (conversation.kind == ChatKind.PROJECT) DinizTextStyles.oeuvre(19.sp).copy(color = colors.textPrimary)
                        else DinizTextStyles.ui(16.sp, FontWeight.SemiBold).copy(color = colors.textPrimary),
                    )
                    // Un groupe dit qui écrit et combien le lisent.
                    BasicText(conversation.subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary))
                }
            }
            if (onCall != null) IconButton(Icons.Outlined.Call, tr("Appeler %1\$s", conversation.title), onClick = onCall)
            IconButton(Icons.Outlined.MoreHoriz, tr("Options de la conversation"), onClick = onMore)
        }
    }
}

/** Dans un groupe, la demande est une invitation : c'est le groupe qui ne sait rien, pas une personne. */
@Composable
private fun RequestBanner(conversation: ChatConversation) {
    val colors = DinizTheme.colors
    Box(Modifier.fillMaxWidth().padding(top = DinizSpacing.sm), contentAlignment = Alignment.Center) {
        BasicText(
            if (conversation.kind == ChatKind.GROUP) tr("Invitation · le groupe ne sait pas que tu lis")
            else tr("Demande · %1\$s ne sait pas que tu lis", conversation.title),
            style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.SemiBold).copy(color = colors.textSecondary),
            modifier = Modifier.background(colors.surface, CircleShape).padding(horizontal = DinizSpacing.md, vertical = 6.dp),
        )
    }
}

@Composable
private fun Messages(
    thread: ThreadState,
    conversation: ChatConversation,
    modifier: Modifier,
    onAct: (ChatMessage) -> Unit,
    onOpenMedia: (ChatMessage, ChatMedia) -> Unit,
    onOpenWork: (String) -> Unit,
    onLoadEarlier: () -> Unit,
) {
    val theme = ChatTheme(conversation.theme)
    val colors = DinizTheme.colors
    val messages = thread.messages
    val lastMine = messages.lastOrNull { it.isMine }
    val list = rememberLazyListState()
    // Le dernier message en bas, toujours visible à l'arrivée et quand un nouveau s'ajoute.
    // (Les plus anciens, chargés en remontant, ne font pas redescendre la liste.)
    val newest = messages.lastOrNull()?.id
    LaunchedEffect(newest) { if (messages.isNotEmpty()) list.scrollToItem(list.layoutInfo.totalItemsCount - 1) }
    LazyColumn(
        state = list,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.Bottom),
        modifier = modifier.fillMaxWidth().dismissKeyboardOnSwipeDown().padding(horizontal = DinizSpacing.lg),
    ) {
        // En remontant : les messages d'avant arrivent (pages de 50).
        if (thread.hasEarlier && messages.isNotEmpty()) {
            item(key = "earlier") {
                LaunchedEffect(messages.firstOrNull()?.id) { onLoadEarlier() }
                BasicText(
                    tr("Chargement…"),
                    style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textMuted, textAlign = TextAlign.Center),
                    modifier = Modifier.fillMaxWidth().padding(vertical = DinizSpacing.md),
                )
            }
        }
        conversation.project?.let { project -> item(key = "project") { ProjectCard(project) } }
        itemsIndexed(messages, key = { _, m -> m.id }) { index, message ->
            val previous = messages.getOrNull(index - 1)
            Column(Modifier.fillMaxWidth()) {
                if (ChatFormat.needsSeparator(message.createdAt, previous?.createdAt)) {
                    BasicText(
                        ChatFormat.separator(message.createdAt),
                        style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary, textAlign = TextAlign.Center),
                        modifier = Modifier.fillMaxWidth().padding(vertical = DinizSpacing.sm),
                    )
                }
                // Un groupe animé se lit comme un fil : chaque message dit qui l'écrit, et quand.
                val animated = conversation.isAnimated
                if (animated) {
                    if (previous != null) Spacer(Modifier.height(10.dp))
                } else if (previous != null && previous.isMine != message.isMine) {
                    Spacer(Modifier.height(6.dp))
                }
                MessageRow(
                    message,
                    theme = theme,
                    inGroup = conversation.kind != ChatKind.DIRECT,
                    showsAuthor = animated || (conversation.kind != ChatKind.DIRECT && previous?.author?.handle != message.author?.handle),
                    isAnimated = animated,
                    showsAura = conversation.kind == ChatKind.GROUP,
                    onAct = { onAct(message) },
                    onOpenMedia = { onOpenMedia(message, it) },
                    onOpenWork = onOpenWork,
                )
                // « Modifié » et le minuteur de l'éphémère, ensemble s'il le faut (comme l'iPhone).
                if (message.edited || message.ephemeral) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.align(if (message.isMine) Alignment.End else Alignment.Start).padding(horizontal = 4.dp),
                    ) {
                        if (message.edited) BasicText(tr("Modifié"), style = DinizTextStyles.ui(DinizFontSize.label).copy(color = colors.textSecondary))
                        if (message.ephemeral) {
                            Image(
                                rememberVectorPainter(Icons.Outlined.Timer), tr("Éphémère"),
                                colorFilter = ColorFilter.tint(colors.textSecondary), modifier = Modifier.size(12.dp),
                            )
                        }
                    }
                }
                if (message.id == lastMine?.id) {
                    seenText(conversation, message)?.let {
                        BasicText(
                            it,
                            style = DinizTextStyles.ui(DinizFontSize.label).copy(color = colors.textSecondary),
                            modifier = Modifier.align(Alignment.End).padding(end = 4.dp, top = 2.dp),
                        )
                    }
                }
            }
        }
        if (thread.typing.isNotEmpty()) {
            item(key = "typing") {
                TypingBubble(theme.theirs(), Modifier.semantics { contentDescription = tr("%1\$s écrit", thread.typing.joinToString(", ")) })
            }
        }
        item { Spacer(Modifier.height(DinizSpacing.sm)) }
    }
}

/** « Vu à 20:41 » sous mon dernier message, à deux ; « Vu par Lina, Yanis » en groupe. */
private fun seenText(conversation: ChatConversation, message: ChatMessage): String? {
    val readers = conversation.reads.filter { !it.readAt.isBefore(message.createdAt) }
    if (readers.isEmpty()) return null
    if (conversation.kind == ChatKind.DIRECT) return tr("Vu à %1\$s", ChatFormat.clock(readers.first().readAt))
    return tr("Vu par %1\$s", readers.joinToString(", ") { it.name })
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageRow(
    message: ChatMessage,
    theme: ChatTheme,
    inGroup: Boolean,
    showsAuthor: Boolean,
    /** Un groupe animé : la photo en haut, « nom · heure » au-dessus de chaque message, la bulle aux coins égaux. */
    isAnimated: Boolean,
    /** En groupe : l'aura reçue par le message, sous sa bulle. */
    showsAura: Boolean,
    onAct: () -> Unit,
    onOpenMedia: (ChatMedia) -> Unit,
    onOpenWork: (String) -> Unit,
) {
    val colors = DinizTheme.colors
    val haptics = LocalHapticFeedback.current
    if (message.kind == ChatMessageKind.SYSTEM) {
        BasicText(
            message.text,
            style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary, textAlign = TextAlign.Center),
            modifier = Modifier.fillMaxWidth().padding(vertical = DinizSpacing.sm),
        )
        return
    }
    val longPress = Modifier.combinedClickable(
        onClick = {},
        onLongClick = {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            onAct()
        },
        onLongClickLabel = tr("Actions sur le message"),
    )
    val avatarSize = if (isAnimated) 30.dp else 28.dp
    val avatarGap = if (isAnimated) 10.dp else DinizSpacing.sm
    Row(
        verticalAlignment = if (isAnimated) Alignment.Top else Alignment.Bottom,
        horizontalArrangement = if (message.isMine) Arrangement.End else Arrangement.Start,
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (!message.isMine && showsAuthor) {
            message.author?.let { DinizAvatar(it.avatarUrl, it.displayName, avatarSize) }
            Spacer(Modifier.width(avatarGap))
        } else if (!message.isMine && inGroup) {
            // En groupe, les bulles suivantes d'une personne restent sous la place de sa photo (comme l'iPhone).
            Spacer(Modifier.width(avatarSize + avatarGap))
        }
        Column(
            horizontalAlignment = if (message.isMine) Alignment.End else Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.widthIn(max = 290.dp),
        ) {
            if (!message.isMine && showsAuthor) {
                message.author?.let {
                    if (isAnimated) {
                        BasicText(
                            "${it.displayName} · ${ChatFormat.clock(message.createdAt)}", maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary),
                        )
                    } else {
                        BasicText(it.displayName, style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.SemiBold).copy(color = colors.textSecondary))
                    }
                }
            }
            // Dans un groupe animé, les bulles des autres ont les quatre coins égaux : on y lit, on n'y converse pas.
            val even = isAnimated && !message.isMine
            if (message.forwarded) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Image(rememberVectorPainter(Icons.AutoMirrored.Outlined.Forward), null, colorFilter = ColorFilter.tint(colors.textSecondary), modifier = Modifier.size(12.dp))
                    BasicText(tr("Transféré"), style = DinizTextStyles.ui(DinizFontSize.label, FontWeight.Medium).copy(color = colors.textSecondary))
                }
            }
            when (message.kind) {
                ChatMessageKind.MEDIA -> {
                    MediaGrid(message.media, onOpen = onOpenMedia, modifier = longPress)
                    if (message.text.isNotEmpty() || message.replyTo != null) TextBubble(message, theme, longPress, even)
                }
                ChatMessageKind.VOICE -> VoiceBubble(message, theme, longPress)
                ChatMessageKind.WORK -> {
                    message.work?.let { work -> WorkCard(work, longPress) { onOpenWork(work.id) } }
                    if (message.text.isNotEmpty()) TextBubble(message, theme, longPress, even)
                }
                else -> TextBubble(message, theme, longPress, even)
            }
            if (message.reactions.isNotEmpty()) {
                BasicText(
                    message.reactions.joinToString(" ") { if (it.count > 1) "${it.emoji} ${it.count}" else it.emoji },
                    style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.SemiBold).copy(color = colors.textPrimary),
                    modifier = Modifier.background(colors.surfaceRaised, CircleShape).padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
            if (showsAura && (message.aura.total != 0 || message.aura.mine != 0)) MessageAuraLine(message.aura)
        }
    }
}

/** [even] : les quatre coins égaux (les bulles des autres dans un groupe animé). */
private fun bubbleShape(mine: Boolean, even: Boolean = false) = when {
    even -> RoundedCornerShape(16.dp)
    mine -> RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomEnd = 6.dp, bottomStart = 20.dp)
    else -> RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomEnd = 20.dp, bottomStart = 6.dp)
}

@Composable
private fun TextBubble(message: ChatMessage, theme: ChatTheme, longPress: Modifier, even: Boolean = false) {
    val colors = DinizTheme.colors
    val ink = if (message.isMine) theme.onMine() else colors.textPrimary
    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = longPress
            .clip(bubbleShape(message.isMine, even))
            .then(if (message.isMine) Modifier.background(theme.mine()) else Modifier.background(theme.theirs()))
            .padding(horizontal = if (message.replyTo == null) 14.dp else 6.dp, vertical = if (message.replyTo == null) 10.dp else 6.dp),
    ) {
        message.replyTo?.let { Quote(it, ink) }
        if (message.text.isNotEmpty()) {
            BasicText(
                message.text,
                style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = ink, lineHeight = 20.sp).paragraph(),
                modifier = Modifier.padding(horizontal = if (message.replyTo == null) 0.dp else 8.dp, vertical = if (message.replyTo == null) 0.dp else 4.dp),
            )
        }
    }
}

@Composable
private fun Quote(reply: ChatReply, ink: Color) {
    Column(Modifier.fillMaxWidth().background(ink.copy(alpha = 0.1f), RoundedCornerShape(14.dp)).padding(horizontal = 10.dp, vertical = 7.dp)) {
        BasicText(reply.authorName, style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.Bold).copy(color = ink))
        BasicText(reply.preview, maxLines = 2, overflow = TextOverflow.Ellipsis, style = DinizTextStyles.ui(DinizFontSize.body).copy(color = ink.copy(alpha = 0.8f)))
    }
}

/** Les photos et vidéos d'un message : une seule en grand, plusieurs en grille ; floutées jusqu'au toucher. */
@Composable
private fun MediaGrid(media: List<ChatMedia>, onOpen: (ChatMedia) -> Unit, modifier: Modifier) {
    val colors = DinizTheme.colors
    val single = media.size == 1
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        media.chunked(if (single) 1 else 2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                row.forEach { item ->
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(width = if (single) 220.dp else 128.dp, height = if (single) 260.dp else 150.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(colors.surfaceRaised)
                            .clickable(role = Role.Image) { onOpen(item) },
                    ) {
                        AsyncImage(
                            item.posterUrl ?: item.thumbnailUrl, contentDescription = if (item.kind == "video") tr("Vidéo") else tr("Photo"),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize().then(if (item.blurred) Modifier.blur(24.dp) else Modifier),
                        )
                        if (item.kind == "video" && !item.blurred) {
                            Image(rememberVectorPainter(Icons.Outlined.PlayCircle), null, colorFilter = ColorFilter.tint(Color.White), modifier = Modifier.size(36.dp))
                        }
                        // Floutée : un voile (le flou ne marche qu'à partir d'Android 12) et « Toucher pour voir ».
                        if (item.blurred) {
                            Box(Modifier.fillMaxSize().background(colors.surface.copy(alpha = 0.82f)))
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Image(rememberVectorPainter(Icons.Outlined.VisibilityOff), null, colorFilter = ColorFilter.tint(colors.textPrimary), modifier = Modifier.size(20.dp))
                                BasicText(tr("Toucher pour voir"), style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.SemiBold).copy(color = colors.textPrimary))
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Les photos et vidéos d'un message, en plein écran ; on glisse de l'une à l'autre, les vidéos jouent (comme l'iPhone). */
@Composable
internal fun ChatMediaViewer(media: List<ChatMedia>, startId: String?, onClose: () -> Unit) {
    if (media.isEmpty()) return
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        // Une visionneuse : refermée après un quart d'heure dehors.
        DinizLayerEffect(DinizLayer.READING, onClose)
        val pager = rememberPagerState(initialPage = media.indexOfFirst { it.id == startId }.coerceAtLeast(0)) { media.size }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { page ->
                val item = media[page]
                val context = LocalContext.current
                val url = remember(item.id) { item.shownUrl(context) }
                if (item.kind == "video" && url != null) {
                    LoopingVideo(url, isActive = pager.currentPage == page, onProgress = {}, modifier = Modifier.fillMaxSize())
                } else {
                    AsyncImage(url ?: item.posterUrl, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.align(Alignment.TopStart).fillMaxWidth().statusBarsPadding().padding(DinizSpacing.sm),
            ) {
                IconButton(Icons.Outlined.Close, tr("Fermer"), tint = Color.White, onClick = onClose)
                if (media.size > 1) {
                    BasicText(
                        "${pager.currentPage + 1} / ${media.size}",
                        style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = Color.White),
                        modifier = Modifier.weight(1f).padding(end = 44.dp),
                    )
                }
            }
        }
    }
}

/** Une œuvre partagée : sa couverture, son titre, « Nadia · Cinéma · 6 min », « Voir l'œuvre » (comme l'iPhone). */
@Composable
internal fun WorkCard(work: ChatWork, modifier: Modifier = Modifier, onOpen: () -> Unit) {
    val colors = DinizTheme.colors
    val details = buildList {
        add(work.creatorName)
        work.domain?.let { add(it.label) }
        if (work.duration >= 1) add(if (work.duration >= 60) tr("%1\$d min", (work.duration / 60).toInt()) else tr("%1\$d s", work.duration.toInt()))
    }.joinToString(" · ")
    Column(
        modifier.width(236.dp).clip(RoundedCornerShape(18.dp)).background(colors.surface)
            .border(0.5.dp, colors.border, RoundedCornerShape(18.dp))
            .clickable(enabled = work.available, role = Role.Button, onClickLabel = tr("Voir l'œuvre"), onClick = onOpen),
    ) {
        Box(Modifier.fillMaxWidth().height(262.dp).background(colors.surfaceRaised), contentAlignment = Alignment.BottomStart) {
            if (work.coverUrl != null) AsyncImage(work.coverUrl, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.78f))))
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                BasicText(
                    if (work.available) work.title else tr("Œuvre indisponible"), maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = DinizTextStyles.oeuvre(26.sp).copy(color = Color.White),
                )
                if (work.available) BasicText(details, style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.82f)))
            }
        }
        if (work.available) {
            Row(Modifier.fillMaxWidth().height(42.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                BasicText(tr("Voir l'œuvre"), Modifier.weight(1f), style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = colors.textPrimary))
                Image(rememberVectorPainter(Icons.AutoMirrored.Outlined.KeyboardArrowRight), null, colorFilter = ColorFilter.tint(colors.textPrimary), modifier = Modifier.size(16.dp))
            }
        }
    }
}

/** Le projet d'une conversation d'équipe, en tête : « Court-métrage · 12 → 18 janv. · Tanger ». */
@Composable
private fun ProjectCard(project: ChatProject) {
    val colors = DinizTheme.colors
    val day = localPattern("dMMM")
    val start = runCatching { java.time.LocalDate.parse(project.shootStart) }.getOrNull()
    val end = runCatching { java.time.LocalDate.parse(project.shootEnd) }.getOrNull()
    val line = buildList {
        if (project.kind.isNotEmpty()) add(project.kind)
        if (start != null) add(if (end != null && end != start) "${day.format(start)} → ${day.format(end)}" else day.format(start))
        if (project.city.isNotEmpty()) add(project.city)
    }.joinToString(" · ")
    Column(
        Modifier.fillMaxWidth().padding(vertical = DinizSpacing.sm).clip(RoundedCornerShape(DinizRadius.md)).background(colors.surface).padding(DinizSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        BasicText(tr("PROJET"), style = DinizTextStyles.ui(DinizFontSize.label, FontWeight.SemiBold).copy(color = colors.textSecondary, letterSpacing = 2.sp))
        BasicText(project.title, style = DinizTextStyles.oeuvre(24.sp).copy(color = colors.textPrimary))
        if (line.isNotEmpty()) BasicText(line, style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary))
    }
}

/** « … écrit » : trois points qui s'allument tour à tour, dans une bulle. */
@Composable
private fun TypingBubble(fill: Color, modifier: Modifier = Modifier) {
    val colors = DinizTheme.colors
    val beat by rememberInfiniteTransition(label = "écrit").animateFloat(
        initialValue = 0f, targetValue = 3f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart), label = "points",
    )
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.padding(top = 4.dp).background(fill, RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomEnd = 18.dp, bottomStart = 6.dp)).padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        repeat(3) { dot ->
            val on = beat.toInt() == dot
            Box(Modifier.size(7.dp).background(colors.textSecondary.copy(alpha = if (on) 1f else 0.35f), CircleShape))
        }
    }
}

@Composable
private fun Footer(thread: ThreadState, conversation: ChatConversation, viewModel: MessagesViewModel, onMore: () -> Unit) {
    val colors = DinizTheme.colors
    Column(Modifier.fillMaxWidth().padding(bottom = DinizSpacing.sm), verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm)) {
        thread.notice?.let {
            BasicText(
                it, style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.auraText, textAlign = TextAlign.Center),
                modifier = Modifier.fillMaxWidth().padding(horizontal = DinizSpacing.xl),
            )
        }
        when {
            conversation.isRequest -> RequestFooter(conversation, onAccept = viewModel::accept, onRefuse = viewModel::refuse, onMore = onMore)
            conversation.canWrite -> Composer(thread, conversation, viewModel)
            // Un groupe où je n'écris pas : je le lis, je donne mon aura, je peux demander la parole.
            conversation.kind == ChatKind.GROUP -> GroupReaderFooter(conversation, viewModel)
            else -> BasicText(
                conversation.cannotWrite,
                style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary, textAlign = TextAlign.Center),
                modifier = Modifier.fillMaxWidth().padding(DinizSpacing.lg),
            )
        }
    }
}

/** Une demande ouverte : la lire, puis l'accepter ou la refuser. */
@Composable
private fun RequestFooter(conversation: ChatConversation, onAccept: () -> Unit, onRefuse: () -> Unit, onMore: () -> Unit) {
    val colors = DinizTheme.colors
    Column(Modifier.padding(horizontal = DinizSpacing.xl), verticalArrangement = Arrangement.spacedBy(DinizSpacing.md)) {
        // Ce qu'accepter change. Dans un groupe, on y entre ; retirer ses messages tant que l'autre n'a pas accepté ne
        // vaut qu'à deux.
        BasicText(
            if (conversation.kind == ChatKind.GROUP) tr("Accepter te fait entrer dans le groupe, et ses membres verront que tu as lu.")
            else tr("Accepter ouvre la conversation, et %1\$s verra que tu as lu. Tant que tu n'as pas accepté, la personne peut retirer ses messages.", conversation.title),
            style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary, textAlign = TextAlign.Center),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md)) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.weight(1f).heightIn(min = 50.dp).background(colors.surfaceRaised, CircleShape).clickable(role = Role.Button, onClick = onRefuse),
            ) { BasicText(tr("Refuser"), style = DinizTextStyles.ui(16.sp, FontWeight.SemiBold).copy(color = colors.textPrimary)) }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.weight(1f).heightIn(min = 50.dp).background(colors.textPrimary, CircleShape).clickable(role = Role.Button, onClick = onAccept),
            ) { BasicText(tr("Accepter"), style = DinizTextStyles.ui(16.sp, FontWeight.Bold).copy(color = colors.onPrimary)) }
        }
        // Bloquer ou signaler : le panneau d'options de la conversation, comme le « ··· » de l'en-tête. Dans un groupe,
        // il n'y a pas une personne à bloquer ici (le panneau s'ouvrirait vide) : ses membres sont sous « ••• », et un
        // message se signale d'un appui long.
        if (conversation.kind == ChatKind.DIRECT) {
            BasicText(
                tr("Bloquer ou signaler"),
                style = DinizTextStyles.ui((DinizFontSize.body.value + 1).sp, FontWeight.SemiBold).copy(color = colors.textSecondary, textAlign = TextAlign.Center),
                modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onMore).padding(vertical = 12.dp),
            )
        }
    }
}

/** Le champ d'écriture : photos et vidéos, texte ; la réponse ou la modification en cours au-dessus. */
@Composable
private fun Composer(thread: ThreadState, conversation: ChatConversation, viewModel: MessagesViewModel) {
    val colors = DinizTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val uploads = withContext(Dispatchers.IO) {
                uris.mapNotNull { uri ->
                    val type = context.contentResolver.getType(uri) ?: "image/jpeg"
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@mapNotNull null
                    MediaUpload(bytes, if (type.startsWith("video")) "video.mp4" else "photo.jpg", type)
                }
            }
            viewModel.send(uploads)
        }
    }
    val recorder = remember { VoiceRecorder(context) }
    var micDenied by remember { mutableStateOf(false) }
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        micDenied = !granted
        if (granted) recorder.start()
    }
    DisposableEffect(Unit) { onDispose { recorder.cancel() } }
    // La limite des 2 minutes atteinte : le message part tel quel.
    LaunchedEffect(recorder.elapsed >= VoiceRecorder.LIMIT) {
        if (recorder.isRecording && recorder.elapsed >= VoiceRecorder.LIMIT) recorder.finish()?.let { viewModel.send(listOf(it)) }
    }
    // « Répondre » ou « Modifier » choisi dans les actions d'un message : le clavier s'ouvre.
    LaunchedEffect(thread.replyTo?.id, thread.editing?.id) {
        if (thread.replyTo != null || thread.editing != null) runCatching { focus.requestFocus() }
    }
    Column(Modifier.padding(horizontal = DinizSpacing.md), verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm)) {
        thread.replyTo?.let { Banner(tr("Répondre à %1\$s", it.author?.displayName.orEmpty()), it.text, viewModel::cancelBanner) }
        if (thread.editing != null) Banner(tr("Modifier le message"), "", viewModel::cancelBanner)
        if (recorder.isRecording) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md),
                modifier = Modifier.fillMaxWidth().height(50.dp).background(colors.surface, RoundedCornerShape(25.dp)).padding(horizontal = DinizSpacing.sm),
            ) {
                IconButton(Icons.Outlined.Delete, tr("Annuler le message vocal"), onClick = recorder::cancel)
                Box(Modifier.size(10.dp).background(colors.live, CircleShape))
                BasicText(
                    voiceClock(recorder.elapsed.toDouble()), Modifier.weight(1f),
                    style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary, fontFamily = FontFamily.Monospace),
                )
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(34.dp).background(colors.textPrimary, CircleShape)
                        .clickable(role = Role.Button) { recorder.finish()?.let { viewModel.send(listOf(it)) } }
                        .semantics { contentDescription = tr("Envoyer le message vocal") },
                ) {
                    Image(rememberVectorPainter(Icons.Outlined.ArrowUpward), null, colorFilter = ColorFilter.tint(colors.onPrimary), modifier = Modifier.size(18.dp))
                }
            }
        } else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(42.dp).background(colors.surfaceRaised, CircleShape)
                    .clickable(role = Role.Button) { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }
                    .semantics { contentDescription = tr("Joindre des photos ou des vidéos") },
            ) {
                Image(rememberVectorPainter(Icons.Outlined.PhotoLibrary), null, colorFilter = ColorFilter.tint(colors.textPrimary), modifier = Modifier.size(20.dp))
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f).heightIn(min = 44.dp).background(colors.surface, RoundedCornerShape(22.dp))
                    .padding(start = DinizSpacing.lg, end = 6.dp, top = 6.dp, bottom = 6.dp),
            ) {
                // Ce qu'on tape part du côté où le texte commence (de la droite en arabe), le champ ne bouge pas.
                val style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary).paragraph()
                Box(Modifier.weight(1f)) {
                    if (thread.draft.isEmpty()) BasicText(tr("Message"), Modifier.fillMaxWidth(), style = style.copy(color = colors.textMuted))
                    BasicTextField(
                        thread.draft, viewModel::setDraft, textStyle = style, maxLines = 5, cursorBrush = SolidColor(colors.textPrimary),
                        modifier = Modifier.fillMaxWidth().focusRequester(focus)
                            .semantics { contentDescription = tr("Écrire à %1\$s", conversation.title) },
                    )
                }
                // Champ vide : le micro, pour un message vocal (comme l'iPhone) ; sinon l'envoi.
                if (thread.draft.isBlank() && thread.editing == null) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.size(32.dp)
                            .clickable(role = Role.Button) {
                                val granted = androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) ==
                                    android.content.pm.PackageManager.PERMISSION_GRANTED
                                if (granted) recorder.start() else askMic.launch(android.Manifest.permission.RECORD_AUDIO)
                            }
                            .semantics { contentDescription = tr("Enregistrer un message vocal") },
                    ) {
                        Image(rememberVectorPainter(Icons.Outlined.Mic), null, colorFilter = ColorFilter.tint(colors.textPrimary), modifier = Modifier.size(20.dp))
                    }
                } else {
                    val canSend = thread.draft.isNotBlank() && !thread.isSending
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.size(32.dp)
                            .background(if (canSend) colors.textPrimary else colors.border, CircleShape)
                            .clickable(enabled = canSend, role = Role.Button) { viewModel.send() }
                            .semantics { contentDescription = if (thread.editing == null) tr("Envoyer") else tr("Enregistrer la modification") },
                    ) {
                        Image(rememberVectorPainter(Icons.Outlined.ArrowUpward), null, colorFilter = ColorFilter.tint(colors.onPrimary), modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
        if (micDenied) {
            BasicText(
                tr("Autorise le micro dans Réglages pour enregistrer un message vocal."),
                style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary),
            )
        }
    }
}

@Composable
private fun Banner(title: String, text: String, onCancel: () -> Unit) {
    val colors = DinizTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DinizSpacing.sm), modifier = Modifier.padding(horizontal = DinizSpacing.sm)) {
        Box(Modifier.size(width = 3.dp, height = 32.dp).background(colors.textPrimary))
        Column(Modifier.weight(1f)) {
            BasicText(title, style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.Bold).copy(color = colors.textPrimary))
            if (text.isNotEmpty()) BasicText(text, maxLines = 1, overflow = TextOverflow.Ellipsis, style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary))
        }
        IconButton(Icons.Outlined.Close, tr("Annuler"), onClick = onCancel)
    }
}

/**
 * Appui long : réagir, répondre, transférer, copier ; mon message : modifier, supprimer sans trace ; un autre : signaler.
 * Dans un groupe, mon aura sur le message vient en tête.
 */
@Composable
private fun MessageActions(
    message: ChatMessage,
    conversation: ChatConversation?,
    viewModel: MessagesViewModel,
    onForward: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = DinizTheme.colors
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var reporting by remember { mutableStateOf(false) }
    var pickingEmoji by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf<String?>(null) }
    val canAct = conversation?.isRequest == false
    // Un menu : refermé après une minute dehors ; ouvert sur le signalement, après un quart d'heure.
    DinizBottomPanel(onDismiss = onDismiss, layer = if (reporting) DinizLayer.READING else DinizLayer.TRANSIENT) {
        if (pickingEmoji) {
            EmojiPanel { emoji ->
                viewModel.react(message, emoji)
                onDismiss()
            }
            return@DinizBottomPanel
        }
        if (reporting) {
            BasicText(tr("Pourquoi signaler ce message ?"), style = DinizTextStyles.ui(DinizFontSize.workTitle, FontWeight.SemiBold).copy(color = colors.textPrimary))
            Spacer(Modifier.height(DinizSpacing.md))
            val thanks = done
            if (thanks != null) {
                BasicText(thanks, style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textSecondary))
            } else {
                chatReportReasons.forEach { reason ->
                    PanelRow(reason.label, Icons.Outlined.Flag) {
                        scope.launch {
                            if (viewModel.report(message, reason)) done = tr("Merci : l'équipe a reçu ton signalement. La personne n'en sait rien.")
                        }
                    }
                }
            }
            return@DinizBottomPanel
        }
        // Dans un groupe : mon aura sur ce message (pas sur les miens, ni sur ceux de l'app).
        if (canAct && conversation.kind == ChatKind.GROUP && !message.isMine && message.kind != ChatMessageKind.SYSTEM) {
            Spacer(Modifier.height(DinizSpacing.sm))
            MessageAuraControl(message, viewModel)
        }
        if (canAct && message.kind != ChatMessageKind.SYSTEM) {
            // Six réactions rapides, puis « + » : tous les émojis. Ma réaction, si elle n'est pas parmi les six, passe
            // en tête (pour la retirer d'un geste).
            val mineOther = message.reactions.firstOrNull { it.mine && it.emoji !in emojis }?.emoji
            val quick = if (mineOther != null) listOf(mineOther) + emojis.take(5) else emojis
            Row(Modifier.fillMaxWidth().padding(vertical = DinizSpacing.md), verticalAlignment = Alignment.CenterVertically) {
                quick.forEach { emoji ->
                    val mine = message.reactions.any { it.emoji == emoji && it.mine }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            .background(if (mine) colors.surfaceRaised else Color.Transparent, CircleShape)
                            .clickable(role = Role.Button) {
                                viewModel.react(message, if (mine) null else emoji)
                                onDismiss()
                            }
                            .semantics { contentDescription = if (mine) tr("Retirer %1\$s", emoji) else tr("Réagir %1\$s", emoji) },
                    ) { BasicText(emoji, style = DinizTextStyles.ui(28.sp)) }
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).clickable(role = Role.Button) { pickingEmoji = true }
                        .semantics { contentDescription = tr("Tous les émojis") },
                ) {
                    Box(Modifier.size(40.dp).background(colors.surfaceRaised, CircleShape), contentAlignment = Alignment.Center) {
                        Image(rememberVectorPainter(Icons.Outlined.Add), null, colorFilter = ColorFilter.tint(colors.textPrimary), modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
        Column(Modifier.fillMaxWidth().background(colors.surface, RoundedCornerShape(12.dp)).padding(horizontal = DinizSpacing.lg)) {
            if (canAct && conversation.canWrite) PanelRow(tr("Répondre"), Icons.AutoMirrored.Outlined.Reply) { viewModel.reply(message); onDismiss() }
            if (canAct && message.kind != ChatMessageKind.SYSTEM) PanelRow(tr("Transférer"), Icons.AutoMirrored.Outlined.Forward) { onDismiss(); onForward() }
            if (message.text.isNotEmpty()) {
                PanelRow(tr("Copier"), Icons.Outlined.ContentCopy) {
                    scope.launch { clipboard.setClipEntry(ClipData.newPlainText("message", message.text).toClipEntry()) }
                    onDismiss()
                }
            }
            if (message.editable) PanelRow(tr("Modifier"), Icons.Outlined.Edit) { viewModel.startEditing(message); onDismiss() }
            if (message.isMine && message.deletable) {
                PanelRow(
                    tr("Supprimer pour tout le monde"), Icons.Outlined.Delete,
                    detail = if (conversation?.awaiting == true) tr("Sans trace · tant que la demande n'est pas acceptée")
                    else tr("Sans trace · %1\$s", ChatFormat.remaining(message.deleteUntil)),
                    destructive = true,
                ) { viewModel.delete(message); onDismiss() }
            }
            if (!message.isMine && message.author != null) PanelRow(tr("Signaler"), Icons.Outlined.Flag, destructive = true) { reporting = true }
        }
        Spacer(Modifier.height(DinizSpacing.lg))
        BasicText(
            if (message.isMine) tr("Pendant 72 h, ton message s'efface pour tout le monde, sans « message supprimé ». Dans une demande pas encore acceptée, tu peux l'effacer à tout moment.")
            else tr("Un signalement part à l'équipe, %1\$s n'en sait rien.", message.author?.displayName.orEmpty()),
            style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary),
        )
    }
}

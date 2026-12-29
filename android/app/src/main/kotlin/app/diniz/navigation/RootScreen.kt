package app.diniz.navigation

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.foundation.layout.height
import android.app.Activity
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import app.diniz.core.designsystem.component.LocalPageBarInset
import app.diniz.core.designsystem.i18n.DinizFixedLayout
import app.diniz.core.designsystem.saves.SavePanel
import androidx.compose.runtime.LaunchedEffect
import app.diniz.core.designsystem.saves.LocalSaves
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import app.diniz.feature.profile.ProfileViewModel
import app.diniz.core.designsystem.component.LocalOpenProfile
import app.diniz.core.designsystem.component.ProfileOpener
import app.diniz.core.designsystem.component.ProfileFace
import app.diniz.core.designsystem.component.LocalVideosSuspended
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Person
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.ui.text.style.TextAlign
import app.diniz.core.domain.tr
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.diniz.core.designsystem.component.AubeBrush
import app.diniz.core.designsystem.component.AuraSparkle
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.feature.battles.BattlesScreen
import app.diniz.feature.echo.EchoScreen
import app.diniz.feature.feed.FeedScreen
import app.diniz.feature.profile.CreatorProfileScreen
import app.diniz.feature.profile.ProfileScreen
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.AbsoluteAlignment
import app.diniz.core.designsystem.component.DinizReselectEffect
import app.diniz.core.designsystem.component.DinizResumeEffect
import app.diniz.core.designsystem.component.DinizTabName
import app.diniz.core.designsystem.component.DinizResumeLevel
import app.diniz.core.designsystem.component.LocalMessagesSettings
import app.diniz.core.designsystem.component.DinizGlyphs
import app.diniz.core.designsystem.component.DinizSystemBarsRequest
import app.diniz.core.designsystem.component.LocalSystemBarsRequest
import app.diniz.core.designsystem.component.LocalWorkShare
import app.diniz.core.designsystem.component.LocalResumeClock
import app.diniz.feature.messages.MessagesPage
import app.diniz.feature.messages.MessagesSettingsPage
import app.diniz.feature.messages.MessagesViewModel
import app.diniz.feature.messages.ShareWorkSheet
import kotlinx.coroutines.launch

@Composable
fun RootScreen(onSignedOut: () -> Unit) {
    var tab by rememberSaveable { mutableStateOf(RootTab.GENERAL) }
    // Comptes visités, d'où qu'on vienne : chaque page se pose sur l'onglet (la barre reste), Retour revient d'une page.
    var visits by rememberSaveable(stateSaver = VisitsSaver) { mutableStateOf(emptyList<Visit>()) }
    val me: ProfileViewModel = hiltViewModel()
    // La messagerie de l'app, sous l'onglet Messages : une seule, pour que sa pastille et « Partager » la retrouvent.
    val messages: MessagesViewModel = hiltViewModel()
    var rootWidth by remember { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()
    // Un quart d'heure dehors : les pages visitées se referment, et la messagerie revient à sa boîte (sauf si un
    // message écrit attend d'être envoyé) ; le lendemain, on repart du Général.
    DinizResumeEffect(DinizResumeLevel.READING) {
        visits = emptyList()
        if (!messages.hasUnsentMessage && messages.thread.value != null) messages.close()
    }
    DinizResumeEffect(DinizResumeLevel.FRESH) { tab = RootTab.GENERAL }
    // Messages touché à nouveau : la conversation ouverte se referme sur la boîte (sauf message en attente).
    DinizReselectEffect(DinizTabName.MESSAGES) { if (!messages.hasUnsentMessage && messages.thread.value != null) messages.close() }
    val clock = LocalResumeClock.current
    val saves = LocalSaves.current
    LaunchedEffect(Unit) { saves?.load() }
    val myHandle = me.state.collectAsStateWithLifecycle().value.account?.handle
    // Ce qui attend dans la messagerie (la pastille de son onglet), et la conversation ouverte s'il y en a une.
    val chatSummary = messages.inbox.collectAsStateWithLifecycle().value.summary
    val chatOpen = messages.thread.collectAsStateWithLifecycle().value != null
    // Son propre nom ouvre l'onglet Profil ; un autre ouvre sa page (Public ou Pro).
    val openProfile = ProfileOpener { handle, face ->
        val clean = handle.trim().removePrefix("@").lowercase()
        if (clean == myHandle) {
            visits = emptyList()
            tab = RootTab.PROFIL
        } else if (visits.lastOrNull()?.handle != clean) {
            visits = visits + Visit(clean, face)
        }
    }
    // Le fil Général et l'écho occupent tout l'écran, comme sur iOS : la vidéo passe sous la barre d'état et sous la
    // barre d'onglets, qui flotte par-dessus. Les autres onglets s'arrêtent au-dessus de la barre.
    // Un duel ou la saison des Battles : plein écran, sans barre d'onglets (comme l'iPhone).
    var battleFull by remember { mutableStateOf(false) }
    // L'arène des Battles à l'écran : bord à bord sur le noir, et tout l'écran en sombre (comme l'iPhone).
    var battleArena by remember { mutableStateOf(false) }
    val tabStates = rememberSaveableStateHolder()
    val duelFull = tab == RootTab.BATTLES && battleFull && visits.isEmpty()
    // Une conversation ouverte : plein écran, sans barre d'onglets (comme l'iPhone) ; elle pose elle-même ses marges.
    val chatFull = tab == RootTab.MESSAGES && chatOpen && visits.isEmpty()
    val barHidden = duelFull || chatFull
    val arena = tab == RootTab.BATTLES && battleArena && visits.isEmpty()
    val immersive = tab == RootTab.GENERAL || tab == RootTab.ECHO || barHidden || arena
    // Une œuvre est à l'écran (et non le chargement ou un fil vide) : les icônes du téléphone passent en clair.
    var feedOnMedia by remember { mutableStateOf(false) }
    // Le duel et la saison sont sombres : icônes claires aussi.
    val onMedia = (immersive && feedOnMedia && visits.isEmpty() && !chatFull) || duelFull || arena
    var barHeight by remember { mutableStateOf(0.dp) }
    val density = LocalDensity.current
    val view = LocalView.current
    val dark = DinizTheme.colors.background.luminance() < 0.5f
    // Le fond qu'impose une page de la messagerie (le thème d'une conversation), tant qu'elle est à l'écran.
    val barsRequest = remember { DinizSystemBarsRequest() }
    val forcedDark = barsRequest.dark?.takeIf { chatFull }
    // Sur une vidéo, les icônes du téléphone (heure, batterie, barre de gestes) passent en clair ; sur le fond d'un
    // thème de conversation, elles suivent ce fond.
    val lightIcons = forcedDark?.let { !it } ?: (!dark && !onMedia)
    SideEffect {
        (view.context as? Activity)?.window?.let { window ->
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = lightIcons
                isAppearanceLightNavigationBars = lightIcons
            }
        }
    }
  // « Partager » une œuvre, d'où qu'on l'ouvre (fil, pages visitées, messagerie) : « Envoyer à… » de la messagerie.
  CompositionLocalProvider(LocalWorkShare provides { work, onDone -> ShareWorkSheet(messages, work, onDone) }) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { rootWidth = it.width.toFloat() }
            .background(if (onMedia) Color.Black else DinizTheme.colors.background),
    ) {
        Box(
            modifier = Modifier.fillMaxSize().then(
                if (immersive) {
                    Modifier
                } else {
                    Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                        .padding(bottom = barHeight)
                },
            ),
        ) {
          CompositionLocalProvider(
              LocalVideosSuspended provides visits.isNotEmpty(),
              LocalOpenProfile provides openProfile,
              LocalMessagesSettings provides { onBack -> MessagesSettingsPage(messages, onBack) },
              LocalPageBarInset provides if (immersive) barHeight else 0.dp,
              // Une conversation à thème pose son fond sous la barre d'état.
              LocalSystemBarsRequest provides barsRequest,
          ) {
            // Chaque onglet garde son état (défilement, page) quand on en change, comme le TabView de l'iPhone.
            tabStates.SaveableStateProvider(tab) {
            when (tab) {
                RootTab.GENERAL -> FeedScreen(
                    onOpenCreator = { openProfile.open(it, ProfileFace.PUBLIC) },
                    onMediaChange = { feedOnMedia = it },
                )
                RootTab.ECHO -> EchoScreen()
                RootTab.BATTLES -> BattlesScreen(onFullScreen = { battleFull = it }, onArena = { battleArena = it })
                RootTab.MESSAGES -> MessagesPage(messages, onOpenProfile = { openProfile.open(it, ProfileFace.PUBLIC) })
                RootTab.PROFIL -> ProfileScreen(onSignedOut = onSignedOut)
            }
            }
          }
        }
        // Le compte visité : une page pleine sur l'onglet, qui glisse depuis la droite (dans toutes les langues : de droite à
        // gauche, rien ne bouge) et s'arrête au-dessus de la barre.
        AnimatedContent(
            targetState = visits,
            contentKey = { it.size to it.lastOrNull() },
            transitionSpec = {
                if (targetState.size >= initialState.size) {
                    slideInHorizontally { it } togetherWith fadeOut(tween(220))
                } else {
                    fadeIn(tween(220)) togetherWith slideOutHorizontally { it }
                }
            },
            label = "visite",
        ) { stack ->
            val visit = stack.lastOrNull() ?: return@AnimatedContent
            // Un glissé depuis le bord de départ fait suivre la page au doigt ; relâchée assez loin, elle se referme.
            val pull = remember { Animatable(0f) }
            Box(
                Modifier.fillMaxSize()
                    .graphicsLayer { translationX = pull.value }
                    .background(DinizTheme.colors.background)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .padding(bottom = barHeight),
            ) {
                CompositionLocalProvider(LocalOpenProfile provides openProfile) {
                    CreatorProfileScreen(visit.handle, visit.face, onBack = { visits = visits.dropLast(1) })
                }
                EdgeStrip(
                    alignment = AbsoluteAlignment.CenterLeft,
                    onDrag = { delta -> scope.launch { pull.snapTo((pull.value + delta).coerceIn(0f, rootWidth)) } },
                ) { velocity ->
                    if (pull.value > rootWidth / 3 || velocity > 1_500f) {
                        visits = visits.dropLast(1)
                    } else {
                        scope.launch { pull.animateTo(0f, tween(220)) }
                    }
                }
            }
        }
        // Sur l'arène, la barre d'onglets passe en sombre avec tout l'écran.
        if (!barHidden) DinizTheme(darkTheme = arena || dark) { DinizFixedLayout {
        TabBar(
            selected = tab,
            unreadChats = chatSummary.unread,
            chatRequests = chatSummary.requests,
            // Toucher l'onglet où l'on est déjà le ramène à son début : un seul geste pour « j'ai oublié ce que je faisais ».
            onSelect = {
                visits = emptyList()
                if (it == tab) clock?.reselect(it.resumeName) else tab = it
            },
            // Hauteur mesurée avec la marge du bas (gestes, clavier) : les autres onglets s'arrêtent juste au-dessus.
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .onSizeChanged { barHeight = with(density) { it.height.toDp() } }
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)),
        )
        } }
    }
  }
    // Panneau « Enregistrer », ouvert depuis le signet de n'importe quelle œuvre.
    saves?.panelWork?.let { work -> SavePanel(saves, work) { saves.closePanel() } }
}

/**
 * Une bande le long d'un bord, qui suit le doigt à l'horizontale. Android ne lui laisse que 200 dp au milieu de
 * l'écran (le reste du bord garde le geste « retour » du système).
 */
@Composable
private fun BoxScope.EdgeStrip(alignment: Alignment, onDrag: (Float) -> Unit, onRelease: (Float) -> Unit) {
    Box(
        Modifier
            .align(alignment)
            .width(28.dp)
            .height(200.dp)
            .systemGestureExclusion()
            .draggable(
                orientation = Orientation.Horizontal,
                state = rememberDraggableState(onDrag),
                onDragStopped = { velocity -> onRelease(velocity) },
            ),
    )
}

/** Un compte visité et la face sur laquelle il s'ouvre (Public ou Pro). */
private data class Visit(val handle: String, val face: ProfileFace)

/** La pile des comptes visités survit à la rotation : « FACE:identifiant ». */
private val VisitsSaver = listSaver<List<Visit>, String>(
    save = { visits -> visits.map { "${it.face.name}:${it.handle}" } },
    restore = { saved ->
        saved.map { entry ->
            val face = entry.substringBefore(':')
            Visit(entry.substringAfter(':'), ProfileFace.entries.firstOrNull { it.name == face } ?: ProfileFace.PUBLIC)
        }
    },
)

/**
 * [unreadChats], [chatRequests] : ce qui attend dans la messagerie. L'onglet Messages porte le nombre de conversations
 * non lues ; sans non-lu, un point s'il y a une demande (comme l'iPhone).
 */
@Composable
private fun TabBar(
    selected: RootTab,
    unreadChats: Int,
    chatRequests: Int,
    onSelect: (RootTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = DinizTheme.colors
    val shape = RoundedCornerShape(36.dp)
    Row(
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = DinizSpacing.xl, vertical = DinizSpacing.sm)
            .shadow(12.dp, shape, ambientColor = colors.textPrimary.copy(alpha = 0.12f), spotColor = colors.textPrimary.copy(alpha = 0.12f))
            .background(colors.surface, shape)
            .padding(DinizSpacing.xs),
    ) {
        RootTab.entries.forEach { item ->
            val isSelected = item == selected
            val tabModifier = Modifier.selectable(selected = isSelected, role = Role.Tab, onClick = { onSelect(item) })
            if (item == RootTab.BATTLES) {
                // Bulle aura : dégradé Aube, étoile blanche, sans libellé visible.
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = tabModifier
                        .size(48.dp)
                        .background(AubeBrush, CircleShape)
                        .semantics { contentDescription = item.title },
                ) {
                    AuraSparkle(size = 20.dp)
                }
            } else {
                val waiting = item == RootTab.MESSAGES && (unreadChats > 0 || chatRequests > 0)
                val label = if (item == RootTab.MESSAGES && unreadChats > 0) tr("Messages, %1\$d non lus", unreadChats) else item.title
                // Des icônes seules, sans texte dessous ; le nom reste lu par les lecteurs d'écran.
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = tabModifier
                        .weight(1f)
                        .height(48.dp)
                        .background(if (isSelected) colors.surfaceRaised else Color.Transparent, RoundedCornerShape(30.dp))
                        .semantics { contentDescription = label },
                ) {
                    // L'icône et, posée sur son coin haut-droit (dans toutes les langues : rien ne bouge), la pastille.
                    Box {
                        Image(
                            painter = rememberVectorPainter(item.icon),
                            contentDescription = null,
                            colorFilter = ColorFilter.tint(colors.textPrimary),
                            modifier = Modifier.size(26.dp),
                        )
                        if (waiting) {
                            ChatBadge(
                                unreadChats,
                                Modifier.align(AbsoluteAlignment.TopRight).absoluteOffset(x = if (unreadChats > 0) 10.dp else 3.dp, y = (-5).dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** La pastille de l'onglet Messages, aux couleurs de l'aura : le nombre de non-lus (« 99+ ») ; à zéro, un point. */
@Composable
private fun ChatBadge(unread: Int, modifier: Modifier = Modifier) {
    val colors = DinizTheme.colors
    if (unread <= 0) {
        Box(modifier.size(9.dp).background(colors.aura, CircleShape))
        return
    }
    BasicText(
        if (unread > 99) "99+" else "$unread",
        style = DinizTextStyles.ui(DinizFontSize.label, FontWeight.Bold).copy(color = colors.onAura, textAlign = TextAlign.Center),
        modifier = modifier
            .background(colors.aura, CircleShape)
            .defaultMinSize(minWidth = 18.dp, minHeight = 18.dp)
            .padding(horizontal = 5.dp)
            .wrapContentHeight(Alignment.CenterVertically),
    )
}

/** Icônes en trait, jamais pleines ; Battles reste la bulle aura. */
private val RootTab.icon: ImageVector
    get() = when (this) {
        RootTab.GENERAL -> Icons.Outlined.Home
        RootTab.ECHO -> DinizGlyphs.Infinite
        RootTab.BATTLES -> Icons.Filled.AutoAwesome
        RootTab.MESSAGES -> Icons.Outlined.ChatBubbleOutline
        RootTab.PROFIL -> Icons.Outlined.Person
    }

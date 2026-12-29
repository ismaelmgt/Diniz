package app.diniz.feature.profile

import app.diniz.core.designsystem.i18n.spacedFor
import app.diniz.core.designsystem.component.DinizChoice
import app.diniz.core.designsystem.component.DinizChoicePanel
import app.diniz.core.designsystem.component.DinizConfirmLine
import app.diniz.core.designsystem.component.DinizConfirmPanel
import androidx.compose.material.icons.outlined.BackHand
import androidx.compose.material.icons.outlined.Flag
import app.diniz.core.designsystem.echo.EchoProfileSection
import app.diniz.core.domain.tr
import app.diniz.core.designsystem.component.DinizAuraScale
import app.diniz.core.designsystem.component.DinizAuraPanel
import app.diniz.core.designsystem.component.DinizAuraLine
import app.diniz.core.designsystem.component.DinizAuraRing
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import app.diniz.core.designsystem.component.DinizAvatar
import app.diniz.core.designsystem.component.DinizProfileLinks
import androidx.compose.ui.text.style.TextOverflow

import androidx.compose.runtime.saveable.rememberSaveable
import app.diniz.core.designsystem.component.DinizTabs
import app.diniz.core.designsystem.component.ProfileFace
import app.diniz.core.domain.ReportKind
import app.diniz.core.designsystem.component.DinizPrimaryButton
import app.diniz.core.designsystem.component.DinizBottomPanel
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.material.icons.filled.MoreHoriz
import app.diniz.core.domain.Work
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.text.style.TextAlign
import app.diniz.core.designsystem.theme.paragraph
import app.diniz.core.designsystem.theme.DinizRadius
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.diniz.core.designsystem.component.DinizLoadFailure
import app.diniz.core.designsystem.component.DinizLoading
import app.diniz.core.designsystem.component.WorkGrid
import app.diniz.core.designsystem.component.WorkViewer
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.AuraGiftSession
import app.diniz.core.domain.LoadState

/** Profil public d'un créateur : nom, aura par domaine, puis son atelier. */
@Composable
fun CreatorProfileScreen(
    handle: String,
    initialFace: ProfileFace = ProfileFace.PUBLIC,
    /** Page posée sur l'onglet : une flèche et le geste Retour la referment. */
    onBack: (() -> Unit)? = null,
    viewModel: CreatorProfileViewModel = hiltViewModel(key = "creator:$handle"),
) {
    var face by rememberSaveable(handle) { mutableStateOf(initialFace) }
    var isBlockConfirming by remember { mutableStateOf(false) }
    var isMoreOpen by remember { mutableStateOf(false) }
    var isReporting by remember { mutableStateOf(false) }
    var showsAura by remember { mutableStateOf(false) }
    val support: SupportViewModel = hiltViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val colors = DinizTheme.colors
    LaunchedEffect(handle) { viewModel.onIntent(CreatorProfileIntent.Load(handle)) }
    if (onBack != null) BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().background(colors.background)) {
    if (onBack != null) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(start = DinizSpacing.sm).size(48.dp)
                .clickable(role = Role.Button, onClick = onBack)
                .semantics { contentDescription = tr("Retour") },
        ) {
            Image(
                rememberVectorPainter(Icons.AutoMirrored.Filled.ArrowBack), null,
                colorFilter = ColorFilter.tint(colors.textPrimary), modifier = Modifier.size(24.dp),
            )
        }
    }
    Column(
        verticalArrangement = Arrangement.spacedBy(DinizSpacing.xl),
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(top = if (onBack != null) DinizSpacing.sm else DinizSpacing.xxl, bottom = DinizSpacing.xxl),
    ) {
        val profile = state.profile
        when {
            profile != null -> {
                // Sa photo à côté de son nom, sa présentation, ses liens, puis Suivre.
                Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.md), modifier = Modifier.padding(horizontal = DinizSpacing.xl)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md + 2.dp)) {
                        // L'anneau d'aura : douze crans autour de la photo ; son direct ou sa story en cours l'entoure et
                        // s'ouvre d'un toucher, sinon la photo s'ouvre en grand (le détail de l'aura est sur la ligne d'aura).
                        app.diniz.core.designsystem.genese.DinizProfileAvatar(
                            profile.handle, profile.avatarUrl, profile.displayName, 72.dp, DinizAuraScale.best(profile.auras)?.palier ?: 0,
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.xs)) {
                            BasicText(
                                profile.displayName,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                style = DinizTextStyles.ui(30.sp, FontWeight.Bold).copy(color = colors.textPrimary, letterSpacing = (-0.8).sp).spacedFor(profile.displayName),
                                modifier = Modifier.semantics { heading() },
                            )
                            BasicText(
                                if (profile.pronouns.isEmpty()) "@${profile.handle}" else "@${profile.handle} · ${profile.pronouns}",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary),
                            )
                            if (!profile.isBlocked) {
                                DinizAuraLine(profile.auras, Modifier.clickable(role = Role.Button, onClickLabel = tr("Voir son aura")) { showsAura = true })
                            }
                        }
                    }
                    if (profile.bio.isNotEmpty()) {
                        BasicText(profile.bio, Modifier.fillMaxWidth(), style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary).paragraph())
                    }
                    DinizProfileLinks(profile.links)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (!profile.isMe) {
                            if (profile.isBlocked) {
                                OutlinedPill(tr("Débloquer")) { viewModel.onIntent(CreatorProfileIntent.Unblock) }
                            } else {
                                ProfileFollowButton(profile.isFollowing, profile.isRequested) { viewModel.onIntent(CreatorProfileIntent.ToggleFollow) }
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.size(width = 44.dp, height = 32.dp)
                                        .clickable(role = Role.Button) { isMoreOpen = true }
                                        .semantics { contentDescription = tr("Plus d'options") },
                                ) {
                                    Image(
                                        rememberVectorPainter(Icons.Filled.MoreHoriz), null,
                                        colorFilter = ColorFilter.tint(colors.textPrimary), modifier = Modifier.size(22.dp),
                                    )
                                }
                            }
                        }
                    }
                }
                // Les mêmes faces que son propre profil : Public (œuvres, aura) et Infinite (ses fils).
                val withTabs = !profile.isMe && !profile.isBlocked
                if (withTabs) {
                    DinizTabs(listOf(ProfileFace.PUBLIC, ProfileFace.ECHOES), face, {
                        when (it) {
                            ProfileFace.PUBLIC -> tr("Public")
                            ProfileFace.ECHOES -> tr("Infinite")
                        }
                    }, inset = DinizSpacing.xl) { face = it }
                }
                if (withTabs && face == ProfileFace.ECHOES) {
                    if (profile.isLocked) {
                        LockedShowcase(profile.isRequested)
                    } else {
                        EchoProfileSection(profile.handle, isMine = false, modifier = Modifier.padding(horizontal = DinizSpacing.xl), pinned = profile.pinnedThreads)
                    }
                } else {
                    if (profile.isBlocked) {
                        BlockedShowcase()
                    } else if (profile.isLocked) {
                        LockedShowcase(profile.isRequested)
                    } else {
                        CreatorShowcaseContent(state, viewModel::onIntent)
                    }
                }
            }
            state.loadState == LoadState.FAILED ->
                DinizLoadFailure(tr("Impossible de charger ce profil"), onRetry = { viewModel.onIntent(CreatorProfileIntent.Load(handle)) })
            else -> DinizLoading()
        }
    }
    }
    if (isMoreOpen) {
        DinizChoicePanel(
            title = state.profile?.displayName.orEmpty().ifEmpty { "@$handle" },
            choices = listOf(
                DinizChoice(tr("Signaler"), Icons.Outlined.Flag) { isReporting = true },
                DinizChoice(tr("Bloquer"), Icons.Outlined.BackHand, destructive = true) { isBlockConfirming = true },
            ),
            onDismiss = { isMoreOpen = false },
        )
    }
    if (isReporting) {
        val profile = state.profile
        ReportPanel(
            ReportKind.ACCOUNT, handle, tr("Compte de %1\$s (@%2\$s)", profile?.displayName.orEmpty(), handle), support,
        ) { isReporting = false }
    }
    if (isBlockConfirming) {
        val name = state.profile?.displayName.orEmpty()
        DinizConfirmPanel(
            title = tr("Bloquer %1\$s ?", name),
            lines = listOf(
                DinizConfirmLine(
                    Icons.Outlined.BackHand,
                    tr("Vous ne vous verrez plus : ni œuvres, ni aura, ni défis. Vos abonnements sont retirés. Tu pourras débloquer dans Paramètres."),
                ),
            ),
            action = tr("Bloquer"),
            destructive = true,
            onConfirm = { viewModel.onIntent(CreatorProfileIntent.Block) },
            onDismiss = { isBlockConfirming = false },
        )
    }
    state.profile?.takeIf { showsAura }?.let { profile ->
        DinizAuraPanel(profile.displayName, profile.avatarUrl, profile.auras, isMine = profile.isMe) { showsAura = false }
    }
    CreatorViewer(state, viewModel.gifts, viewModel::onIntent)
}

/** L'atelier de mon compte, sous mon profil. Pas de palmarès : il ne compte pas (comme l'iPhone). */
@Composable
internal fun CreatorShowcase(
    handle: String,
    reloadKey: Int,
    onStats: ((String) -> Unit)? = null,
    /** Épingler ou désépingler une œuvre (appui long), dans mon propre atelier. */
    onPin: ((String) -> Unit)? = null,
    viewModel: CreatorProfileViewModel = hiltViewModel(key = "showcase:$handle"),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Une suite publiée : l'œuvre continuée montre aussitôt son Infinite au lieu de « Continuer ».
    val replies = app.diniz.core.designsystem.echo.LocalEcho.current?.replies
    LaunchedEffect(handle, reloadKey, replies) { viewModel.onIntent(CreatorProfileIntent.Load(handle)) }
    CreatorShowcaseContent(state, viewModel::onIntent, onStats, onPin)
    CreatorViewer(state, viewModel.gifts, viewModel::onIntent)
}

@Composable
private fun CreatorShowcaseContent(
    state: CreatorProfileState,
    onIntent: (CreatorProfileIntent) -> Unit,
    onStats: ((String) -> Unit)? = null,
    onPin: ((String) -> Unit)? = null,
) {
    val colors = DinizTheme.colors
    val profile = state.profile ?: return
    Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.xl)) {
        Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm)) {
            Label(tr("Atelier"), Modifier.padding(horizontal = DinizSpacing.xl))
            if (profile.works.isEmpty()) {
                BasicText(
                    tr("Aucune œuvre publiée pour l'instant."),
                    style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textMuted),
                    modifier = Modifier.padding(horizontal = DinizSpacing.xl),
                )
            } else {
                WorkGrid(
                    profile.works,
                    onOpen = { onIntent(CreatorProfileIntent.View(it.id)) },
                    onStats = onStats?.let { open -> { w: Work -> open(w.id) } },
                    pinned = profile.pinned,
                    onPin = onPin?.let { pin -> { w: Work -> pin(w.id) } },
                )
            }
        }
    }
}

@Composable
private fun CreatorViewer(state: CreatorProfileState, gifts: AuraGiftSession, onIntent: (CreatorProfileIntent) -> Unit) {
    if (state.viewerWorkId == null) return
    val giftState by gifts.state.collectAsStateWithLifecycle()
    WorkViewer(
        works = state.profile?.works.orEmpty(),
        startId = state.viewerWorkId,
        gifts = giftState,
        onGive = { work, points -> gifts.stage(work, points, state.watched[work.id] ?: 0.0) },
        onUndo = gifts::undo,
        onProgress = { id, ratio -> onIntent(CreatorProfileIntent.Progress(id, ratio)) },
        onClose = { onIntent(CreatorProfileIntent.CloseViewer) },
        onShow = { onIntent(CreatorProfileIntent.Shown(it)) },
        why = tr("Atelier du créateur : ses œuvres, de la plus récente à la plus ancienne."),
        onFull = gifts::remindFull,
        onRefreshMine = gifts::refresh,
        // Depuis mon profil seulement : la carte « Continuer » sur mes œuvres qui n'ont pas encore de fil.
        continuesMine = true,
    )
}

@Composable
private fun Label(title: String, modifier: Modifier = Modifier) {
    BasicText(
        title.uppercase(),
        style = DinizTextStyles.label.copy(color = DinizTheme.colors.textSecondary),
        modifier = modifier.semantics { heading() },
    )
}

/** Bouton « Suivre » / « Suivi » du profil (fond clair) : plein pour suivre, contour pour se désabonner. */
@Composable
internal fun ProfileFollowButton(isFollowing: Boolean, isRequested: Boolean, onClick: () -> Unit) {
    val colors = DinizTheme.colors
    val outlined = isFollowing || isRequested
    val shape = CircleShape
    val base = Modifier
        .height(32.dp)
        .clickable(
            role = Role.Button,
            onClickLabel = if (isFollowing) tr("Se désabonner") else if (isRequested) tr("Retirer la demande") else tr("S'abonner"),
            onClick = onClick,
        )
        .defaultMinSize(minWidth = 72.dp)
    Box(
        contentAlignment = Alignment.Center,
        modifier = if (outlined) {
            base.border(androidx.compose.foundation.BorderStroke(1.dp, colors.border), shape)
        } else {
            base.background(colors.textPrimary, shape)
        }.padding(horizontal = DinizSpacing.lg),
    ) {
        BasicText(
            if (isFollowing) tr("Suivi") else if (isRequested) tr("Demandé") else tr("Suivre"),
            style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold)
                .copy(color = if (outlined) colors.textPrimary else colors.onPrimary),
        )
    }
}

/** Vitrine d'un profil privé, vue par quelqu'un qui n'est pas abonné accepté. */
@Composable
private fun LockedShowcase(isRequested: Boolean) {
    val colors = DinizTheme.colors
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm),
        modifier = Modifier
            .padding(horizontal = DinizSpacing.xl)
            .fillMaxWidth()
            .border(androidx.compose.foundation.BorderStroke(1.dp, colors.border), RoundedCornerShape(DinizRadius.md))
            .padding(vertical = DinizSpacing.xxl, horizontal = DinizSpacing.lg),
    ) {
        Image(
            rememberVectorPainter(Icons.Outlined.Lock), contentDescription = null,
            colorFilter = ColorFilter.tint(colors.textPrimary), modifier = Modifier.size(28.dp),
        )
        BasicText(tr("Ce profil est privé"), style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = colors.textPrimary))
        BasicText(
            if (isRequested) {
                tr("Ta demande est envoyée. Son atelier et son palmarès s'ouvriront quand elle sera acceptée.")
            } else {
                tr("Ses œuvres passent dans le fil. Abonne-toi pour voir son atelier et son palmarès.")
            },
            style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary, textAlign = TextAlign.Center),
        )
    }
}


@Composable
private fun OutlinedPill(title: String, onClick: () -> Unit) {
    val colors = DinizTheme.colors
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.height(32.dp).border(androidx.compose.foundation.BorderStroke(1.dp, colors.border), CircleShape)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = DinizSpacing.lg),
    ) {
        BasicText(title, style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = colors.textPrimary))
    }
}

/** Vitrine d'un compte que j'ai bloqué. */
@Composable
private fun BlockedShowcase() {
    val colors = DinizTheme.colors
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm),
        modifier = Modifier
            .padding(horizontal = DinizSpacing.xl)
            .fillMaxWidth()
            .border(androidx.compose.foundation.BorderStroke(1.dp, colors.border), RoundedCornerShape(DinizRadius.md))
            .padding(vertical = DinizSpacing.xxl, horizontal = DinizSpacing.lg),
    ) {
        Image(
            rememberVectorPainter(Icons.Outlined.BackHand), contentDescription = null,
            colorFilter = ColorFilter.tint(colors.textPrimary), modifier = Modifier.size(26.dp),
        )
        BasicText(tr("Tu as bloqué ce compte"), style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = colors.textPrimary))
        BasicText(
            tr("Ses œuvres n'apparaissent plus dans ton fil, et il ne voit plus les tiennes."),
            style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary, textAlign = TextAlign.Center),
        )
    }
}

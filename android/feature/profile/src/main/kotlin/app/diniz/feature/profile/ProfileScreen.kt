package app.diniz.feature.profile

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import app.diniz.core.designsystem.i18n.spacedFor
import app.diniz.core.designsystem.component.DinizLayer
import app.diniz.core.designsystem.component.DinizLayerEffect
import app.diniz.core.designsystem.component.DinizTabStartEffect
import app.diniz.core.designsystem.component.DinizTabName
import app.diniz.core.designsystem.echo.EchoProfileSection
import app.diniz.core.designsystem.i18n.DinizFixedLayout
import app.diniz.core.designsystem.i18n.appendCount
import app.diniz.core.domain.trPlural
import app.diniz.core.domain.tr
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.diniz.core.designsystem.component.AuraSparkle
import app.diniz.core.designsystem.component.DinizAuraLine
import app.diniz.core.designsystem.component.DinizAuraPanel
import app.diniz.core.designsystem.component.DinizAuraRing
import app.diniz.core.designsystem.component.DinizAuraScale
import app.diniz.core.designsystem.component.DinizAvatar
import app.diniz.core.designsystem.component.DinizBottomPanel
import app.diniz.core.designsystem.component.DinizChip
import app.diniz.core.designsystem.component.DinizIconTab
import app.diniz.core.designsystem.component.DinizLoading
import app.diniz.core.designsystem.component.DinizPrimaryButton
import app.diniz.core.designsystem.component.DinizProfileLinks
import app.diniz.core.designsystem.component.DinizScreenHeader
import app.diniz.core.designsystem.component.DinizTabs
import app.diniz.core.designsystem.component.DinizTextField
import app.diniz.core.designsystem.component.LocalOpenProfile
import app.diniz.core.designsystem.component.PASSWORD_MIN
import app.diniz.core.designsystem.component.PasswordStrength
import app.diniz.core.designsystem.component.ProfileFace
import app.diniz.core.designsystem.component.WorkSubmissionForm
import app.diniz.core.designsystem.saves.LocalSaves
import app.diniz.core.designsystem.saves.SavedTab
import app.diniz.core.designsystem.theme.paragraph
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizPreferences
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.Account
import app.diniz.core.domain.ArtDomain
import app.diniz.core.domain.DomainAura
import app.diniz.core.domain.FollowRequest
import app.diniz.core.domain.LoadState
import app.diniz.core.domain.ProfilePinTab
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun ProfileScreen(
    onSignedOut: () -> Unit,
    viewModel: ProfileViewModel = hiltViewModel(),
    notifications: NotificationsViewModel = hiltViewModel(),
    stats: StatsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Mes abonnés : visibles par moi seul, sur mon propre profil.
    val followers = stats.state.collectAsStateWithLifecycle().value.stats?.followersCount
    LaunchedEffect(Unit) { if (stats.state.value.stats == null) stats.load() }
    val activity by notifications.state.collectAsStateWithLifecycle()
    var isActivityOpen by rememberSaveable { mutableStateOf(false) }
    var isEditingProfile by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.account?.id) { if (state.account != null) notifications.refreshStatus() }
    LaunchedEffect(state.isSignedOut) { if (state.isSignedOut) onSignedOut() }
    val colors = DinizTheme.colors
    LaunchedEffect(Unit) { viewModel.onIntent(ProfileIntent.Load) }
    // Un quart d'heure dehors (rattrapé si l'onglet était caché), ou Profil touché à nouveau : le profil, à son début.
    DinizTabStartEffect(DinizTabName.PROFIL) {
        isActivityOpen = false
        if (state.statsWorkId != null) viewModel.onIntent(ProfileIntent.DismissWorkStats)
        if (state.isSettingsVisible) viewModel.onIntent(ProfileIntent.DismissSettings)
    }
    Box(modifier = Modifier.fillMaxSize().background(colors.background)) {
        Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.lg)) {
          Column {
            if (state.account != null) {
                // Créer : un « + » en haut à gauche, comme sur Instagram ; notifications et réglages à droite. Dans
                // toutes les langues : ces icônes gardent leur place.
                DinizFixedLayout {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(DinizSpacing.xs),
                    modifier = Modifier.fillMaxWidth().padding(start = DinizSpacing.lg, end = DinizSpacing.lg, top = DinizSpacing.sm),
                ) {
                    // Créer : une publication, une story (ou un direct), choisies dans « Créer ».
                    CreateFlow(onPublication = { viewModel.onIntent(ProfileIntent.OpenPublishForm) }) { open -> CreateButton(onClick = open) }
                    Spacer(Modifier.weight(1f))
                    ActivityBell(activity.hasUnread) { isActivityOpen = true }
                    SettingsButton(onClick = { viewModel.onIntent(ProfileIntent.OpenSettings) })
                }
                }
            }
            if (state.account == null) DinizScreenHeader(title = tr("Profil"))
          }
            val account = state.account
            when {
                account != null -> SignedIn(
                    account, state.auras, state.publishedCount,
                    followRequests = state.followRequests,
                    onOpenRequests = { viewModel.onIntent(ProfileIntent.OpenRequests) },
                    onOpenWorkStats = { viewModel.onIntent(ProfileIntent.OpenWorkStats(it)) },
                    followers = state.followers?.size ?: followers,
                    onOpenFollowers = { viewModel.onIntent(ProfileIntent.OpenFollowers) },
                    following = state.following.count { it.isFollowing || it.isRequested },
                    onOpenFollowing = { viewModel.onIntent(ProfileIntent.OpenFollowing) },
                    onEditProfile = { viewModel.clearProfileMessage(); isEditingProfile = true },
                    onPin = viewModel::togglePin,
                    onTabPin = viewModel::togglePin,
                    pinMessage = state.pinMessage,
                )
                else -> DinizLoading()
            }
        }
        val publications = app.diniz.core.designsystem.studio.LocalPublications.current
        if (state.isPublishFormVisible && publications != null) {
            // La création repensée : brouillons gardés sur le serveur, envoi en fond, retouches en réglages.
            androidx.compose.ui.window.Dialog(
                onDismissRequest = { viewModel.onIntent(ProfileIntent.DismissPublishForm) },
                properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
            ) {
                app.diniz.core.designsystem.studio.PublicationStudio(publications, state.openDomains) {
                    viewModel.onIntent(ProfileIntent.DismissPublishForm)
                }
            }
        } else if (state.isPublishFormVisible) {
            WorkSubmissionForm(
                heading = tr("Publier une œuvre"),
                domains = state.openDomains,
                actionTitle = tr("Publier"),
                isSending = state.isSending,
                message = state.message,
                onSubmit = { _, _, _ -> },
                onPublish = { domain, title, media, credits ->
                    viewModel.onIntent(ProfileIntent.Publish(domain, title, media, credits))
                },
                onDismiss = { viewModel.onIntent(ProfileIntent.DismissPublishForm) },
                maxMedia = 10,
            )
        }
        val account = state.account
        if (isEditingProfile && account != null) {
            ProfileEditorPanel(
                account = account,
                isSaving = state.isSavingProfile,
                message = state.profileMessage,
                onSave = { draft -> viewModel.saveProfile(draft) { isEditingProfile = false } },
                onDismiss = { isEditingProfile = false },
            )
        }
        if (isActivityOpen) {
            // Comme sur l'iPhone : l'activité se referme après une minute dehors.
            DinizLayerEffect(DinizLayer.TRANSIENT) {
                isActivityOpen = false
                notifications.refreshStatus()
            }
            ActivityFlow(onClose = { isActivityOpen = false; notifications.refreshStatus() }, viewModel = notifications)
        }
        state.statsWorkId?.let { id ->
            // Comme sur l'iPhone : les statistiques se referment après une minute dehors.
            DinizLayerEffect(DinizLayer.TRANSIENT) { viewModel.onIntent(ProfileIntent.DismissWorkStats) }
            StatsFlow(onClose = { viewModel.onIntent(ProfileIntent.DismissWorkStats) }, startWorkId = id)
        }
        if (state.isFollowingVisible) {
            val openProfile = LocalOpenProfile.current
            FollowingPanel(
                following = state.following,
                onToggle = { viewModel.onIntent(ProfileIntent.ToggleFollowing(it)) },
                onOpen = { handle ->
                    viewModel.onIntent(ProfileIntent.DismissFollowing)
                    openProfile.open(handle, ProfileFace.PUBLIC)
                },
                onDismiss = { viewModel.onIntent(ProfileIntent.DismissFollowing) },
            )
        }
        if (state.isFollowersVisible) {
            val openProfile = LocalOpenProfile.current
            FollowersPanel(
                followers = state.followers,
                onRemove = { viewModel.onIntent(ProfileIntent.RemoveFollower(it)) },
                onOpen = { handle ->
                    viewModel.onIntent(ProfileIntent.DismissFollowers)
                    openProfile.open(handle, ProfileFace.PUBLIC)
                },
                onDismiss = { viewModel.onIntent(ProfileIntent.DismissFollowers) },
            )
        }
        if (state.isRequestsVisible) {
            FollowRequestsPanel(
                requests = state.followRequests,
                onAnswer = { handle, accept -> viewModel.onIntent(ProfileIntent.AnswerRequest(handle, accept)) },
                onDismiss = { viewModel.onIntent(ProfileIntent.DismissRequests) },
            )
        }
        if (state.isSettingsVisible && account != null) {
            // Les Paramètres : une page, refermée après un quart d'heure dehors.
            DinizLayerEffect(DinizLayer.READING) { viewModel.onIntent(ProfileIntent.DismissSettings) }
            SettingsScreen(
                account = account,
                privacyMessage = state.privacyMessage,
                onSetPrivate = { viewModel.onIntent(ProfileIntent.SetPrivate(it)) },
                blocked = state.blocked,
                onLoadBlocked = { viewModel.onIntent(ProfileIntent.LoadBlocked) },
                onUnblock = { viewModel.onIntent(ProfileIntent.Unblock(it)) },
                muted = state.muted,
                onLoadMuted = { viewModel.onIntent(ProfileIntent.LoadMuted) },
                onUnmute = { viewModel.onIntent(ProfileIntent.Unmute(it)) },
                onSetChallengePolicy = { viewModel.onIntent(ProfileIntent.SetChallengePolicy(it)) },
                onChangePassword = { viewModel.onIntent(ProfileIntent.OpenPasswordForm) },
                onLogOut = { viewModel.onIntent(ProfileIntent.LogOut) },
                onDismiss = { viewModel.onIntent(ProfileIntent.DismissSettings) },
                onImported = { viewModel.onIntent(ProfileIntent.Imported) },
                notifications = notifications,
            )
        }
        if (state.isPasswordFormVisible && account != null) {
            PasswordForm(
                hasPassword = account.hasPassword,
                isSending = state.isSending,
                message = state.message,
                onSubmit = { current, new -> viewModel.onIntent(ProfileIntent.ChangePassword(current, new)) },
                onDismiss = { viewModel.onIntent(ProfileIntent.DismissPasswordForm) },
            )
        }
    }
}


@Composable
private fun SignedIn(
    account: Account,
    auras: List<DomainAura>,
    publishedCount: Int,
    followRequests: List<FollowRequest>,
    onOpenRequests: () -> Unit,
    onOpenWorkStats: (String) -> Unit,
    followers: Int?,
    following: Int,
    onOpenFollowing: () -> Unit,
    onOpenFollowers: () -> Unit,
    onEditProfile: () -> Unit,
    onPin: (String) -> Unit,
    onTabPin: (String, ProfilePinTab) -> Unit,
    pinMessage: String?,
) {
    val colors = DinizTheme.colors
    // Onglet affiché : Public, Infinite, Mentions, ou mes Enregistrés (visibles par moi seul).
    var face by rememberSaveable { mutableStateOf(OwnFace.PUBLIC) }
    var showsAura by remember { mutableStateOf(false) }
    if (showsAura) DinizAuraPanel(account.displayName, account.avatarUrl, auras, isMine = true) { showsAura = false }
    Column(
        verticalArrangement = Arrangement.spacedBy(DinizSpacing.xl),
        modifier = Modifier.verticalScroll(rememberScrollState()),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(DinizSpacing.xl),
            modifier = Modifier.padding(horizontal = DinizSpacing.xl),
        ) {
            ProfileHeader(account, followers, following, onOpenFollowing, onOpenFollowers, auras, onEditProfile, onShowAura = { showsAura = true })
            // Public et Infinite (mes fils) en mots ; mes Enregistrés (visibles par moi seul) : le signet, tout à droite.
            // Mes Mentions (moi seul) : un point quand il y a du nouveau.
            val publications = app.diniz.core.designsystem.studio.LocalPublications.current
            var unseen by remember { mutableStateOf(0) }
            if (publications != null) LaunchedEffect(account.handle) { unseen = runCatching { publications.repository.mentions().unseen }.getOrDefault(0) }
            val faces = listOf(OwnFace.PUBLIC, OwnFace.ECHOES) + (if (publications != null) listOf(OwnFace.MENTIONS) else emptyList())
            val savedTab = if (LocalSaves.current != null) {
                DinizIconTab(OwnFace.SAVED, Icons.Outlined.BookmarkBorder, Icons.Filled.Bookmark, OwnFace.SAVED.label)
            } else {
                null
            }
            DinizTabs(faces, face, { if (it == OwnFace.MENTIONS && unseen > 0) tr("Mentions •") else it.label }, iconTab = savedTab) { face = it }
            if (face == OwnFace.MENTIONS && publications != null) {
                MentionsSection(publications) { unseen = 0 }
                return@Column
            }
            // Infinite : un appui long épingle en tête de l'onglet (3 au plus).
            if (face == OwnFace.ECHOES) {
                pinMessage?.let { BasicText(it, style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.auraText)) }
            }
            if (face == OwnFace.SAVED) {
                SavedTab()
                return@Column
            }
            if (face == OwnFace.ECHOES) {
                EchoProfileSection(account.handle, isMine = true, pinned = account.pinnedThreads) { onTabPin(it, ProfilePinTab.INFINITE) }
                return@Column
            }
            if (followRequests.isNotEmpty()) FollowRequestsBanner(followRequests, onOpenRequests)
            // Sans aura : comment allumer le premier cran (visible par moi seul).
            if (auras.isEmpty() && !DinizPreferences.auraHintDismissed) AuraHint { DinizPreferences.updateAuraHintDismissed(true) }
        }
        if (face == OwnFace.PUBLIC) CreatorShowcase(account.handle, reloadKey = publishedCount, onPin = onPin)
    }
}

/** Ma photo à côté de mon nom (ma story, ou la photo en grand ; un appui long modifie le profil), ma présentation, mes liens. */
@Composable
private fun ProfileHeader(
    account: Account,
    followers: Int?,
    following: Int,
    onOpenFollowing: () -> Unit,
    onOpenFollowers: () -> Unit,
    auras: List<DomainAura>,
    onEditProfile: () -> Unit,
    onShowAura: () -> Unit,
) {
    val colors = DinizTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.md)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md + 2.dp)) {
            // L'anneau d'aura : douze crans autour de la photo, un par palier ; ma story en cours l'entoure. Un toucher
            // l'ouvre (sinon la photo en grand), un appui long modifie le profil.
            app.diniz.core.designsystem.genese.DinizProfileAvatar(
                account.handle, account.avatarUrl, account.displayName, 72.dp, DinizAuraScale.best(auras)?.palier ?: 0,
                onLongPress = onEditProfile,
            )
            Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.xs)) {
                BasicText(
                    account.displayName,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    // Comme l'iPhone : un nom long réduit sa police (jusqu'à 0,7) avant d'être coupé.
                    autoSize = TextAutoSize.StepBased(minFontSize = 21.sp, maxFontSize = 30.sp),
                    style = DinizTextStyles.ui(30.sp, FontWeight.Bold).copy(color = colors.textPrimary, letterSpacing = (-0.8).sp).spacedFor(account.displayName),
                    modifier = Modifier.semantics { heading() },
                )
                HandleLine(account, followers, following, onOpenFollowing, onOpenFollowers)
                DinizAuraLine(auras, Modifier.clickable(role = Role.Button, onClickLabel = tr("Voir mon aura"), onClick = onShowAura))
            }
        }
        if (account.bio.isNotEmpty()) {
            BasicText(account.bio, Modifier.fillMaxWidth(), style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary).paragraph())
        }
        DinizProfileLinks(account.links)
    }
}

/** Sans aura : d'où elle vient et comment allumer le premier cran (visible par moi seul). */
@Composable
private fun AuraHint(onDismiss: () -> Unit) {
    val colors = DinizTheme.colors
    val shape = RoundedCornerShape(16.dp)
    Row(
        horizontalArrangement = Arrangement.spacedBy(DinizSpacing.sm),
        modifier = Modifier.fillMaxWidth().background(colors.surface, shape).border(1.dp, colors.border, shape).padding(DinizSpacing.md),
    ) {
        AuraSparkle(13.dp, Modifier.padding(top = 2.dp), brush = SolidColor(colors.auraText))
        BasicText(
            buildAnnotatedString {
                append(tr("Visible seulement par toi : "))
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = colors.textPrimary)) { append(tr("ton aura naît des dons reçus sur tes œuvres")) }
                append(tr(". Choisis un domaine en publiant pour allumer le premier cran."))
            },
            style = DinizTextStyles.ui(13.sp).copy(color = colors.textSecondary),
            modifier = Modifier.weight(1f),
        )
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(28.dp).clickable(role = Role.Button, onClickLabel = tr("Fermer"), onClick = onDismiss),
        ) { BasicText("×", style = DinizTextStyles.ui(18.sp).copy(color = colors.textMuted)) }
    }
}

/** « @identifiant · N abonnés · N abonnements » : visibles par moi seul ; chaque nombre ouvre sa liste. */
@Composable
private fun HandleLine(account: Account, followers: Int?, following: Int, onOpenFollowing: () -> Unit, onOpenFollowers: () -> Unit) {
    val colors = DinizTheme.colors
    val body = DinizTextStyles.ui(DinizFontSize.body)
    val abonnes = followers?.let { trPlural("%1\$d abonnés", "%1\$d abonné", it) }
    val abonnements = trPlural("%1\$d abonnements", "%1\$d abonnement", following)
    // Comme l'iPhone : une seule ligne, dont la police se réduit (jusqu'à 0,8) quand elle est trop longue.
    BoxWithConstraints {
        val pieces = listOfNotNull("@${account.handle}", "·".takeIf { abonnes != null }, abonnes, "·", abonnements)
        val measurer = rememberTextMeasurer()
        val room = constraints.maxWidth - with(LocalDensity.current) { 6.dp.toPx() } * (pieces.size - 1)
        val needed = pieces.sumOf { measurer.measure(it, body.copy(fontWeight = FontWeight.SemiBold), maxLines = 1).size.width }
        val style = body.copy(fontSize = body.fontSize * (room / needed).coerceIn(0.8f, 1f))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            BasicText("@${account.handle}", maxLines = 1, overflow = TextOverflow.Ellipsis, style = style.copy(color = colors.textSecondary), modifier = Modifier.weight(1f, fill = false))
            // Mes abonnés : visibles par moi seul, sur mon propre profil.
            if (followers != null && abonnes != null) {
                BasicText("·", style = style.copy(color = colors.textMuted))
                BasicText(
                    buildAnnotatedString {
                        appendCount(abonnes, followers, SpanStyle(fontWeight = FontWeight.SemiBold, color = colors.textPrimary))
                    },
                    maxLines = 1,
                    style = style.copy(color = colors.textSecondary),
                    modifier = Modifier.heightIn(min = 32.dp)
                        .clickable(role = Role.Button, onClickLabel = tr("Ouvre la liste de tes abonnés"), onClick = onOpenFollowers)
                        .wrapContentHeight(Alignment.CenterVertically),
                )
            }
            // Mes abonnements, à côté, écrits comme les abonnés.
            BasicText("·", style = style.copy(color = colors.textMuted))
            BasicText(
                buildAnnotatedString {
                    appendCount(abonnements, following, SpanStyle(fontWeight = FontWeight.SemiBold, color = colors.textPrimary))
                },
                maxLines = 1,
                style = style.copy(color = colors.textSecondary),
                modifier = Modifier.heightIn(min = 32.dp)
                    .clickable(role = Role.Button, onClickLabel = tr("Voir les artistes que tu suis"), onClick = onOpenFollowing)
                    .wrapContentHeight(Alignment.CenterVertically),
            )
        }
    }
}

/** Mot de passe : l'actuel est demandé seulement s'il en existe déjà un. */
@Composable
private fun PasswordForm(
    hasPassword: Boolean,
    isSending: Boolean,
    message: String?,
    onSubmit: (String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = DinizTheme.colors
    var current by remember { mutableStateOf("") }
    var new by remember { mutableStateOf("") }
    // La confirmation évite une faute de frappe (comme l'iPhone).
    var confirmation by remember { mutableStateOf("") }
    val mismatch = confirmation.isNotEmpty() && confirmation != new
    DinizBottomPanel(onDismiss = onDismiss, scrollable = true) {
        BasicText(
            if (hasPassword) tr("Changer le mot de passe") else tr("Définir un mot de passe"),
            style = DinizTextStyles.ui(DinizFontSize.workTitle, FontWeight.Bold).copy(color = colors.textPrimary),
        )
        BasicText(
            tr("Tes autres appareils seront déconnectés ; celui-ci reste connecté."),
            style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary),
        )
        if (hasPassword) DinizTextField(current, { current = it }, tr("Mot de passe actuel"), secret = true)
        DinizTextField(new, { new = it }, tr("Nouveau mot de passe (10 caractères au moins)"), secret = true)
        PasswordStrength(new)
        DinizTextField(confirmation, { confirmation = it }, tr("Confirme le nouveau mot de passe"), secret = true)
        if (mismatch) {
            BasicText(tr("Les deux mots de passe ne sont pas identiques."), style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.auraText))
        } else if (message != null) {
            BasicText(message, style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.auraText))
        }
        DinizPrimaryButton(
            if (isSending) tr("Enregistrement…") else tr("Enregistrer"),
            onClick = { onSubmit(current, new) },
            enabled = !isSending && new.length >= PASSWORD_MIN && new == confirmation && (!hasPassword || current.isNotEmpty()),
        )
    }
}

@Composable
private fun SettingsButton(onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(44.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = tr("Paramètres") },
    ) {
        Image(
            rememberVectorPainter(Icons.Outlined.Settings), contentDescription = null,
            colorFilter = ColorFilter.tint(DinizTheme.colors.textPrimary), modifier = Modifier.size(22.dp),
        )
    }
}

/** Créer : un « + », sans libellé, comme sur Instagram ; il ouvre « Créer ». */
@Composable
private fun CreateButton(onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(44.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = tr("Créer") },
    ) {
        Image(
            rememberVectorPainter(Icons.Filled.Add), contentDescription = null,
            colorFilter = ColorFilter.tint(DinizTheme.colors.textPrimary), modifier = Modifier.size(28.dp),
        )
    }
}

/** Les onglets de son propre profil. */
private enum class OwnFace(val label: String) { PUBLIC(tr("Public")), ECHOES("Infinite"), MENTIONS(tr("Mentions")), SAVED(tr("Enregistrés")) }

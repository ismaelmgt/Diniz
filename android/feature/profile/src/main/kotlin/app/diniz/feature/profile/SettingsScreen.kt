package app.diniz.feature.profile

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import app.diniz.core.designsystem.component.DinizLoading
import app.diniz.core.designsystem.i18n.appendBold
import app.diniz.core.designsystem.theme.DinizPreferences
import app.diniz.core.domain.LegalPage
import app.diniz.core.domain.LegalText
import app.diniz.core.designsystem.component.LocalMessagesSettings
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.diniz.core.domain.tr
import androidx.compose.runtime.key
import app.diniz.core.designsystem.i18n.DinizLanguage
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material.icons.outlined.Language
import app.diniz.core.domain.ChallengePolicy
import app.diniz.core.domain.BlockedAccount
import app.diniz.core.domain.MutedAccount
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Contrast
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.Account

/** Pages des paramètres. Ne figurent ici que les réglages qui fonctionnent déjà. */
private enum class SettingsPage {
    ROOT, IDENTITY, SECURITY, EMAIL, RECOVERY_CODES, IMPORT, PRIVACY, MESSAGES, BLOCKED, MUTED, CHALLENGES, NOTIFICATIONS, STATS,
    CHARTER, APPEARANCE, LANGUAGE, DESCRIPTIONS, PLAYBACK, HELP, MY_DATA, DELETE, PROTECTION, PROTECTED_WORKS, LEGAL_TEXTS, LEGAL_TEXT,
}

/**
 * Paramètres du compte, piste A : une seule page, des cartes par groupe, une ligne par réglage (le titre à gauche, sa
 * valeur en retrait à droite), chaque ligne ouvre sa page.
 */
@Composable
internal fun SettingsScreen(
    account: Account,
    privacyMessage: String?,
    onSetPrivate: (Boolean) -> Unit,
    blocked: List<BlockedAccount> = emptyList(),
    onLoadBlocked: () -> Unit = {},
    onUnblock: (String) -> Unit = {},
    muted: List<MutedAccount> = emptyList(),
    onLoadMuted: () -> Unit = {},
    onUnmute: (String) -> Unit = {},
    onSetChallengePolicy: (ChallengePolicy) -> Unit = {},
    onChangePassword: () -> Unit,
    onLogOut: () -> Unit,
    onDismiss: () -> Unit,
    onImported: () -> Unit = {},
    notifications: NotificationsViewModel = hiltViewModel(),
    support: SupportViewModel = hiltViewModel(),
    security: SecurityViewModel = hiltViewModel(),
    protection: ProtectionViewModel = hiltViewModel(),
) {
    var page by rememberSaveable { mutableStateOf(SettingsPage.ROOT) }
    // Le texte légal ouvert depuis « Mentions légales ».
    var legalPage by rememberSaveable { mutableStateOf(LegalPage.MENTIONS) }
    // La charte s'ouvre de la racine ou d'Aide : le retour ramène d'où l'on vient (comme l'iPhone).
    var charterFrom by rememberSaveable { mutableStateOf(SettingsPage.ROOT) }
    val securityState by security.state.collectAsStateWithLifecycle()
    // L'adresse confirmée ici d'abord : le compte, lui, se relit au prochain chargement.
    val email = securityState.confirmedEmail ?: account.email
    val back = {
        when (page) {
            SettingsPage.ROOT -> onDismiss()
            SettingsPage.RECOVERY_CODES -> {
                security.codesSeen()
                page = SettingsPage.SECURITY
            }
            SettingsPage.EMAIL -> page = SettingsPage.SECURITY
            SettingsPage.CHARTER -> page = charterFrom
            SettingsPage.PROTECTED_WORKS -> page = SettingsPage.PROTECTION
            SettingsPage.LEGAL_TEXT -> page = SettingsPage.LEGAL_TEXTS
            else -> page = SettingsPage.ROOT
        }
    }
    if (page == SettingsPage.IMPORT) {
        ImportFlow(onClose = { page = SettingsPage.MY_DATA }, onPublished = onImported)
        return
    }
    if (page == SettingsPage.STATS) {
        StatsFlow(onClose = { page = SettingsPage.ROOT })
        return
    }
    // Les réglages de la messagerie : sa propre page, fournie par l'app.
    val messagesSettings = LocalMessagesSettings.current
    if (page == SettingsPage.MESSAGES && messagesSettings != null) {
        messagesSettings { page = SettingsPage.ROOT }
        return
    }
    BackHandler(onBack = back)
    Column(Modifier.fillMaxSize().background(DinizTheme.colors.background)) {
        SettingsTopBar(
            title = when (page) {
                SettingsPage.ROOT -> tr("Paramètres")
                SettingsPage.IDENTITY -> tr("Identité")
                SettingsPage.SECURITY -> tr("Sécurité")
                SettingsPage.EMAIL -> if (email.isEmpty()) tr("Ajouter une adresse") else tr("Changer d'adresse")
                SettingsPage.RECOVERY_CODES -> tr("Codes de secours")
                SettingsPage.PRIVACY -> tr("Confidentialité")
                SettingsPage.MESSAGES -> tr("Messages")
                SettingsPage.STATS -> tr("Statistiques")
                SettingsPage.NOTIFICATIONS -> tr("Notifications")
                SettingsPage.BLOCKED -> tr("Bloqués")
                SettingsPage.MUTED -> tr("Artistes masqués")
                SettingsPage.CHALLENGES -> tr("Défis")
                SettingsPage.IMPORT -> tr("Importer depuis Instagram")
                SettingsPage.CHARTER -> tr("Charte")
                SettingsPage.APPEARANCE -> tr("Apparence")
                SettingsPage.LANGUAGE -> tr("Langue")
                SettingsPage.DESCRIPTIONS -> tr("Décrire les images")
                SettingsPage.PLAYBACK -> tr("Lecture et données")
                SettingsPage.HELP -> tr("Aide et signalement")
                SettingsPage.MY_DATA -> tr("Mes données")
                SettingsPage.DELETE -> tr("Supprimer le compte")
                SettingsPage.PROTECTION -> tr("Protection des œuvres")
                SettingsPage.PROTECTED_WORKS -> tr("Mes œuvres protégées")
                SettingsPage.LEGAL_TEXTS -> tr("Mentions légales")
                SettingsPage.LEGAL_TEXT -> legalPage.title
            },
            closes = page == SettingsPage.ROOT,
            onBack = back,
        )
        Column(
            // Chaque page s'ouvre en haut : sa propre position de défilement, pas celle de la page d'avant.
            // La racine pose ses cartes plus près des bords ; les autres pages gardent leurs marges.
            Modifier.fillMaxSize().verticalScroll(key(page) { rememberScrollState() })
                .padding(horizontal = if (page == SettingsPage.ROOT) DinizSpacing.lg else DinizSpacing.xl)
                .padding(bottom = DinizSpacing.xxl),
        ) {
            when (page) {
                SettingsPage.ROOT -> Root(account, protection, onOpen = { charterFrom = SettingsPage.ROOT; page = it }, onLogOut = onLogOut)
                SettingsPage.IDENTITY -> Identity(account)
                SettingsPage.SECURITY -> {
                    Security(account, onChangePassword)
                    EmailRow(email) { page = SettingsPage.EMAIL }
                    SecurityExtras(
                        securityState, securityState.codesLeft ?: account.recoveryCodesLeft,
                        onOpenCodes = { page = SettingsPage.RECOVERY_CODES },
                        onLoad = security::loadSessions, onEnd = security::end,
                    )
                }
                SettingsPage.EMAIL -> EmailPage(
                    securityState, email,
                    onSend = security::sendEmailCode,
                    onConfirm = { code -> security.confirmEmail(code) { page = SettingsPage.SECURITY } },
                    onChangeAddress = security::cancelEmailChange,
                )
                SettingsPage.RECOVERY_CODES -> RecoveryCodesPage(securityState, onMake = security::makeCodes, onSeen = security::codesSeen)
                SettingsPage.PRIVACY -> Privacy(account, privacyMessage, onSetPrivate)
                SettingsPage.NOTIFICATIONS -> NotificationSettingsPage(notifications)
                SettingsPage.BLOCKED -> Blocked(blocked, onLoadBlocked, onUnblock)
                SettingsPage.MUTED -> Muted(muted, onLoadMuted, onUnmute)
                SettingsPage.CHALLENGES -> Challenges(account.challengePolicy, privacyMessage, onSetChallengePolicy)
                SettingsPage.STATS, SettingsPage.IMPORT, SettingsPage.MESSAGES -> Unit
                SettingsPage.CHARTER -> Charter()
                SettingsPage.APPEARANCE -> AppearancePage()
                SettingsPage.LANGUAGE -> LanguagePage()
                SettingsPage.DESCRIPTIONS -> ImageDescriptionsPage()
                SettingsPage.PLAYBACK -> PlaybackPage(support)
                SettingsPage.HELP -> HelpPage(support, onCharter = { charterFrom = SettingsPage.HELP; page = SettingsPage.CHARTER })
                SettingsPage.MY_DATA -> MyDataPage(support, onImport = { page = SettingsPage.IMPORT })
                SettingsPage.DELETE -> DeleteAccountPage(support, account.handle, onDeleted = onLogOut)
                SettingsPage.PROTECTION -> ProtectionPage(protection, onOpenWorks = { page = SettingsPage.PROTECTED_WORKS })
                SettingsPage.PROTECTED_WORKS -> ProtectedWorksPage(protection)
                SettingsPage.LEGAL_TEXTS -> LegalTextsPage { legalPage = it; page = SettingsPage.LEGAL_TEXT }
                SettingsPage.LEGAL_TEXT -> LegalTextPage(support, legalPage)
            }
        }
    }
}

@Composable
private fun Root(account: Account, protection: ProtectionViewModel, onOpen: (SettingsPage) -> Unit, onLogOut: () -> Unit) {
    val colors = DinizTheme.colors
    val context = LocalContext.current
    val protectionState by protection.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { protection.load() }
    SettingsGroup(tr("COMPTE")) {
        SettingsLine(tr("Identité"), "@${account.handle}") { onOpen(SettingsPage.IDENTITY) }
        SettingsLine(
            tr("Sécurité"), if (account.hasPassword) tr("Mot de passe") else tr("Mot de passe à définir"), alert = !account.hasPassword,
        ) { onOpen(SettingsPage.SECURITY) }
        SettingsLine(tr("Mes données")) { onOpen(SettingsPage.MY_DATA) }
        SettingsLine(tr("Protection des œuvres"), protectionState.protection?.label(), strong = true, last = true) {
            onOpen(SettingsPage.PROTECTION)
        }
    }
    SettingsGroup(tr("QUI VOIT QUOI")) {
        SettingsLine(tr("Confidentialité"), if (account.isPrivate) tr("Profil privé") else tr("Profil public")) {
            onOpen(SettingsPage.PRIVACY)
        }
        if (LocalMessagesSettings.current != null) SettingsLine(tr("Messages")) { onOpen(SettingsPage.MESSAGES) }
        SettingsLine(tr("Bloqués")) { onOpen(SettingsPage.BLOCKED) }
        SettingsLine(tr("Artistes masqués"), last = true) { onOpen(SettingsPage.MUTED) }
    }
    SettingsGroup(tr("AURA ET BATTLES")) {
        SettingsLine(tr("Défis"), account.challengePolicy.label, last = true) { onOpen(SettingsPage.CHALLENGES) }
    }
    SettingsGroup(tr("APP")) {
        SettingsLine(tr("Notifications")) { onOpen(SettingsPage.NOTIFICATIONS) }
        SettingsLine(tr("Apparence"), DinizPreferences.theme.label) { onOpen(SettingsPage.APPEARANCE) }
        SettingsLine(tr("Langue"), DinizLanguage.name(DinizLanguage.current(context))) { onOpen(SettingsPage.LANGUAGE) }
        SettingsLine(tr("Décrire les images"), if (DinizPreferences.describeReminder) tr("Rappel") else null) { onOpen(SettingsPage.DESCRIPTIONS) }
        SettingsLine(tr("Lecture et données"), last = true) { onOpen(SettingsPage.PLAYBACK) }
    }
    SettingsGroup("Diniz") {
        SettingsLine(tr("Statistiques")) { onOpen(SettingsPage.STATS) }
        SettingsLine(tr("Charte")) { onOpen(SettingsPage.CHARTER) }
        SettingsLine(tr("Aide et signalement")) { onOpen(SettingsPage.HELP) }
        SettingsLine(tr("Mentions légales"), strong = true, last = true) { onOpen(SettingsPage.LEGAL_TEXTS) }
    }
    BasicText(
        tr("Se déconnecter"),
        style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.Medium).copy(color = colors.textPrimary),
        modifier = Modifier.padding(top = DinizSpacing.xl).fillMaxWidth().heightIn(min = 44.dp)
            .clickable(role = Role.Button, onClick = onLogOut).padding(horizontal = DinizSpacing.md).wrapContentHeight(),
    )
    BasicText(
        tr("Supprimer le compte"),
        style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.Medium).copy(color = colors.textSecondary),
        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)
            .clickable(role = Role.Button) { onOpen(SettingsPage.DELETE) }.padding(horizontal = DinizSpacing.md).wrapContentHeight(),
    )
}

@Composable
private fun Identity(account: Account) {
    SettingsHeader(tr("PUBLIC"))
    SettingsValue(tr("Nom affiché"), account.displayName)
    SettingsValue(tr("Identifiant"), "@${account.handle}")
    BasicText(
        tr("L'identifiant est définitif : il sert d'adresse à ton profil."),
        style = DinizTextStyles.ui(DinizFontSize.body).copy(color = DinizTheme.colors.textSecondary),
        modifier = Modifier.padding(top = DinizSpacing.md),
    )
}

@Composable
private fun Security(account: Account, onChangePassword: () -> Unit) {
    SettingsHeader(tr("CONNEXION"))
    SettingsRow(
        Icons.Filled.Key,
        if (account.hasPassword) tr("Changer le mot de passe") else tr("Définir un mot de passe"),
        if (account.hasPassword) tr("Tes autres appareils seront déconnectés") else tr("Sans lui, impossible de te reconnecter ailleurs"),
        alert = !account.hasPassword,
        onClick = onChangePassword,
    )
}

@Composable
private fun Privacy(account: Account, message: String?, onSetPrivate: (Boolean) -> Unit) {
    val colors = DinizTheme.colors
    SettingsHeader(tr("PROFIL"))
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().toggleable(account.isPrivate, role = Role.Switch, onValueChange = onSetPrivate)
            .padding(vertical = DinizSpacing.md),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            BasicText(tr("Profil privé"), style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary))
            BasicText(
                tr("Seuls tes abonnés acceptés voient ton atelier et ton palmarès. Tes œuvres restent dans le fil."),
                style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary),
            )
        }
        Spacer(Modifier.width(DinizSpacing.md))
        Switch(account.isPrivate)
    }
    if (message != null) BasicText(message, style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.auraText))
    if (!account.isPrivate) {
        BasicText(
            tr("Si tu repasses en public, les demandes en attente sont acceptées."),
            style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textMuted),
        )
    }
    SettingsHeader(tr("RÈGLES FIXES"))
    SettingsValue(tr("Aura donnée"), tr("Publique"))
    SettingsValue(tr("Nombre d'abonnés"), tr("Visible par toi seul"))
}

@Composable
private fun Blocked(blocked: List<BlockedAccount>, onLoad: () -> Unit, onUnblock: (String) -> Unit) {
    val colors = DinizTheme.colors
    LaunchedEffect(Unit) { onLoad() }
    if (blocked.isEmpty()) {
        BasicText(
            tr("Tu n'as bloqué personne. Pour bloquer un compte : « … » sur son profil."),
            style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary),
            modifier = Modifier.padding(top = DinizSpacing.xl),
        )
    }
    blocked.forEach { account ->
        Column {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = DinizSpacing.sm)) {
                Column(Modifier.weight(1f)) {
                    BasicText(account.displayName, style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = colors.textPrimary))
                    BasicText("@${account.handle}", style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary))
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.height(32.dp).border(1.dp, colors.border, CircleShape)
                        .clickable(role = Role.Button) { onUnblock(account.handle) }.padding(horizontal = DinizSpacing.md),
                ) {
                    BasicText(tr("Débloquer"), style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = colors.textPrimary))
                }
            }
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.border))
        }
    }
}

/** Artistes masqués de mes fils : revenir sur sa décision d'ici. */
@Composable
private fun Muted(muted: List<MutedAccount>, onLoad: () -> Unit, onUnmute: (String) -> Unit) {
    val colors = DinizTheme.colors
    LaunchedEffect(Unit) { onLoad() }
    BasicText(
        tr("Leurs œuvres n'apparaissent plus dans tes fils. Leur profil reste ouvert, et ils n'en savent rien."),
        style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary),
        modifier = Modifier.padding(vertical = DinizSpacing.lg),
    )
    if (muted.isEmpty()) {
        BasicText(
            tr("Tu n'as masqué personne. Pour masquer un artiste : « ••• » sur une de ses œuvres, puis Masquer cet artiste."),
            style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textMuted),
        )
    }
    muted.forEach { account ->
        Column {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = DinizSpacing.sm)) {
                Column(Modifier.weight(1f)) {
                    BasicText(account.displayName, style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = colors.textPrimary))
                    BasicText("@${account.handle}", style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary))
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.height(32.dp).border(1.dp, colors.border, CircleShape)
                        .clickable(role = Role.Button) { onUnmute(account.handle) }.padding(horizontal = DinizSpacing.md),
                ) {
                    BasicText(tr("Ne plus masquer"), style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = colors.textPrimary))
                }
            }
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.border))
        }
    }
}

@Composable
private fun Challenges(current: ChallengePolicy, message: String?, onSelect: (ChallengePolicy) -> Unit) {
    val colors = DinizTheme.colors
    SettingsHeader(tr("QUI PEUT ME DÉFIER"))
    ChallengePolicy.entries.forEach { policy ->
        Column(Modifier.fillMaxWidth().selectable(policy == current, role = Role.RadioButton) { onSelect(policy) }) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = DinizSpacing.md)) {
                Column(Modifier.weight(1f)) {
                    BasicText(policy.label, style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary))
                    BasicText(
                        when (policy) {
                            ChallengePolicy.EVERYONE -> tr("N'importe quel créateur peut te lancer une battle")
                            ChallengePolicy.CLOSE -> tr("Seulement les comptes abonnés à toi")
                            ChallengePolicy.NOBODY -> tr("Tu peux toujours défier les autres")
                        },
                        style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary),
                    )
                }
                if (policy == current) {
                    Image(rememberVectorPainter(Icons.Filled.Check), null, colorFilter = ColorFilter.tint(colors.textPrimary), modifier = Modifier.size(20.dp))
                }
            }
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.border))
        }
    }
    if (message != null) {
        BasicText(message, style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.auraText), modifier = Modifier.padding(top = DinizSpacing.md))
    }
}

/** Interrupteur monochrome : plein quand activé. */
@Composable
internal fun Switch(checked: Boolean) {
    val colors = DinizTheme.colors
    Box(
        contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
        modifier = Modifier.size(width = 44.dp, height = 26.dp)
            .background(if (checked) colors.textPrimary else colors.border, CircleShape).padding(3.dp),
    ) {
        Box(Modifier.size(20.dp).background(if (checked) colors.onPrimary else colors.textMuted, CircleShape))
    }
}

private val rules = listOf(
    tr("Aucune publicité") to tr("Diniz n'affiche pas de pub et ne vend pas ton attention."),
    tr("L'aura plutôt que le like") to tr("On reconnaît une œuvre en lui donnant de l'aura : jusqu'à 5 points par œuvre, sans budget à surveiller."),
    tr("L'aura donnée est publique") to tr("Chacun voit à qui il donne de l'aura : on assume ce qu'on soutient."),
    tr("Pas de commentaires") to tr("On répond à une œuvre avec de l'aura, positive ou négative."),
    tr("Pas de compteur public") to tr("Ton nombre d'abonnés n'est visible que par toi, dans tes statistiques."),
    tr("Pas de contenu sponsorisé") to tr("Placements de produit, partenariats payés, codes promo et liens d'affiliation n'ont pas leur place : une œuvre ne vend rien."),
    tr("Des crédits confirmés") to tr("Un nom ne compte sur une œuvre qu'une fois que la personne créditée l'a confirmé."),
)

@Composable
private fun Charter() {
    val colors = DinizTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.xl), modifier = Modifier.padding(top = DinizSpacing.xl)) {
        rules.forEach { (title, body) ->
            Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.xs)) {
                BasicText(title, style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = colors.textPrimary))
                BasicText(body, style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary))
            }
        }
    }
}

@Composable
internal fun SettingsTopBar(title: String, closes: Boolean, onBack: () -> Unit) {
    val colors = DinizTheme.colors
    Box(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = DinizSpacing.md)) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.align(Alignment.CenterStart).size(44.dp)
                .clickable(role = Role.Button, onClick = onBack)
                .semantics { contentDescription = if (closes) tr("Fermer") else tr("Retour") },
        ) {
            Image(
                rememberVectorPainter(if (closes) Icons.Filled.Close else Icons.AutoMirrored.Filled.ArrowBack),
                contentDescription = null, colorFilter = ColorFilter.tint(colors.textPrimary), modifier = Modifier.size(22.dp),
            )
        }
        BasicText(
            title,
            style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = colors.textPrimary),
            modifier = Modifier.align(Alignment.Center).semantics { heading() },
        )
    }
}

@Composable
internal fun SettingsHeader(title: String) {
    BasicText(
        title,
        style = DinizTextStyles.ui(DinizFontSize.label, FontWeight.Medium).copy(color = DinizTheme.colors.textMuted, letterSpacing = 2.sp),
        modifier = Modifier.padding(top = DinizSpacing.xl, bottom = DinizSpacing.xs).semantics { heading() },
    )
}

@Composable
internal fun SettingsRow(icon: ImageVector, title: String, detail: String?, alert: Boolean = false, onClick: () -> Unit) {
    val colors = DinizTheme.colors
    Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = DinizSpacing.md)) {
            Image(rememberVectorPainter(icon), null, colorFilter = ColorFilter.tint(colors.textPrimary), modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(DinizSpacing.md))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                BasicText(title, style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary))
                if (detail != null) {
                    BasicText(
                        detail,
                        style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = if (alert) colors.auraText else colors.textSecondary),
                    )
                }
            }
            Image(
                rememberVectorPainter(Icons.AutoMirrored.Filled.KeyboardArrowRight), null,
                colorFilter = ColorFilter.tint(colors.textMuted), modifier = Modifier.size(20.dp),
            )
        }
        Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.border))
    }
}

@Composable
internal fun SettingsValue(label: String, value: String) {
    val colors = DinizTheme.colors
    Column {
        Row(Modifier.fillMaxWidth().padding(vertical = DinizSpacing.md)) {
            BasicText(label, style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary), modifier = Modifier.weight(1f))
            BasicText(value, style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textSecondary))
        }
        Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.border))
    }
}

// Les pièces de la page (piste A)

/** Un groupe : son titre en petites capitales, puis une carte à peine relevée. */
@Composable
internal fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    val colors = DinizTheme.colors
    Column(Modifier.fillMaxWidth()) {
        BasicText(
            title,
            style = DinizTextStyles.ui(DinizFontSize.label, FontWeight.Medium).copy(color = colors.textMuted, letterSpacing = 1.6.sp),
            modifier = Modifier.padding(start = DinizSpacing.md, end = DinizSpacing.md, top = DinizSpacing.lg, bottom = DinizSpacing.xs)
                .semantics { heading() },
        )
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(colors.surface), content = content)
    }
}

/**
 * Une ligne de réglage : le titre à gauche, la valeur en retrait à droite, sur une seule ligne, puis le chevron.
 * [strong] : le titre en gras ; [last] : pas de filet dessous (la dernière de sa carte).
 */
@Composable
internal fun SettingsLine(
    title: String, value: String? = null, alert: Boolean = false, strong: Boolean = false, last: Boolean = false, onClick: () -> Unit,
) {
    val colors = DinizTheme.colors
    Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DinizSpacing.sm),
            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = DinizSpacing.md),
        ) {
            BasicText(
                title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = DinizTextStyles.ui(DinizFontSize.bodyLarge, if (strong) FontWeight.SemiBold else FontWeight.Normal)
                    .copy(color = colors.textPrimary),
                modifier = Modifier.weight(1f),
            )
            if (value != null) {
                BasicText(
                    value, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = DinizTextStyles.ui(DinizFontSize.body).copy(color = if (alert) colors.auraText else colors.textSecondary),
                    modifier = Modifier.widthIn(max = 180.dp),
                )
            }
            Image(
                rememberVectorPainter(Icons.AutoMirrored.Filled.KeyboardArrowRight), null,
                colorFilter = ColorFilter.tint(colors.textMuted), modifier = Modifier.size(16.dp),
            )
        }
        if (!last) Box(Modifier.padding(start = DinizSpacing.md).fillMaxWidth().height(0.5.dp).background(colors.border))
    }
}

/** Mentions légales, conditions d'utilisation, politique de confidentialité. */
@Composable
private fun LegalTextsPage(onOpen: (LegalPage) -> Unit) {
    // Plus rien ne se vend depuis le 27 nov. 2026 : les conditions de vente ne sont plus listées.
    LegalPage.entries.filter { it != LegalPage.VENTE }.forEach { legal ->
        SettingsRow(Icons.AutoMirrored.Outlined.Article, legal.title, null) { onOpen(legal) }
    }
    SettingsNote(tr("Les mêmes textes qu'à l'inscription."))
}

/** Un texte légal, lu sur le serveur : titres, listes et gras du Markdown. */
@Composable
internal fun LegalTextPage(support: SupportViewModel, legal: LegalPage) {
    val colors = DinizTheme.colors
    var text by remember(legal) { mutableStateOf<LegalText?>(null) }
    var failed by remember(legal) { mutableStateOf(false) }
    LaunchedEffect(legal) {
        text = support.legalText(legal)
        failed = text == null
    }
    Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm), modifier = Modifier.padding(vertical = DinizSpacing.lg)) {
        val loaded = text
        when {
            loaded != null -> loaded.markdown.split("\n\n").filter { it.isNotBlank() }.forEach { LegalBlock(it.trim('\n')) }
            failed -> BasicText(
                tr("Le serveur est injoignable. Réessaie dans un instant."),
                style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary),
            )
            else -> DinizLoading(Modifier.fillMaxWidth().padding(top = DinizSpacing.xl).height(80.dp))
        }
    }
}

/** Un paragraphe d'un texte légal : un titre (« ## »), une liste (« - ») ou du texte, le gras compris. */
@Composable
private fun LegalBlock(block: String) {
    val colors = DinizTheme.colors
    val body = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textPrimary, lineHeight = 19.sp)
    when {
        block.startsWith("## ") -> BasicText(
            block.removePrefix("## "),
            style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = colors.textPrimary),
            modifier = Modifier.padding(top = DinizSpacing.md).semantics { heading() },
        )
        block.startsWith("- ") -> Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.xs)) {
            block.split("\n").filter { it.isNotBlank() }.forEach { line ->
                Row(horizontalArrangement = Arrangement.spacedBy(DinizSpacing.sm)) {
                    BasicText("•", style = body.copy(color = colors.textSecondary))
                    BasicText(rich(line.removePrefix("- ")), style = body)
                }
            }
        }
        else -> BasicText(rich(block), style = body)
    }
}

/** Le gras « **…** » d'une ligne de Markdown. */
private fun rich(text: String) = buildAnnotatedString { appendBold(text) }

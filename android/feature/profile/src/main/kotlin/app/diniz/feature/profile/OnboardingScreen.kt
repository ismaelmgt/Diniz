package app.diniz.feature.profile

import androidx.activity.compose.BackHandler
import app.diniz.core.domain.tr
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.diniz.core.designsystem.R as DesignR
import app.diniz.core.designsystem.component.DinizLineField
import app.diniz.core.designsystem.component.LineFieldKind
import app.diniz.core.designsystem.component.PASSWORD_MIN
import app.diniz.core.designsystem.component.PasswordStrength
import app.diniz.core.designsystem.component.StepProgress
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme

/**
 * Parcours d'accueil obligatoire : on n'entre dans DINIZ qu'avec un compte.
 * Accueil, puis une question par écran (identifiant, nom, e-mail, mot de passe) ou la connexion en deux temps.
 */
@Composable
fun OnboardingScreen(state: SessionState, session: SessionViewModel) {
    OnboardingContent(state, session)
}

/**
 * Ce qu'on accepte en créant son compte (l'App Store le demande pour un réseau où chacun publie) : l'âge minimum et
 * les deux textes, qui s'ouvrent dans un panneau.
 */
@Composable
private fun TermsLine() {
    val colors = DinizTheme.colors
    var reading by remember { mutableStateOf<app.diniz.core.domain.LegalPage?>(null) }
    val caption = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary)
    Column(Modifier.padding(top = DinizSpacing.sm), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        BasicText(tr("En créant ton compte, tu confirmes avoir au moins 15 ans et tu acceptes :"), style = caption)
        listOf(app.diniz.core.domain.LegalPage.CONDITIONS, app.diniz.core.domain.LegalPage.CONFIDENTIALITE).forEach { page ->
            BasicText(
                page.title,
                style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.SemiBold).copy(color = colors.textPrimary),
                modifier = Modifier.heightIn(min = 32.dp).clickable(role = Role.Button) { reading = page },
            )
        }
    }
    reading?.let { page ->
        app.diniz.core.designsystem.component.DinizBottomPanel(onDismiss = { reading = null }) {
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                BasicText(page.title, style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = colors.textPrimary))
                LegalTextPage(androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel(), page)
            }
        }
    }
}

@Composable
private fun OnboardingContent(state: SessionState, session: SessionViewModel) {
    // Le mot de passe reste dans l'écran, jamais dans l'état partagé.
    var password by remember { mutableStateOf("") }
    // À l'inscription, le mot de passe retapé : il doit être identique au premier.
    var confirmation by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val confirmationFocus = remember { FocusRequester() }
    val step = state.step
    LaunchedEffect(step) {
        // Chaque étape repart d'un champ vide : le mot de passe raté de la connexion ne devient pas le nouveau.
        password = ""
        if (step != OnboardingStep.SignUpPassword) confirmation = ""
        if (step !is OnboardingStep.Recover && step !is OnboardingStep.RecoverByEmail && step !is OnboardingStep.SignUpEmailCode) code = ""
        if (step != OnboardingStep.Welcome && step !is OnboardingStep.RecoveryCodes) runCatching { focus.requestFocus() }
    }
    BackHandler(enabled = step != OnboardingStep.Welcome && step !is OnboardingStep.RecoveryCodes) { session.back() }
    AnimatedContent(
        targetState = step,
        transitionSpec = { fadeIn() togetherWith fadeOut() },
        contentKey = { it::class },
        modifier = Modifier.fillMaxSize().background(DinizTheme.colors.background).imePadding(),
        label = "étape", // i18n: nom d'animation
    ) { current ->
        when (current) {
            OnboardingStep.Welcome -> Welcome(state.message, session::start)
            OnboardingStep.SignUpHandle -> StepLayout(
                step = 1, title = tr("Choisis ton identifiant"),
                hint = tr("C'est ton nom public sur Diniz. Lettres minuscules, chiffres, _ et ."),
                onBack = session::back, message = state.message,
                actionTitle = tr("Continuer"), actionEnabled = state.handleStatus == HandleStatus.AVAILABLE,
                onAction = session::continueFromHandle,
            ) {
                DinizLineField(state.handle, session::updateHandle, tr("identifiant"), focus, prefix = "@",
                    kind = LineFieldKind.USERNAME, onDone = session::continueFromHandle)
                HandleStatusLine(state.handleStatus, state.handleRefusal)
            }
            OnboardingStep.SignUpName -> StepLayout(
                step = 2, title = tr("Comment veux-tu qu'on t'appelle ?"),
                hint = tr("Ton nom affiché, à côté de tes œuvres. Tu pourras le changer."),
                onBack = session::back, message = state.message,
                actionTitle = tr("Continuer"), actionEnabled = state.displayName.isNotBlank(),
                onAction = session::continueFromName,
            ) {
                DinizLineField(state.displayName, session::updateDisplayName, tr("Nom affiché"), focus,
                    onDone = session::continueFromName)
            }
            OnboardingStep.SignUpEmail -> {
                val canSend = state.email.contains("@") && state.email.contains(".") && !state.isSending
                StepLayout(
                    step = 3, title = tr("Ton adresse e-mail"),
                    hint = tr("On t'envoie un code pour la vérifier. Elle reste privée et te permet de retrouver ton compte."),
                    onBack = session::back, message = state.message,
                    actionTitle = if (state.isSending) tr("Envoi…") else tr("Recevoir le code"),
                    actionEnabled = canSend,
                    onAction = session::sendEmailCode,
                ) {
                    DinizLineField(state.email, session::updateEmail, tr("adresse@exemple.fr"), focus,
                        kind = LineFieldKind.EMAIL, onDone = { if (canSend) session.sendEmailCode() })
                }
            }
            is OnboardingStep.SignUpEmailCode -> StepLayout(
                step = 3, title = tr("Le code reçu"),
                hint = tr("Tape le code à 6 chiffres envoyé à %1\$s. Il est valable 15 minutes.", current.email),
                onBack = session::back, message = state.message,
                actionTitle = tr("Continuer"), actionEnabled = code.count { it.isDigit() } == 6,
                onAction = { session.continueFromEmailCode(code) },
            ) {
                DinizLineField(code, { code = it }, "123456", focus, kind = LineFieldKind.ONE_TIME_CODE,
                    onDone = { session.continueFromEmailCode(code) })
                TextLink(tr("Renvoyer un code"), enabled = !state.isSending, onClick = session::sendEmailCode)
            }
            OnboardingStep.SignUpPassword -> StepLayout(
                step = STEP_COUNT, title = tr("Crée ton mot de passe"),
                hint = tr("Il protège ton compte et te permet de te reconnecter sur un autre téléphone."),
                onBack = session::back, message = state.message,
                actionTitle = if (state.isSending) tr("Création…") else tr("Créer mon compte"),
                actionEnabled = password.length >= PASSWORD_MIN && confirmation == password && !state.isSending,
                onAction = { session.submit(password) },
            ) {
                DinizLineField(password, { password = it }, tr("Mot de passe"), focus, kind = LineFieldKind.PASSWORD,
                    onDone = { runCatching { confirmationFocus.requestFocus() } })
                PasswordStrength(password)
                DinizLineField(confirmation, { confirmation = it }, tr("Confirme le mot de passe"), confirmationFocus,
                    kind = LineFieldKind.PASSWORD,
                    onDone = { if (password.length >= PASSWORD_MIN && confirmation == password && !state.isSending) session.submit(password) })
                if (confirmation.isNotEmpty() && confirmation != password) {
                    BasicText(tr("Les deux mots de passe ne sont pas identiques."), style = DinizTextStyles.ui(DinizFontSize.body).copy(color = DinizTheme.colors.textSecondary))
                }
                TermsLine()
            }
            OnboardingStep.LogInHandle -> StepLayout(
                step = null, title = tr("Ton identifiant"), hint = tr("Celui que tu as choisi à l'inscription."),
                onBack = session::back, message = state.message,
                actionTitle = if (state.isSending) tr("Recherche…") else tr("Continuer"),
                actionEnabled = state.normalizedHandle.isNotEmpty() && !state.isSending,
                onAction = session::continueFromHandle,
            ) {
                DinizLineField(state.handle, session::updateHandle, tr("identifiant"), focus, prefix = "@",
                    kind = LineFieldKind.USERNAME, onDone = session::continueFromHandle)
            }
            is OnboardingStep.LogInPassword -> StepLayout(
                step = null, title = tr("Bon retour, %1\$s", firstName(current.displayName)), hint = "@${state.normalizedHandle}",
                onBack = session::back, message = state.message,
                actionTitle = if (state.isSending) tr("Connexion…") else tr("Me connecter"),
                actionEnabled = password.isNotEmpty() && !state.isSending,
                onAction = { session.submit(password) },
                avatar = initials(current.displayName),
            ) {
                DinizLineField(password, { password = it }, tr("Mot de passe"), focus, kind = LineFieldKind.PASSWORD,
                    onDone = { if (password.isNotEmpty()) session.submit(password) })
                TextLink(tr("Mot de passe oublié ?"), onClick = session::forgotPassword)
            }
            is OnboardingStep.Recover -> StepLayout(
                step = null, title = tr("Mot de passe oublié"),
                hint = tr("Tape un de tes codes de secours, puis ton nouveau mot de passe. Tes autres appareils seront déconnectés."),
                onBack = session::back, message = state.message,
                actionTitle = if (state.isSending) tr("Connexion…") else tr("Changer et me connecter"),
                actionEnabled = code.count { it.isLetterOrDigit() } >= 8 && password.length >= PASSWORD_MIN && !state.isSending,
                onAction = { session.recover(code, password) },
                avatar = initials(current.displayName),
            ) {
                DinizLineField(code, { code = it }, tr("Code de secours"), focus, kind = LineFieldKind.CODE)
                DinizLineField(password, { password = it }, tr("Nouveau mot de passe"), remember { FocusRequester() },
                    kind = LineFieldKind.PASSWORD)
                PasswordStrength(password)
                TextLink(tr("Plutôt recevoir un code par e-mail"), enabled = !state.isSending, onClick = session::recoverByEmail)
            }
            is OnboardingStep.RecoverByEmail -> StepLayout(
                step = null, title = tr("Mot de passe oublié"),
                hint = tr("Si ton compte a une adresse e-mail vérifiée, un code à 6 chiffres vient d'y partir. Tape-le, puis ton nouveau mot de passe. Tes autres appareils seront déconnectés."),
                onBack = session::back, message = state.message,
                actionTitle = if (state.isSending) tr("Connexion…") else tr("Changer et me connecter"),
                actionEnabled = code.count { it.isDigit() } == 6 && password.length >= PASSWORD_MIN && !state.isSending,
                onAction = { session.recoverWithEmailCode(code, password) },
                avatar = initials(current.displayName),
            ) {
                DinizLineField(code, { code = it }, tr("Code reçu par e-mail"), focus, kind = LineFieldKind.ONE_TIME_CODE)
                DinizLineField(password, { password = it }, tr("Nouveau mot de passe"), remember { FocusRequester() },
                    kind = LineFieldKind.PASSWORD)
                PasswordStrength(password)
            }
            is OnboardingStep.RecoveryCodes -> StepLayout(
                step = null, title = tr("Tes codes de secours"),
                hint = tr("Si tu oublies ton mot de passe, un de ces codes te permet d'en choisir un nouveau. Chacun ne sert qu'une fois. Garde-les hors de l'app : une note, une photo, un papier."),
                onBack = null, message = null,
                actionTitle = tr("C'est noté"), actionEnabled = true, onAction = session::codesKept,
            ) {
                RecoveryCodesGrid(current.codes)
            }
        }
    }
}

@Composable
private fun Welcome(message: String?, onStart: (AuthMode) -> Unit) {
    val colors = DinizTheme.colors
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(DinizSpacing.md),
        modifier = Modifier.fillMaxSize().padding(horizontal = DinizSpacing.xl).padding(bottom = DinizSpacing.xl),
    ) {
        Spacer(Modifier.weight(1f))
        Image(painterResource(DesignR.drawable.lion_aube), contentDescription = null, modifier = Modifier.size(120.dp))
        BasicText(
            "Diniz",
            style = DinizTextStyles.ui(DinizFontSize.display, FontWeight.Bold).copy(color = colors.textPrimary, letterSpacing = 4.sp),
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.weight(1f))
        if (message != null) {
            BasicText(message, style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.auraText, textAlign = TextAlign.Center))
        }
        PillButton(tr("Créer un compte"), filled = true) { onStart(AuthMode.SIGN_UP) }
        PillButton(tr("J'ai déjà un compte"), filled = false) { onStart(AuthMode.LOG_IN) }
    }
}

@Composable
private fun HandleStatusLine(status: HandleStatus, refusal: String) {
    val colors = DinizTheme.colors
    val (text, tone) = when (status) {
        HandleStatus.IDLE -> return
        HandleStatus.CHECKING -> tr("Vérification…") to colors.textMuted
        HandleStatus.AVAILABLE -> "✓ " + tr("Disponible") to colors.textPrimary
        HandleStatus.TAKEN -> tr("Déjà pris. Essaie une variante.") to colors.auraText
        HandleStatus.INVALID -> tr("3 à 30 caractères : a-z, 0-9, _ et .") to colors.auraText
        HandleStatus.REFUSED -> refusal to colors.auraText
        HandleStatus.UNREACHABLE -> tr("Le serveur est injoignable.") to colors.auraText
    }
    BasicText(text, style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.Medium).copy(color = tone))
}

/**
 * Mise en page d'une étape : retour, avancement, grand titre, aide, contenu, bouton en bas. Le haut défile (un petit
 * écran, une grande police, le clavier ouvert) ; le bouton reste en bas, au-dessus du clavier : c'est lui qui valide
 * quand le clavier n'a pas de touche Retour (le pavé numérique du code).
 */
@Composable
private fun StepLayout(
    step: Int?,
    title: String,
    hint: String,
    /** null : pas de retour (le compte vient d'être créé). */
    onBack: (() -> Unit)?,
    message: String?,
    actionTitle: String,
    actionEnabled: Boolean,
    onAction: () -> Unit,
    avatar: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = DinizTheme.colors
    Column(modifier = Modifier.fillMaxSize().padding(horizontal = DinizSpacing.xl).padding(bottom = DinizSpacing.lg)) {
      Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = DinizSpacing.xl)) {
        if (onBack != null) {
            Box(
                contentAlignment = Alignment.CenterStart,
                modifier = Modifier
                    .size(44.dp)
                    .clickable(role = Role.Button, onClick = onBack)
                    .semantics { contentDescription = tr("Retour") },
            ) {
                Image(
                    rememberVectorPainter(Icons.AutoMirrored.Filled.ArrowBack), contentDescription = null,
                    colorFilter = ColorFilter.tint(colors.textPrimary), modifier = Modifier.size(24.dp),
                )
            }
        } else {
            Spacer(Modifier.size(44.dp))
        }
        if (step != null) {
            StepProgress(step, STEP_COUNT, Modifier.padding(top = DinizSpacing.sm))
            BasicText(
                tr("ÉTAPE %1\$s SUR %2\$s", step, STEP_COUNT),
                style = DinizTextStyles.ui(DinizFontSize.label, FontWeight.Medium).copy(color = colors.textMuted, letterSpacing = 2.sp),
                modifier = Modifier.padding(top = DinizSpacing.xl),
            )
        }
        if (avatar != null) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.padding(top = DinizSpacing.xl).size(56.dp).background(colors.textPrimary, CircleShape),
            ) {
                BasicText(avatar, style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = colors.onPrimary))
            }
        }
        BasicText(
            title,
            style = DinizTextStyles.ui(DinizFontSize.title, FontWeight.Bold).copy(color = colors.textPrimary, letterSpacing = (-0.8).sp),
            modifier = Modifier.padding(top = DinizSpacing.sm).semantics { heading() },
        )
        BasicText(
            hint,
            style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textSecondary),
            modifier = Modifier.padding(top = DinizSpacing.xs),
        )
        Column(
            verticalArrangement = Arrangement.spacedBy(DinizSpacing.md),
            modifier = Modifier.padding(top = DinizSpacing.xxl),
            content = content,
        )
        if (message != null) {
            BasicText(
                message,
                style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.auraText),
                modifier = Modifier.padding(top = DinizSpacing.md),
            )
        }
      }
        PillButton(actionTitle, filled = true, enabled = actionEnabled, onClick = onAction)
    }
}

@Composable
private fun PillButton(title: String, filled: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    val colors = DinizTheme.colors
    val shape = CircleShape
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .alpha(if (enabled) 1f else 0.35f)
            .then(if (filled) Modifier.background(colors.textPrimary, shape) else Modifier.border(1.dp, colors.border, shape))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
    ) {
        BasicText(
            title,
            style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold)
                .copy(color = if (filled) colors.onPrimary else colors.textPrimary),
        )
    }
}

/** Un lien discret sous les champs (« Mot de passe oublié ? », « Renvoyer un code »…). */
@Composable
private fun TextLink(title: String, enabled: Boolean = true, onClick: () -> Unit) {
    BasicText(
        title,
        style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.Medium).copy(color = DinizTheme.colors.textSecondary),
        modifier = Modifier.heightIn(min = 44.dp).alpha(if (enabled) 1f else 0.35f)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(vertical = DinizSpacing.sm),
    )
}

/** L'inscription en quatre étapes : identifiant, nom, adresse e-mail, mot de passe. */
private const val STEP_COUNT = 4

private fun firstName(name: String) = name.split(" ").firstOrNull { it.isNotBlank() } ?: name

private fun initials(name: String): String {
    val letters = name.split(" ").filter { it.isNotBlank() }.take(2).map { it.first() }
    return if (letters.isEmpty()) "·" else letters.joinToString("").uppercase()
}


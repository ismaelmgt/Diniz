package app.diniz.feature.profile

import androidx.lifecycle.ViewModel
import app.diniz.core.domain.tr
import androidx.lifecycle.viewModelScope
import app.diniz.core.domain.Account
import app.diniz.core.domain.CheckHandle
import app.diniz.core.domain.DinizFailure
import app.diniz.core.domain.LoadCurrentAccount
import app.diniz.core.domain.LogIn
import app.diniz.core.domain.LogOut
import app.diniz.core.domain.ManageEmail
import app.diniz.core.domain.SessionEvents
import app.diniz.core.designsystem.theme.DinizPreferences
import app.diniz.core.domain.RecoverAccount
import app.diniz.core.domain.SignUp
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/** Écran d'accueil : création de compte ou connexion. */
enum class AuthMode { SIGN_UP, LOG_IN }

/** Étapes du parcours d'accueil : une question par écran. */
sealed interface OnboardingStep {
    data object Welcome : OnboardingStep
    data object SignUpHandle : OnboardingStep
    data object SignUpName : OnboardingStep
    data object SignUpEmail : OnboardingStep
    /** Le code à 6 chiffres envoyé sur l'adresse. */
    data class SignUpEmailCode(val email: String) : OnboardingStep
    data object SignUpPassword : OnboardingStep
    data object LogInHandle : OnboardingStep
    /** Le compte est reconnu : on salue la personne par son nom. */
    data class LogInPassword(val displayName: String) : OnboardingStep
    /** Mot de passe oublié : un code de secours et un nouveau mot de passe. */
    data class Recover(val displayName: String) : OnboardingStep
    /** Mot de passe oublié, par e-mail : le code reçu sur l'adresse du compte et un nouveau mot de passe. */
    data class RecoverByEmail(val displayName: String) : OnboardingStep
    /** Le compte vient d'être créé : ses codes de secours, montrés une seule fois, avant d'entrer. */
    data class RecoveryCodes(val codes: List<String>, val account: Account) : OnboardingStep
}

/** État de l'identifiant saisi à l'inscription, vérifié pendant la frappe. */
enum class HandleStatus {
    IDLE, CHECKING, AVAILABLE, TAKEN, INVALID, UNREACHABLE,
    /** Un nom que la charte refuse, ou réservé à l'équipe : la raison est dans [SessionState.handleRefusal]. */
    REFUSED,
}

sealed interface SessionStatus {
    /** Vérification du jeton enregistré, au lancement. */
    data object Checking : SessionStatus
    data object SignedOut : SessionStatus
    data class SignedIn(val account: Account) : SessionStatus
}

data class SessionState(
    val status: SessionStatus = SessionStatus.Checking,
    val step: OnboardingStep = OnboardingStep.Welcome,
    val handle: String = "",
    val displayName: String = "",
    val email: String = "",
    val handleStatus: HandleStatus = HandleStatus.IDLE,
    /** La raison d'un nom refusé, telle que le serveur la donne ; vide sinon. */
    val handleRefusal: String = "",
    val isSending: Boolean = false,
    val message: String? = null,
    /** Au lancement, le serveur ne répond pas : l'écran de chargement le dit, et l'app réessaie seule. */
    val isUnreachable: Boolean = false,
) {
    /** Identifiant normalisé (minuscules, sans « @ » ni espaces autour). */
    val normalizedHandle: String get() = handle.trim().lowercase().replace("@", "")
}

private val UNREACHABLE: String get() = tr("Le serveur est injoignable. Réessaie dans un instant.")

/** Session de l'app : sans compte connecté, seul le parcours d'accueil est accessible. */
@HiltViewModel
class SessionViewModel @Inject constructor(
    private val loadCurrentAccount: LoadCurrentAccount,
    private val signUp: SignUp,
    private val logIn: LogIn,
    private val checkHandle: CheckHandle,
    private val recoverAccount: RecoverAccount,
    private val logOut: LogOut,
    private val manageEmail: ManageEmail,
) : ViewModel() {
    private val _state = MutableStateFlow(SessionState())
    val state: StateFlow<SessionState> = _state.asStateFlow()
    private var checking: Job? = null
    /** Le code reçu par e-mail à l'inscription, vérifié par le serveur à la création du compte. */
    private var emailCode = ""

    init {
        // Le serveur ne reconnaît plus la session (compte supprimé depuis un autre téléphone, base remise à zéro,
        // déconnexion à distance) : le jeton est oublié et l'app revient à l'accueil, quel que soit l'écran ouvert.
        viewModelScope.launch {
            SessionEvents.sessionLost.collect {
                if (_state.value.status is SessionStatus.SignedIn) {
                    runCatching { logOut() }
                    DinizPreferences.updateAuraHintDismissed(false)
                    signedOut()
                }
            }
        }
        // Le compte enregistré sur ce téléphone, vérifié auprès du serveur. Serveur injoignable (premier lancement lent,
        // réseau coupé) : on reste sur l'écran de chargement et on réessaie, de plus en plus espacé (2, 4, 8, puis
        // toutes les 15 s) ; jamais d'entrée sans compte vérifié, et jamais l'écran de connexion à qui est connecté.
        viewModelScope.launch {
            var wait = 2_000L
            while (true) {
                try {
                    // 10 s par essai au plus : une adresse qui ne répond pas ne fait pas attendre le délai du réseau.
                    val account = withTimeout(10_000) { loadCurrentAccount() }
                    _state.update {
                        it.copy(status = account?.let(SessionStatus::SignedIn) ?: SessionStatus.SignedOut, isUnreachable = false)
                    }
                    return@launch
                } catch (_: DinizFailure) {
                    _state.update { it.copy(isUnreachable = true) }
                } catch (_: TimeoutCancellationException) {
                    _state.update { it.copy(isUnreachable = true) }
                }
                delay(wait)
                wait = (wait * 2).coerceAtMost(15_000L)
            }
        }
    }

    fun start(mode: AuthMode) {
        _state.update {
            it.copy(message = null, step = if (mode == AuthMode.SIGN_UP) OnboardingStep.SignUpHandle else OnboardingStep.LogInHandle)
        }
        if (mode == AuthMode.SIGN_UP && _state.value.handle.isNotEmpty()) scheduleHandleCheck()
    }

    fun back() = _state.update {
        val previous = when (it.step) {
            OnboardingStep.Welcome, OnboardingStep.SignUpHandle, OnboardingStep.LogInHandle -> OnboardingStep.Welcome
            OnboardingStep.SignUpName -> OnboardingStep.SignUpHandle
            OnboardingStep.SignUpEmail -> OnboardingStep.SignUpName
            is OnboardingStep.SignUpEmailCode -> OnboardingStep.SignUpEmail
            OnboardingStep.SignUpPassword -> OnboardingStep.SignUpEmail
            is OnboardingStep.LogInPassword -> OnboardingStep.LogInHandle
            is OnboardingStep.Recover -> OnboardingStep.LogInPassword((it.step as OnboardingStep.Recover).displayName)
            is OnboardingStep.RecoverByEmail -> OnboardingStep.LogInPassword((it.step as OnboardingStep.RecoverByEmail).displayName)
            is OnboardingStep.RecoveryCodes -> it.step // le compte existe déjà : on ne revient pas en arrière
        }
        it.copy(step = previous, message = null)
    }

    /** « Mot de passe oublié ? » depuis l'écran du mot de passe. */
    fun forgotPassword() = _state.update {
        val step = it.step as? OnboardingStep.LogInPassword ?: return@update it
        it.copy(step = OnboardingStep.Recover(step.displayName), message = null)
    }

    /** Les codes de secours sont gardés : on entre dans l'app. */
    fun codesKept() = _state.update {
        val step = it.step as? OnboardingStep.RecoveryCodes ?: return@update it
        emailCode = ""
        SessionState(status = SessionStatus.SignedIn(step.account))
    }

    /** Se reconnecter avec un code de secours et un nouveau mot de passe. */
    fun recover(code: String, newPassword: String) {
        val current = _state.value
        if (current.isSending) return
        _state.update { it.copy(isSending = true) }
        viewModelScope.launch {
            try {
                val account = recoverAccount(current.normalizedHandle, code, newPassword)
                _state.update { SessionState(status = SessionStatus.SignedIn(account)) }
            } catch (failure: DinizFailure.Rejected) {
                _state.update { it.copy(message = failure.reason) }
            } catch (_: DinizFailure) {
                _state.update { it.copy(message = UNREACHABLE) }
            } finally {
                _state.update { it.copy(isSending = false) }
            }
        }
    }

    fun updateHandle(value: String) {
        if (value == _state.value.handle) return
        _state.update { it.copy(handle = value) }
        if (_state.value.step == OnboardingStep.SignUpHandle) scheduleHandleCheck()
    }

    fun updateDisplayName(value: String) = _state.update { it.copy(displayName = value) }

    fun updateEmail(value: String) = _state.update { it.copy(email = value) }

    fun continueFromHandle() {
        val current = _state.value
        _state.update { it.copy(message = null) }
        if (current.step == OnboardingStep.SignUpHandle) {
            if (current.handleStatus == HandleStatus.AVAILABLE) _state.update { it.copy(step = OnboardingStep.SignUpName) }
            return
        }
        if (current.isSending || current.normalizedHandle.isEmpty()) return
        _state.update { it.copy(isSending = true) }
        viewModelScope.launch {
            try {
                val check = checkHandle(current.normalizedHandle)
                _state.update {
                    if (check.isValid && !check.isAvailable) {
                        it.copy(step = OnboardingStep.LogInPassword(check.displayName))
                    } else {
                        it.copy(message = tr("Aucun compte avec cet identifiant."))
                    }
                }
            } catch (_: DinizFailure) {
                _state.update { it.copy(message = UNREACHABLE) }
            } finally {
                _state.update { it.copy(isSending = false) }
            }
        }
    }

    fun continueFromName() {
        if (_state.value.displayName.isBlank()) return
        _state.update { it.copy(step = OnboardingStep.SignUpEmail) }
    }

    /** L'adresse e-mail : un code à 6 chiffres part dessus (aussi « Renvoyer un code »). */
    fun sendEmailCode() {
        val current = _state.value
        if (current.isSending) return
        val address = current.email.trim()
        _state.update { it.copy(isSending = true) }
        viewModelScope.launch {
            try {
                manageEmail.sendSignupCode(address)
                _state.update { it.copy(message = null, step = OnboardingStep.SignUpEmailCode(address)) }
            } catch (failure: DinizFailure.Rejected) {
                _state.update { it.copy(message = failure.reason) }
            } catch (_: DinizFailure) {
                _state.update { it.copy(message = UNREACHABLE) }
            } finally {
                _state.update { it.copy(isSending = false) }
            }
        }
    }

    /** Le code reçu : le serveur le vérifie à la création du compte (après le mot de passe). */
    fun continueFromEmailCode(code: String) {
        emailCode = code.filter { it.isDigit() }
        if (emailCode.length != 6) return
        _state.update { it.copy(message = null, step = OnboardingStep.SignUpPassword) }
    }

    /** Mot de passe oublié : recevoir un code sur l'adresse du compte. */
    fun recoverByEmail() {
        val current = _state.value
        val step = current.step as? OnboardingStep.Recover ?: return
        if (current.isSending) return
        _state.update { it.copy(isSending = true) }
        viewModelScope.launch {
            try {
                manageEmail.sendRecoveryCode(current.normalizedHandle)
                _state.update { it.copy(message = null, step = OnboardingStep.RecoverByEmail(step.displayName)) }
            } catch (failure: DinizFailure.Rejected) {
                _state.update { it.copy(message = failure.reason) }
            } catch (_: DinizFailure) {
                _state.update { it.copy(message = UNREACHABLE) }
            } finally {
                _state.update { it.copy(isSending = false) }
            }
        }
    }

    /** Se reconnecter avec le code reçu par e-mail et un nouveau mot de passe. */
    fun recoverWithEmailCode(code: String, newPassword: String) {
        val current = _state.value
        if (current.isSending) return
        _state.update { it.copy(isSending = true) }
        viewModelScope.launch {
            try {
                val account = manageEmail.recover(current.normalizedHandle, code, newPassword)
                _state.update { SessionState(status = SessionStatus.SignedIn(account)) }
            } catch (failure: DinizFailure.Rejected) {
                _state.update { it.copy(message = failure.reason) }
            } catch (_: DinizFailure) {
                _state.update { it.copy(message = UNREACHABLE) }
            } finally {
                _state.update { it.copy(isSending = false) }
            }
        }
    }

    fun submit(password: String) {
        val current = _state.value
        if (current.isSending) return
        _state.update { it.copy(isSending = true) }
        viewModelScope.launch {
            try {
                if (current.step is OnboardingStep.LogInPassword) {
                    val account = logIn(current.normalizedHandle, password)
                    _state.update { SessionState(status = SessionStatus.SignedIn(account)) }
                } else {
                    val created = signUp(current.normalizedHandle, current.displayName.trim(), password, current.email.trim(), emailCode)
                    // Les codes de secours d'abord, une seule fois ; on entre en les ayant gardés.
                    _state.update {
                        if (created.recoveryCodes.isEmpty()) {
                            emailCode = ""
                            SessionState(status = SessionStatus.SignedIn(created.account))
                        } else {
                            it.copy(step = OnboardingStep.RecoveryCodes(created.recoveryCodes, created.account), message = null)
                        }
                    }
                }
            } catch (failure: DinizFailure.Rejected) {
                _state.update { it.copy(message = failure.reason) }
            } catch (_: DinizFailure) {
                _state.update { it.copy(message = UNREACHABLE) }
            } finally {
                _state.update { it.copy(isSending = false) }
            }
        }
    }

    /** Appelé par le Profil après la déconnexion : retour à l'accueil. */
    fun signedOut() {
        checking?.cancel()
        emailCode = ""
        _state.update { SessionState(status = SessionStatus.SignedOut) }
    }

    /** Vérifie l'identifiant après une courte pause de frappe (pas une requête par lettre). */
    private fun scheduleHandleCheck() {
        checking?.cancel()
        val candidate = _state.value.normalizedHandle
        if (candidate.isEmpty()) {
            _state.update { it.copy(handleStatus = HandleStatus.IDLE) }
            return
        }
        _state.update { it.copy(handleStatus = HandleStatus.CHECKING) }
        checking = viewModelScope.launch {
            delay(350)
            var refusal = ""
            val status = try {
                val check = checkHandle(candidate)
                refusal = check.refusal
                when {
                    check.refusal.isNotEmpty() -> HandleStatus.REFUSED
                    !check.isValid -> HandleStatus.INVALID
                    check.isAvailable -> HandleStatus.AVAILABLE
                    else -> HandleStatus.TAKEN
                }
            } catch (_: DinizFailure) {
                HandleStatus.UNREACHABLE
            }
            if (candidate == _state.value.normalizedHandle) _state.update { it.copy(handleStatus = status, handleRefusal = refusal) }
        }
    }
}

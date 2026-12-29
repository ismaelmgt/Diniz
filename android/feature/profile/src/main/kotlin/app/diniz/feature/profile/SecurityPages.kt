package app.diniz.feature.profile

import android.content.ClipData
import android.content.ClipboardManager
import android.text.format.DateUtils
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Support
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.diniz.core.designsystem.component.DinizLineField
import app.diniz.core.designsystem.component.DinizLoadFailure
import app.diniz.core.designsystem.component.LineFieldKind
import app.diniz.core.designsystem.component.DinizPrimaryButton
import app.diniz.core.designsystem.i18n.DinizFixedLayout
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizRadius
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.DeviceSession
import app.diniz.core.domain.DinizFailure
import app.diniz.core.domain.LoadState
import app.diniz.core.domain.ManageEmail
import app.diniz.core.domain.ManageSecurity
import app.diniz.core.domain.tr
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SecurityState(
    val sessions: List<DeviceSession> = emptyList(),
    val loadState: LoadState = LoadState.IDLE,
    /** Les codes tout juste créés, montrés une seule fois ; null hors de ce moment. */
    val newCodes: List<String>? = null,
    /** Codes restants connus ici après en avoir créé (le compte, lui, se relit au prochain chargement). */
    val codesLeft: Int? = null,
    val isSending: Boolean = false,
    /** Ce qui n'a pas marché, dit dans sa section : l'adresse e-mail, les appareils, les codes de secours. */
    val emailMessage: String? = null,
    val devicesMessage: String? = null,
    val codesMessage: String? = null,
    /** L'adresse qu'un code attend de confirmer ; null hors de ce moment. */
    val pendingEmail: String? = null,
    /** L'adresse confirmée ici (le compte, lui, se relit au prochain chargement). */
    val confirmedEmail: String? = null,
)

/** Paramètres → Sécurité : mon adresse e-mail, mes appareils connectés et mes codes de secours. */
@HiltViewModel
class SecurityViewModel @Inject constructor(
    private val manage: ManageSecurity,
    private val email: ManageEmail,
) : ViewModel() {
    private val _state = MutableStateFlow(SecurityState())
    val state: StateFlow<SecurityState> = _state.asStateFlow()

    /** Un code part sur la nouvelle adresse. */
    fun sendEmailCode(address: String) {
        if (_state.value.isSending) return
        val trimmed = address.trim()
        _state.update { it.copy(isSending = true) }
        viewModelScope.launch {
            try {
                email.sendChangeCode(trimmed)
                _state.update { it.copy(pendingEmail = trimmed.lowercase(), emailMessage = null) }
            } catch (failure: DinizFailure.Rejected) {
                _state.update { it.copy(emailMessage = failure.reason) }
            } catch (_: DinizFailure) {
                _state.update { it.copy(emailMessage = tr("Le serveur est injoignable. Réessaie dans un instant.")) }
            } finally {
                _state.update { it.copy(isSending = false) }
            }
        }
    }

    /** Le code reçu : l'adresse devient celle du compte ; [onConfirmed] referme la page. */
    fun confirmEmail(code: String, onConfirmed: () -> Unit) {
        val pending = _state.value.pendingEmail ?: return
        if (_state.value.isSending) return
        _state.update { it.copy(isSending = true) }
        viewModelScope.launch {
            try {
                email.confirm(code)
                _state.update { it.copy(confirmedEmail = pending, pendingEmail = null, emailMessage = null) }
                onConfirmed()
            } catch (failure: DinizFailure.Rejected) {
                _state.update { it.copy(emailMessage = failure.reason) }
            } catch (_: DinizFailure) {
                _state.update { it.copy(emailMessage = tr("Le serveur est injoignable. Réessaie dans un instant.")) }
            } finally {
                _state.update { it.copy(isSending = false) }
            }
        }
    }

    /** Recommencer avec une autre adresse. */
    fun cancelEmailChange() = _state.update { it.copy(pendingEmail = null, emailMessage = null) }

    fun loadSessions() {
        if (_state.value.sessions.isEmpty()) _state.update { it.copy(loadState = LoadState.LOADING) }
        viewModelScope.launch {
            try {
                val sessions = manage.sessions()
                _state.update { it.copy(sessions = sessions, loadState = LoadState.LOADED) }
            } catch (_: DinizFailure) {
                _state.update { it.copy(loadState = LoadState.FAILED) }
            }
        }
    }

    /** Déconnecter un appareil : il quitte la liste tout de suite, revient si le serveur refuse. */
    fun end(id: String) {
        val before = _state.value.sessions
        _state.update { it.copy(sessions = it.sessions.filterNot { s -> s.id == id }, devicesMessage = null) }
        viewModelScope.launch {
            try {
                manage.endSession(id)
            } catch (_: DinizFailure) {
                _state.update {
                    it.copy(sessions = before, devicesMessage = tr("L'appareil n'a pas pu être déconnecté. Réessaie dans un instant."))
                }
            }
        }
    }

    /** De nouveaux codes de secours ; les anciens ne valent plus. */
    fun makeCodes() {
        if (_state.value.isSending) return
        _state.update { it.copy(isSending = true) }
        viewModelScope.launch {
            try {
                val codes = manage.newRecoveryCodes()
                _state.update { it.copy(newCodes = codes, codesLeft = codes.size, codesMessage = null) }
            } catch (_: DinizFailure) {
                _state.update { it.copy(codesMessage = tr("Les codes n'ont pas pu être créés. Réessaie dans un instant.")) }
            } finally {
                _state.update { it.copy(isSending = false) }
            }
        }
    }

    /** Les codes sont gardés : ils ne s'affichent plus. */
    fun codesSeen() = _state.update { it.copy(newCodes = null) }
}

/** Les deux lignes de la page Sécurité : les codes de secours, puis les appareils connectés. */
@Composable
internal fun SecurityExtras(state: SecurityState, codesLeft: Int, onOpenCodes: () -> Unit, onLoad: () -> Unit, onEnd: (String) -> Unit) {
    val colors = DinizTheme.colors
    SettingsRow(
        Icons.Outlined.Support, tr("Codes de secours"),
        if (codesLeft > 0) tr("Encore %1\$s sur 10, pour un mot de passe oublié", codesLeft)
        else tr("À créer : sans eux, un mot de passe oublié ferme le compte"),
        alert = codesLeft == 0,
        onClick = onOpenCodes,
    )
    SettingsHeader(tr("APPAREILS CONNECTÉS"))
    LaunchedEffect(Unit) { onLoad() }
    when (state.loadState) {
        LoadState.FAILED -> DinizLoadFailure(tr("Impossible de charger tes appareils"), onRetry = onLoad, modifier = Modifier.height(180.dp))
        LoadState.LOADED -> state.sessions.forEach { DeviceRow(it, onEnd) }
        else -> BasicText(
            tr("Chargement…"), style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textMuted),
            modifier = Modifier.padding(vertical = DinizSpacing.md),
        )
    }
    state.devicesMessage?.let {
        BasicText(it, style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.auraText), modifier = Modifier.padding(top = DinizSpacing.sm))
    }
}

@Composable
private fun DeviceRow(session: DeviceSession, onEnd: (String) -> Unit) {
    val colors = DinizTheme.colors
    Column {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = DinizSpacing.md)) {
            Image(
                rememberVectorPainter(Icons.Outlined.PhoneAndroid), null,
                colorFilter = ColorFilter.tint(colors.textPrimary), modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(DinizSpacing.md))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                BasicText(
                    session.device.ifEmpty { tr("Appareil inconnu") },
                    style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary),
                )
                val ago = DateUtils.getRelativeTimeSpanString(session.lastUsedAt.toEpochMilli()).toString()
                BasicText(
                    if (session.isCurrent) tr("Cet appareil") else tr("Actif %1\$s", ago),
                    style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary),
                )
            }
            if (!session.isCurrent) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.height(32.dp).border(1.dp, colors.border, CircleShape)
                        .clickable(role = Role.Button) { onEnd(session.id) }.padding(horizontal = DinizSpacing.md),
                ) {
                    BasicText(tr("Déconnecter"), style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = colors.textPrimary))
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.border))
    }
}

/** La ligne « Adresse e-mail » de la page Sécurité, entre le mot de passe et les codes de secours. */
@Composable
internal fun EmailRow(email: String, onOpen: () -> Unit) {
    SettingsRow(
        Icons.Outlined.Email, tr("Adresse e-mail"),
        email.ifEmpty { tr("À ajouter : elle te permet de retrouver ton compte") },
        alert = email.isEmpty(),
        onClick = onOpen,
    )
}

/** L'adresse e-mail du compte : l'ajouter ou la changer, vérifiée par un code à 6 chiffres. Elle reste privée. */
@Composable
internal fun EmailPage(
    state: SecurityState,
    current: String,
    onSend: (String) -> Unit,
    onConfirm: (String) -> Unit,
    onChangeAddress: () -> Unit,
) {
    val colors = DinizTheme.colors
    var address by remember { mutableStateOf(current) }
    var code by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val pending = state.pendingEmail
    LaunchedEffect(pending == null) { runCatching { focus.requestFocus() } }
    Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.lg), modifier = Modifier.padding(top = DinizSpacing.lg)) {
        BasicText(
            tr("Elle te permet de retrouver ton compte si tu oublies ton mot de passe. Personne d'autre ne la voit."),
            style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary),
        )
        if (pending != null) {
            val canConfirm = code.count { it.isDigit() } == 6 && !state.isSending
            BasicText(
                tr("Tape le code à 6 chiffres envoyé à %1\$s. Il est valable 15 minutes.", pending),
                style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textPrimary),
            )
            DinizLineField(code, { code = it }, "123456", focus, kind = LineFieldKind.ONE_TIME_CODE,
                onDone = { if (canConfirm) onConfirm(code) })
            DinizPrimaryButton(
                if (state.isSending) tr("Vérification…") else tr("Confirmer"),
                onClick = { onConfirm(code) }, enabled = canConfirm,
            )
            BasicText(
                tr("Changer d'adresse"),
                style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.Medium).copy(color = colors.textSecondary),
                modifier = Modifier.heightIn(min = 44.dp).clickable(role = Role.Button) {
                    code = ""
                    onChangeAddress()
                }.padding(vertical = DinizSpacing.sm),
            )
        } else {
            val canSend = address.contains("@") && address.contains(".") && !state.isSending
            DinizLineField(address, { address = it }, tr("adresse@exemple.fr"), focus, kind = LineFieldKind.EMAIL,
                onDone = { if (canSend) onSend(address) })
            DinizPrimaryButton(
                if (state.isSending) tr("Envoi…") else tr("Recevoir le code"),
                onClick = { onSend(address) }, enabled = canSend,
            )
        }
        state.emailMessage?.let { BasicText(it, style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.auraText)) }
    }
}

/** Codes de secours : à quoi ils servent, et en créer de nouveaux (montrés une seule fois). */
@Composable
internal fun RecoveryCodesPage(state: SecurityState, onMake: () -> Unit, onSeen: () -> Unit) {
    val colors = DinizTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.lg), modifier = Modifier.padding(top = DinizSpacing.lg)) {
        BasicText(
            tr("Si tu oublies ton mot de passe, un code de secours te permet d'en choisir un nouveau, depuis l'écran de connexion. Chacun ne sert qu'une fois. Garde-les hors de l'app : une note, une photo, un papier."),
            style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary),
        )
        val codes = state.newCodes
        if (codes != null) {
            RecoveryCodesGrid(codes)
            DinizPrimaryButton(tr("C'est noté"), onClick = onSeen)
        } else {
            BasicText(
                tr("Créer de nouveaux codes remplace les anciens : ils ne marcheront plus."),
                style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textMuted),
            )
            DinizPrimaryButton(
                if (state.isSending) tr("Création…") else tr("Créer de nouveaux codes"),
                onClick = onMake, enabled = !state.isSending,
            )
        }
        state.codesMessage?.let { BasicText(it, style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.auraText)) }
    }
}

/**
 * Les codes de secours, deux par ligne, en chasse fixe (on les recopie sans se tromper), et « Copier les codes ».
 * Des codes latins : même ordre dans toutes les langues.
 */
@Composable
internal fun RecoveryCodesGrid(codes: List<String>) {
    val colors = DinizTheme.colors
    val context = LocalContext.current
    var copied by remember(codes) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm)) {
        DinizFixedLayout {
            Column(verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm)) {
                codes.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md)) {
                        pair.forEach { code ->
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.weight(1f).heightIn(min = 44.dp)
                                    .background(colors.surface, RoundedCornerShape(DinizRadius.md)),
                            ) {
                                BasicText(
                                    code,
                                    style = DinizTextStyles.ui(19.sp, FontWeight.Medium)
                                        .copy(color = colors.textPrimary, fontFamily = FontFamily.Monospace, textAlign = TextAlign.Center),
                                )
                            }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DinizSpacing.sm),
            modifier = Modifier.heightIn(min = 44.dp).clickable(role = Role.Button) {
                context.getSystemService(ClipboardManager::class.java)
                    ?.setPrimaryClip(ClipData.newPlainText(tr("Codes de secours"), codes.joinToString("\n")))
                copied = true
            },
        ) {
            Image(
                rememberVectorPainter(if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy), null,
                colorFilter = ColorFilter.tint(colors.textPrimary), modifier = Modifier.size(18.dp),
            )
            BasicText(
                if (copied) tr("Codes copiés") else tr("Copier les codes"),
                style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = colors.textPrimary),
            )
        }
    }
}

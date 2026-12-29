package app.diniz.feature.calls

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.CallEnd
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.diniz.core.designsystem.component.DinizAvatar
import app.diniz.core.designsystem.component.DinizConfirmLine
import app.diniz.core.designsystem.component.DinizConfirmPanel
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.VoiceCall
import app.diniz.core.domain.VoiceEnd
import app.diniz.core.domain.VoicePhase
import app.diniz.core.domain.tr
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** Ouvre l'écran de l'appel en cours (sa propre activité, [CallActivity]). */
internal fun openVoiceCallScreen(context: Context) {
    runCatching { context.startActivity(CallActivity.intent(context, Intent.ACTION_VIEW)) }
}

/**
 * L'écran d'un appel audio à deux : la personne, où en est l'appel (« Sonnerie… », la durée), le code de sécurité et
 * les commandes (micro coupé, haut-parleur, raccrocher) ; pour un appel qui arrive, décrocher ou refuser.
 * [answerOnOpen] : ouvert par « Décrocher » de la notification. Il se ferme de lui-même ([onClose]) quand l'appel
 * n'existe plus.
 */
@Composable
internal fun VoiceCallScreen(answerOnOpen: Boolean, onClose: () -> Unit, viewModel: VoiceCallViewModel = hiltViewModel()) {
    val call by viewModel.call.collectAsStateWithLifecycle()
    val gate = rememberCallPermissionGate()
    var answered by rememberSaveable { mutableStateOf(false) }
    // Plus d'appel : l'écran se ferme. Ouvert juste avant que l'appel n'existe (on vient de le lancer), il l'attend un peu.
    LaunchedEffect(Unit) {
        if (withTimeoutOrNull(1_500) { viewModel.call.first { it != null } } != null) viewModel.call.first { it == null }
        onClose()
    }
    LaunchedEffect(call?.phase) {
        if (answerOnOpen && !answered && call?.phase == VoicePhase.RINGING) {
            answered = true
            gate.run(viewModel::answer)
        }
    }
    // « Retour » referme l'écran ; l'appel continue (sa notification y ramène).
    BackHandler(onBack = onClose)
    val current = call ?: return
    CallContent(
        current,
        onAnswer = { gate.run(viewModel::answer) },
        onDecline = viewModel::decline,
        onHangUp = viewModel::hangUp,
        onMute = { viewModel.setMuted(!current.muted) },
        onSpeaker = { viewModel.setSpeaker(!current.speaker) },
    )
}

@Composable
private fun CallContent(
    call: VoiceCall,
    onAnswer: () -> Unit,
    onDecline: () -> Unit,
    onHangUp: () -> Unit,
    onMute: () -> Unit,
    onSpeaker: () -> Unit,
) {
    val colors = DinizTheme.colors
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxSize().background(colors.background).statusBarsPadding().navigationBarsPadding()
            .padding(horizontal = DinizSpacing.xl),
    ) {
        Spacer(Modifier.weight(0.6f))
        DinizAvatar(call.peer.avatarUrl, call.peer.displayName, 112.dp)
        Spacer(Modifier.height(DinizSpacing.xl))
        BasicText(
            call.peer.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = DinizTextStyles.ui(26.sp, FontWeight.Bold).copy(color = colors.textPrimary, letterSpacing = (-0.4).sp, textAlign = TextAlign.Center),
        )
        Spacer(Modifier.height(6.dp))
        CallStatus(call)
        val code = call.securityCode
        // Le cachet : dès que la clé de l'appel est faite des deux côtés, l'appel est chiffré de bout en bout.
        if (code != null && (call.phase == VoicePhase.CONNECTING || call.phase == VoicePhase.ACTIVE)) {
            Spacer(Modifier.height(DinizSpacing.lg))
            EncryptionSeal()
        }
        Spacer(Modifier.weight(1f))
        if (code != null && (call.phase == VoicePhase.CONNECTING || call.phase == VoicePhase.ACTIVE)) SecurityCode(code)
        Spacer(Modifier.weight(1f))
        when (call.phase) {
            VoicePhase.RINGING -> Row(horizontalArrangement = Arrangement.spacedBy(72.dp)) {
                RoundAction(Icons.Outlined.CallEnd, tr("Refuser"), background = colors.live, tint = Color.White, onClick = onDecline)
                RoundAction(Icons.Outlined.Call, tr("Décrocher"), background = colors.textPrimary, tint = colors.onPrimary, onClick = onAnswer)
            }
            VoicePhase.ENDED -> Spacer(Modifier.height(96.dp))
            else -> Row(horizontalArrangement = Arrangement.spacedBy(DinizSpacing.xxl)) {
                RoundAction(
                    if (call.muted) Icons.Outlined.MicOff else Icons.Outlined.Mic, tr("Micro"),
                    background = if (call.muted) colors.textPrimary else colors.surfaceRaised,
                    tint = if (call.muted) colors.onPrimary else colors.textPrimary,
                    state = if (call.muted) tr("Coupé") else tr("Ouvert"),
                    onClick = onMute,
                )
                RoundAction(
                    Icons.AutoMirrored.Outlined.VolumeUp, tr("Haut-parleur"),
                    background = if (call.speaker) colors.textPrimary else colors.surfaceRaised,
                    tint = if (call.speaker) colors.onPrimary else colors.textPrimary,
                    state = if (call.speaker) tr("Activé") else tr("Désactivé"),
                    onClick = onSpeaker,
                )
                RoundAction(Icons.Outlined.CallEnd, tr("Raccrocher"), background = colors.live, tint = Color.White, onClick = onHangUp)
            }
        }
        Spacer(Modifier.height(DinizSpacing.xxl * 2))
    }
}

/** Où en est l'appel : « Sonnerie… », la durée, ou comment il s'est terminé. */
@Composable
private fun CallStatus(call: VoiceCall) {
    val colors = DinizTheme.colors
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(call.connectedAt) {
        val start = call.connectedAt ?: return@LaunchedEffect
        while (true) {
            now = SystemClock.elapsedRealtime()
            delay(1_000L - (now - start) % 1_000L)
        }
    }
    val text = when (call.phase) {
        VoicePhase.CALLING -> tr("Sonnerie…")
        VoicePhase.RINGING -> tr("Appel audio")
        VoicePhase.CONNECTING -> tr("Connexion…")
        VoicePhase.ACTIVE -> duration(((now - (call.connectedAt ?: now)) / 1_000L).coerceAtLeast(0L))
        VoicePhase.ENDED -> when (call.end) {
            VoiceEnd.DECLINED -> tr("Appel refusé")
            VoiceEnd.MISSED -> if (call.incoming) tr("Appel manqué") else tr("Pas de réponse")
            VoiceEnd.BUSY -> tr("Déjà en appel")
            VoiceEnd.CANCELED -> tr("Appel annulé")
            VoiceEnd.LOST -> tr("Connexion perdue")
            VoiceEnd.FAILED -> call.failure ?: tr("Appel impossible pour l'instant.")
            VoiceEnd.ENDED, null -> tr("Appel terminé")
        }
    }
    BasicText(
        text,
        style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(
            color = colors.textSecondary, textAlign = TextAlign.Center,
            fontFamily = if (call.phase == VoicePhase.ACTIVE) FontFamily.Monospace else null,
        ),
    )
}

/** Un cachet plein, sous le nom : le chiffrement de bout en bout est actif (clés X25519 + ML-KEM-768). */
@Composable
private fun EncryptionSeal() {
    val colors = DinizTheme.colors
    val label = tr("Appel chiffré de bout en bout, avec une clé post-quantique")
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.background(colors.textPrimary, CircleShape).padding(horizontal = 12.dp, vertical = 6.dp)
            .semantics(mergeDescendants = true) { contentDescription = label },
    ) {
        Image(rememberVectorPainter(Icons.Filled.Lock), null, colorFilter = ColorFilter.tint(colors.onPrimary), modifier = Modifier.size(12.dp))
        BasicText(
            tr("Chiffré de bout en bout · post-quantique"), maxLines = 1,
            style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.SemiBold).copy(color = colors.onPrimary),
        )
    }
}

/** Le code de sécurité, à comparer de vive voix : le même chez les deux, l'appel est chiffré de bout en bout. */
@Composable
private fun SecurityCode(code: String) {
    val colors = DinizTheme.colors
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm),
        modifier = Modifier.widthIn(max = 340.dp).fillMaxWidth().background(colors.surface, RoundedCornerShape(20.dp))
            .padding(horizontal = DinizSpacing.lg, vertical = DinizSpacing.lg)
            .semantics(mergeDescendants = true) {},
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Image(rememberVectorPainter(Icons.Outlined.Lock), null, colorFilter = ColorFilter.tint(colors.textSecondary), modifier = Modifier.size(14.dp))
            BasicText(tr("Code de sécurité"), style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.SemiBold).copy(color = colors.textSecondary))
        }
        BasicText(
            code,
            style = DinizTextStyles.ui(30.sp, FontWeight.SemiBold).copy(color = colors.textPrimary, fontFamily = FontFamily.Monospace, letterSpacing = 2.sp),
        )
        BasicText(
            tr("Le même code chez vous deux : l'appel est chiffré de bout en bout."),
            style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary, textAlign = TextAlign.Center),
        )
    }
}

/** Un bouton rond de l'écran d'appel, son nom dessous. */
@Composable
private fun RoundAction(icon: ImageVector, label: String, background: Color, tint: Color, state: String? = null, onClick: () -> Unit) {
    val colors = DinizTheme.colors
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(DinizSpacing.sm)) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(68.dp).background(background, CircleShape).clickable(role = Role.Button, onClick = onClick)
                .semantics {
                    contentDescription = label
                    if (state != null) stateDescription = state
                },
        ) {
            Image(rememberVectorPainter(icon), null, colorFilter = ColorFilter.tint(tint), modifier = Modifier.size(28.dp))
        }
        BasicText(label, style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.Medium).copy(color = colors.textSecondary))
    }
}

/** « 4:07 », « 1:02:45 ». */
private fun duration(seconds: Long): String {
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/**
 * Le micro avant un appel (passer ou décrocher), et dès Android 13 les notifications des appels qui arrivent :
 * expliqués d'abord dans un panneau DINIZ, puis demandés au téléphone. Refusés : un panneau dit où les rendre.
 */
@Stable
class CallPermissionGate internal constructor(private val context: Context) {
    internal var explaining by mutableStateOf(false)
    internal var denied by mutableStateOf(false)
    internal var pending: (() -> Unit)? = null
    internal var request: () -> Unit = {}

    /** [action] tout de suite si le micro est permis ; sinon après l'avoir obtenu. */
    fun run(action: () -> Unit) {
        if (micGranted()) return action()
        pending = action
        explaining = true
    }

    internal fun micGranted() = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
}

@Composable
internal fun rememberCallPermissionGate(): CallPermissionGate {
    val context = LocalContext.current
    val gate = remember { CallPermissionGate(context) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val action = gate.pending
        gate.pending = null
        if (result[Manifest.permission.RECORD_AUDIO] == true || gate.micGranted()) action?.invoke() else gate.denied = true
    }
    gate.request = {
        val asked = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        launcher.launch(asked.toTypedArray())
    }
    if (gate.explaining) {
        DinizConfirmPanel(
            title = tr("Le micro, pour appeler"),
            lines = buildList {
                add(DinizConfirmLine(Icons.Outlined.Mic, tr("Diniz a besoin du micro pour que l'autre t'entende pendant l'appel.")))
                add(DinizConfirmLine(Icons.Outlined.Lock, tr("L'appel est chiffré de bout en bout : il passe d'un téléphone à l'autre, sans que Diniz l'entende.")))
                if (Build.VERSION.SDK_INT >= 33) {
                    add(DinizConfirmLine(Icons.Outlined.Notifications, tr("Les notifications font sonner les appels qui arrivent.")))
                }
            },
            action = tr("Continuer"),
            onConfirm = { gate.request() },
            onDismiss = { gate.explaining = false },
        )
    }
    if (gate.denied) {
        DinizConfirmPanel(
            title = tr("Le micro est désactivé"),
            lines = listOf(DinizConfirmLine(Icons.Outlined.Mic, tr("Autorise le micro pour Diniz dans les réglages du téléphone pour passer ou recevoir un appel."))),
            action = tr("Ouvrir les réglages"),
            onConfirm = {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)) // i18n: schéma technique
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            },
            onDismiss = { gate.denied = false },
        )
    }
    return gate
}

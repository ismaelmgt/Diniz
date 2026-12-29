package app.diniz.feature.live

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import app.diniz.core.designsystem.genese.LocalGenesis
import app.diniz.core.designsystem.genese.StoryFlipIcon
import app.diniz.core.designsystem.genese.StoryTargetSheet
import app.diniz.core.designsystem.component.DinizToggle
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.tr
import app.diniz.core.domain.trPlural
import kotlinx.coroutines.launch

/**
 * Lancer mon direct, comme LiveHostScreen.swift : l'appareil allumé, de quoi il parle, qui le voit (mes abonnés), puis
 * « Lancer le direct ». En direct : le temps écoulé et le nombre de personnes qui regardent, le micro, changer
 * de caméra, « Terminer ». Terminé : sa durée et combien de personnes l'ont regardé, « Le revoir en story », puis OK.
 * Quitter l'écran en direct (retour, l'app fermée) termine le direct.
 */
@Composable
internal fun LiveHostScreen(onClose: () -> Unit) {
    // Un écran neuf à chaque ouverture ; le même après une rotation ; libéré (le direct se termine) quand il se ferme.
    val model: LiveHostViewModel = hiltViewModel(rememberLiveScreenOwner(), key = "direct") // i18n: clé interne
    val context = LocalContext.current
    val activity = LocalActivity.current
    val haptics = LocalHapticFeedback.current
    var isChoosingTarget by remember { mutableStateOf(false) }
    // Mes œuvres en cours, pour « Il parle de… » (les stories de l'app).
    val genesis = LocalGenesis.current
    LaunchedEffect(genesis) { genesis?.loadMine() }

    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        model.prepare(cameraAllowed = granted[Manifest.permission.CAMERA] == true || hasPermission(context, Manifest.permission.CAMERA))
    }
    LaunchedEffect(Unit) {
        val missing = listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO).filterNot { hasPermission(context, it) }
        if (missing.isEmpty()) model.prepare(cameraAllowed = true) else permissions.launch(missing.toTypedArray())
    }
    FullScreen(activity, keepOn = true)
    // En arrière-plan, le micro et l'appareil se coupent ; ils reprennent au retour (une rotation ne compte pas).
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, model) {
        val observer = LifecycleEventObserver { _, event ->
            if (activity?.isChangingConfigurations == true) return@LifecycleEventObserver
            when (event) {
                Lifecycle.Event.ON_STOP -> model.pause()
                Lifecycle.Event.ON_START -> model.resume()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val close = {
        model.leaveScreen()
        onClose()
    }
    BackHandler {
        when (model.phase) {
            is LiveHostViewModel.Phase.Live -> model.finish()
            is LiveHostViewModel.Phase.Ended -> { model.done(); onClose() }
            else -> close()
        }
    }

    DinizTheme(darkTheme = true) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            when (val phase = model.phase) {
                is LiveHostViewModel.Phase.Ended -> Ended(model, phase) { model.done(); onClose() }
                else -> {
                    Picture(model)
                    Shade()
                    Column(
                        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = DinizSpacing.xl),
                    ) {
                        TopBar(model, phase, onCancel = close)
                        Spacer(Modifier.weight(1f))
                        model.notice?.let { Notice(it) }
                        if (phase is LiveHostViewModel.Phase.Live) LiveControls(model)
                        else PrepareControls(model, phase, canChoose = genesis != null, onChoose = { isChoosingTarget = true }) {
                            model.launch { haptics.performHapticFeedback(HapticFeedbackType.Confirm) }
                        }
                    }
                }
            }
        }
    }
    if (isChoosingTarget && genesis != null) {
        StoryTargetSheet(genesis, model.target, onPick = { model.target = it }, onDismiss = { isChoosingTarget = false }, isLive = true)
    }
}

private fun hasPermission(context: android.content.Context, permission: String) =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

/** Plein écran (barre d'état cachée), l'écran allumé tant que [keepOn]. */
@Composable
internal fun FullScreen(activity: Activity?, keepOn: Boolean) {
    val view = LocalView.current
    DisposableEffect(activity, keepOn) {
        val controller = activity?.window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.hide(WindowInsetsCompat.Type.statusBars())
        view.keepScreenOn = keepOn
        onDispose {
            controller?.show(WindowInsetsCompat.Type.statusBars())
            view.keepScreenOn = false
        }
    }
}

@Composable
private fun Picture(model: LiveHostViewModel) {
    val camera = model.session.camera
    when {
        camera != null -> LiveVideo(model.session, camera, mirror = model.session.isFrontCamera, modifier = Modifier.fillMaxSize())
        model.isCameraDenied -> Box(Modifier.fillMaxSize().padding(horizontal = DinizSpacing.xxl), contentAlignment = Alignment.Center) {
            BasicText(
                tr("Autorise l'appareil photo dans les Réglages du téléphone pour lancer un direct."),
                style = DinizTextStyles.ui(DinizFontSize.body).copy(color = Color.White.copy(alpha = 0.8f), textAlign = TextAlign.Center),
            )
        }
        else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LiveSpinner() }
    }
}

/** L'ombre du haut et du bas, pour lire les textes sur l'image. */
@Composable
internal fun Shade() {
    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(
                0f to Color.Black.copy(alpha = 0.55f), 0.22f to Color.Transparent,
                0.62f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.8f),
            ),
        ),
    )
}

@Composable
private fun TopBar(model: LiveHostViewModel, phase: LiveHostViewModel.Phase, onCancel: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(top = DinizSpacing.sm).heightIn(min = 44.dp),
    ) {
        if (phase is LiveHostViewModel.Phase.Live) {
            LiveBadges(phase.stream.startedAt, model.session.viewers)
            Spacer(Modifier.weight(1f))
            TextButton(tr("Terminer"), FontWeight.Bold) { model.finish() }
        } else {
            Box(Modifier.weight(1f)) { TextButton(tr("Annuler"), FontWeight.Medium, onClick = onCancel) }
            BasicText(tr("Un direct"), style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = Color.White))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) { FlipButton(model, iconSize = 24) }
        }
    }
}

@Composable
private fun TextButton(text: String, weight: FontWeight, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = Modifier.heightIn(min = 44.dp).clickable(
            interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onClick,
        ),
    ) {
        BasicText(text, style = DinizTextStyles.ui(DinizFontSize.bodyLarge, weight).copy(color = Color.White))
    }
}

@Composable
private fun FlipButton(model: LiveHostViewModel, iconSize: Int) {
    val label = tr("Changer de caméra")
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(44.dp).semantics { contentDescription = label }.clickable(
            interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Button,
        ) { model.session.flip() },
    ) { StoryFlipIcon(Modifier.size(iconSize.dp)) }
}

@Composable
private fun PrepareControls(model: LiveHostViewModel, phase: LiveHostViewModel.Phase, canChoose: Boolean, onChoose: () -> Unit, onLaunch: () -> Unit) {
    val target = model.target
    val isStarting = phase == LiveHostViewModel.Phase.Starting
    val canLaunch = !isStarting && model.session.camera != null
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.fillMaxWidth().padding(bottom = DinizSpacing.xl), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.heightIn(min = 40.dp).clickable(
                    enabled = canChoose, interactionSource = remember { MutableInteractionSource() }, indication = null,
                    role = Role.Button, onClick = onChoose,
                ),
            ) {
                BasicText(tr("Il parle de…"), style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = Color.White.copy(alpha = 0.9f)))
                BasicText(
                    target.label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = (if (target.isWork) DinizTextStyles.oeuvre(17.sp) else DinizTextStyles.ui(DinizFontSize.bodyLarge))
                        .copy(color = Color.White, textDecoration = TextDecoration.Underline),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                BasicText(tr("Qui le voit :"), style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = Color.White.copy(alpha = 0.9f)))
                BasicText(tr("tes abonnés"), style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = Color.White, textDecoration = TextDecoration.Underline))
            }
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.clickable(
                enabled = canLaunch, interactionSource = remember { MutableInteractionSource() }, indication = null,
                role = Role.Button, onClick = onLaunch,
            ),
        ) {
            Box(Modifier.size(82.dp).border(5.dp, Color.White, CircleShape), contentAlignment = Alignment.Center) {
                if (isStarting) LiveSpinner() else Box(Modifier.size(64.dp).background(DinizTheme.colors.live, CircleShape))
            }
            BasicText(tr("Lancer le direct"), style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.Bold).copy(color = Color.White))
        }
        BasicText(
            tr("Tes abonnés sont prévenus. Pas de commentaires : on regarde créer."),
            style = DinizTextStyles.ui(DinizFontSize.label).copy(color = Color.White.copy(alpha = 0.7f), textAlign = TextAlign.Center),
            modifier = Modifier.padding(top = DinizSpacing.md, bottom = DinizSpacing.lg),
        )
    }
}

@Composable
private fun LiveControls(model: LiveHostViewModel) {
    val session = model.session
    val scope = rememberCoroutineScope()
    val micLabel = if (session.isMicOn) tr("Couper le micro") else tr("Rallumer le micro")
    val flipLabel = tr("Changer de caméra")
    Row(
        horizontalArrangement = Arrangement.spacedBy(44.dp, Alignment.CenterHorizontally),
        modifier = Modifier.fillMaxWidth().padding(bottom = DinizSpacing.xxl),
    ) {
        Control(tr("Micro"), micLabel, onClick = { scope.launch { session.toggleMicrophone() } }) {
            Image(
                rememberVectorPainter(if (session.isMicOn) Icons.Outlined.Mic else Icons.Outlined.MicOff), null,
                colorFilter = ColorFilter.tint(Color.White), modifier = Modifier.size(26.dp),
            )
        }
        Control(tr("Caméra"), flipLabel, onClick = { session.flip() }) { StoryFlipIcon(Modifier.size(26.dp)) }
    }
}

@Composable
private fun Control(title: String, spoken: String, onClick: () -> Unit, icon: @Composable () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.widthIn(min = 44.dp).heightIn(min = 44.dp)
            .semantics(mergeDescendants = true) { contentDescription = spoken }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onClick),
    ) {
        icon()
        BasicText(title, style = DinizTextStyles.ui(DinizFontSize.label).copy(color = Color.White))
    }
}

@Composable
private fun Notice(text: String) {
    Box(Modifier.fillMaxWidth().padding(bottom = DinizSpacing.md), contentAlignment = Alignment.Center) {
        BasicText(
            text,
            style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = Color.White, textAlign = TextAlign.Center),
            modifier = Modifier.background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(50))
                .padding(horizontal = DinizSpacing.lg, vertical = DinizSpacing.sm),
        )
    }
}

@Composable
private fun Ended(model: LiveHostViewModel, phase: LiveHostViewModel.Phase.Ended, onDone: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = DinizSpacing.xl),
    ) {
        Spacer(Modifier.weight(1f))
        BasicText(tr("Direct terminé"), style = DinizTextStyles.ui(DinizFontSize.title, FontWeight.Bold).copy(color = Color.White))
        BasicText(
            liveDuration(phase.duration) + " · " + trPlural("%1\$d spectateurs", "%1\$d spectateur", phase.viewers),
            style = DinizTextStyles.ui(DinizFontSize.body).copy(color = Color.White.copy(alpha = 0.8f)),
        )
        Spacer(Modifier.weight(1f))
        if (phase.recording != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md),
                modifier = Modifier.fillMaxWidth().padding(bottom = DinizSpacing.xl)
                    .background(Color.White.copy(alpha = 0.12f), RoundedCornerShape(16.dp))
                    .clickable(role = Role.Switch) { model.keepsReplay = !model.keepsReplay }
                    .padding(horizontal = DinizSpacing.lg, vertical = DinizSpacing.md),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    BasicText(tr("Le revoir en story"), style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = Color.White))
                    BasicText(
                        tr("Tes abonnés peuvent le revoir pendant 24 h"),
                        style = DinizTextStyles.ui(DinizFontSize.label).copy(color = Color.White.copy(alpha = 0.75f)),
                    )
                }
                DinizToggle(on = model.keepsReplay)
            }
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(bottom = DinizSpacing.xxl)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onDone),
        ) {
            BasicText(tr("OK"), style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.Bold).copy(color = Color.White))
        }
    }
}

/** Le petit cercle qui tourne, en blanc sur l'image (`ProgressView().tint(.white)`). */
@Composable
internal fun LiveSpinner() {
    val transition = rememberInfiniteTransition(label = "attente") // i18n: étiquette d'animation
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing)),
        label = "tour", // i18n: étiquette d'animation
    )
    Canvas(Modifier.size(22.dp)) {
        drawArc(Color.White, startAngle = angle, sweepAngle = 270f, useCenter = false, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round))
    }
}

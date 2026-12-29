package app.diniz.feature.profile

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.diniz.core.designsystem.R as DesignR
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.tr
import kotlinx.coroutines.delay

/**
 * L'écran de chargement : le lion de l'écran de lancement d'Android, à la même place et à la même taille (on passe
 * de l'un à l'autre sans que rien ne bouge), qui respire doucement tant que l'app vérifie le compte. Si c'est long
 * (premier lancement, émulateur, réseau lent), une ligne le dit ; si le serveur ne répond pas, l'app réessaie seule.
 */
@Composable
internal fun LaunchScreen(isUnreachable: Boolean) {
    val colors = DinizTheme.colors
    var slow by remember { mutableStateOf(false) }
    var verySlow by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(1_500)
        slow = true
        delay(4_500)
        verySlow = true
    }
    val animations = android.provider.Settings.Global.getFloat(
        LocalContext.current.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f,
    ) > 0f
    val breath by rememberInfiniteTransition(label = "lion").animateFloat(
        initialValue = 0f, targetValue = if (animations) 1f else 0f,
        animationSpec = infiniteRepeatable(tween(1_300, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "souffle",
    )
    Box(Modifier.fillMaxSize().background(colors.background), contentAlignment = Alignment.Center) {
        Image(
            painterResource(DesignR.drawable.lion_aube), contentDescription = null,
            modifier = Modifier.size(128.dp).semantics { contentDescription = "Diniz" }.graphicsLayer {
                val scale = 1f + 0.05f * breath
                scaleX = scale
                scaleY = scale
                alpha = 1f - 0.18f * breath
            },
        )
        AnimatedVisibility(
            visible = slow || isUnreachable, enter = fadeIn(), exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp, start = DinizSpacing.xl, end = DinizSpacing.xl),
        ) {
            BasicText(
                when {
                    isUnreachable -> tr("Le serveur ne répond pas. Nouvel essai dans un instant…")
                    verySlow -> tr("Le serveur met du temps à répondre…")
                    else -> tr("Chargement…")
                },
                style = DinizTextStyles.ui(DinizFontSize.body).copy(color = colors.textSecondary, textAlign = TextAlign.Center),
            )
        }
    }
}

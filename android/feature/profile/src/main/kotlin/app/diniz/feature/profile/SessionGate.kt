package app.diniz.feature.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.diniz.core.designsystem.theme.DinizTheme

/** Racine de l'app : sans compte connecté, seul le parcours d'accueil est accessible. */
@Composable
fun SessionGate(session: SessionViewModel = hiltViewModel(), signedIn: @Composable (onSignedOut: () -> Unit) -> Unit) {
    val state by session.state.collectAsStateWithLifecycle()
    val background = Modifier.fillMaxSize().background(DinizTheme.colors.background)
    when (state.status) {
        SessionStatus.Checking -> LaunchScreen(state.isUnreachable)
        SessionStatus.SignedOut -> Box(background.windowInsetsPadding(WindowInsets.safeDrawing)) { OnboardingScreen(state, session) }
        is SessionStatus.SignedIn -> signedIn(session::signedOut)
    }
}

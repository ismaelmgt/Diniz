package app.diniz.feature.live

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import app.diniz.core.designsystem.component.DinizAvatar
import app.diniz.core.designsystem.component.LocalOpenProfile
import app.diniz.core.designsystem.component.ProfileFace
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.tr
import kotlinx.coroutines.launch

/**
 * Regarder le direct d'un artiste que je suis, comme LiveViewerScreen.swift : son image en plein écran, son nom (un
 * toucher ouvre son profil), l'œuvre dont il parle, le temps écoulé et combien de personnes regardent. Pas de
 * commentaires. Glisser vers le bas quitte.
 */
@Composable
internal fun LiveViewerScreen(streamId: String, onClose: () -> Unit) {
    // Un écran neuf à chaque ouverture ; le même après une rotation ; libéré (la session quittée) quand il se ferme.
    val model: LiveViewerViewModel = hiltViewModel(rememberLiveScreenOwner(), key = "regarder-$streamId") // i18n: clé interne
    val activity = LocalActivity.current
    val openProfile = LocalOpenProfile.current
    val session = model.session
    LaunchedEffect(streamId) { model.watch(streamId) }
    LaunchedEffect(session.hostLeft) { if (session.hostLeft) model.finished() }
    FullScreen(activity, keepOn = !model.isOver)
    val close = {
        model.leaveScreen()
        onClose()
    }
    BackHandler(onBack = close)

    DinizTheme(darkTheme = true) {
        Box(Modifier.fillMaxSize().background(Color.Black).swipeDownToClose(close)) {
            val picture = session.picture
            if (picture != null && session.canSee && !model.isOver) {
                LiveVideo(session, picture, mirror = false, modifier = Modifier.fillMaxSize())
            } else if (!model.isOver) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LiveSpinner() }
            }
            Shade()
            Column(
                verticalArrangement = Arrangement.spacedBy(DinizSpacing.md),
                modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
                    .padding(horizontal = DinizSpacing.xl).padding(top = DinizSpacing.sm),
            ) {
                model.stream?.let { stream ->
                    val hint = tr("Ouvre son profil")
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(DinizSpacing.md),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() }, indication = null,
                                onClickLabel = hint, role = Role.Button,
                            ) {
                                close()
                                openProfile.open(stream.creator.handle, ProfileFace.PUBLIC)
                            },
                    ) {
                        DinizAvatar(stream.creator.avatarUrl, stream.creator.displayName, 36.dp, onMedia = true)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            BasicText(
                                stream.creator.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = Color.White),
                            )
                            if (stream.title.isNotEmpty()) {
                                BasicText(
                                    stream.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    style = DinizTextStyles.oeuvre(DinizFontSize.body).copy(color = Color.White.copy(alpha = 0.85f)),
                                )
                            }
                        }
                    }
                    if (!model.isOver) LiveBadges(stream.startedAt, session.viewers)
                }
                Spacer(Modifier.weight(1f))
                if (model.isOver) Over(onClose = close)
            }
        }
    }
}

@Composable
private fun Over(onClose: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(DinizSpacing.lg),
        modifier = Modifier.fillMaxWidth().padding(bottom = DinizSpacing.xxl),
    ) {
        BasicText(tr("Le direct est terminé."), style = DinizTextStyles.ui(DinizFontSize.workTitle, FontWeight.Bold).copy(color = Color.White))
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onClose),
        ) {
            BasicText(tr("OK"), style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.Bold).copy(color = Color.White))
        }
    }
}

/** Glisser vers le bas quitte : l'écran suit le doigt en rétrécissant ; relâché assez bas (ou d'un geste vif), il se ferme. */
@Composable
private fun Modifier.swipeDownToClose(onClose: () -> Unit): Modifier {
    val scope = rememberCoroutineScope()
    val offset = remember { Animatable(0f) }
    val density = LocalDensity.current
    val closeAt = with(density) { 140.dp.toPx() }
    val flingAt = with(density) { 900.dp.toPx() }
    val span = with(density) { 400.dp.toPx() }
    return this
        .graphicsLayer {
            val progress = (offset.value / span).coerceIn(0f, 1f)
            translationY = offset.value
            scaleX = 1f - 0.2f * progress
            scaleY = 1f - 0.2f * progress
            shape = RoundedCornerShape((32 * progress).dp)
            clip = progress > 0f
        }
        .draggable(
            orientation = Orientation.Vertical,
            state = rememberDraggableState { delta -> scope.launch { offset.snapTo((offset.value + delta).coerceAtLeast(0f)) } },
            onDragStopped = { velocity ->
                if (offset.value > closeAt || velocity > flingAt) onClose() else offset.animateTo(0f)
            },
        )
}

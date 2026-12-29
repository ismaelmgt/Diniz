package app.diniz.core.designsystem.component

import app.diniz.core.designsystem.theme.shownUrl
import androidx.compose.ui.platform.LocalContext

import androidx.compose.foundation.background
import app.diniz.core.domain.tr
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.diniz.core.domain.MediaKind
import app.diniz.core.domain.Work
import app.diniz.core.domain.WorkMedia
import coil3.compose.AsyncImage

/**
 * « Voir sans les boutons » : l'œuvre seule, entière, sur sa couleur dominante, sans rien par-dessus. Un toucher ou un
 * glissé vers la droite la referme ; une œuvre de plusieurs photos se feuillette de côté.
 */
@Composable
fun WorkBareViewer(work: Work, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        // Une œuvre en plein écran : refermée après un quart d'heure dehors.
        DinizLayerEffect(DinizLayer.READING, onDismiss)
        Box(
            Modifier.fillMaxSize()
                // Une seule image : le glissé ferme ; un carrousel se feuillette, le pager garde le glissé pour lui.
                .shrinkToClose(onClose = onDismiss)
                .background(parseHexColor(work.media.dominantColorHex) ?: Color.Black)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss)
                .semantics { customActions = listOf(CustomAccessibilityAction(tr("Revenir à l'œuvre")) { onDismiss(); true }) },
        ) {
            if (work.gallery.size > 1) {
                val pager = rememberPagerState(pageCount = { work.gallery.size })
                HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { page ->
                    BareMedia(work.gallery[page], work, isActive = pager.currentPage == page)
                }
            } else {
                BareMedia(work.media, work, isActive = true)
            }
        }
    }
}

@Composable
private fun BareMedia(media: WorkMedia, work: Work, isActive: Boolean) {
    when (media.kind) {
        MediaKind.IMAGE -> AsyncImage(
            model = media.shownUrl(LocalContext.current),
            contentDescription = work.altText.ifBlank { tr("Photo de %1\$s", work.creatorName) }.take(120),
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
        )
        MediaKind.VIDEO -> LoopingVideo(
            url = media.shownUrl(LocalContext.current),
            isActive = isActive,
            onProgress = {},
            modifier = Modifier.fillMaxSize(),
            isMuted = VideoSound.muted || work.soundUrl != null,
        )
    }
}

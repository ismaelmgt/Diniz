package app.diniz.feature.live

import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.tr
import app.diniz.core.domain.trPlural
import io.livekit.android.renderer.TextureViewRenderer
import io.livekit.android.room.track.VideoTrack
import java.time.Duration
import java.time.Instant
import java.util.Locale
import kotlinx.coroutines.delay
import livekit.org.webrtc.RendererCommon

/** « 12:40 » depuis le début du direct (« 1:05:12 » après une heure). */
internal fun liveClock(since: Instant, now: Instant): String {
    val seconds = Duration.between(since, now).seconds.coerceAtLeast(0)
    val (h, m, s) = Triple(seconds / 3600, seconds / 60 % 60, seconds % 60)
    return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s) else String.format(Locale.ROOT, "%d:%02d", m, s) // i18n: format d'horloge
}

/** La durée d'un direct terminé, au format du système (« 12 min 40 s », « 1 h 5 min ») : deux unités au plus. */
internal fun liveDuration(duration: Duration): String {
    val seconds = duration.seconds
    val units = listOf(
        Measure(seconds / 3600, MeasureUnit.HOUR),
        Measure(seconds / 60 % 60, MeasureUnit.MINUTE),
        Measure(seconds % 60, MeasureUnit.SECOND),
    ).dropWhile { it.number.toLong() == 0L }.take(2).filter { it.number.toLong() != 0L }
    val shown = units.ifEmpty { listOf(Measure(0, MeasureUnit.SECOND)) }
    return MeasureFormat.getInstance(Locale.getDefault(), MeasureFormat.FormatWidth.SHORT).formatMeasures(*shown.toTypedArray())
}

/** La pastille rouge « EN DIRECT · 12:40 » et le compte de ceux qui regardent, vus par tous. */
@Composable
internal fun LiveBadges(startedAt: Instant, viewers: Int) {
    val colors = DinizTheme.colors
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000)
            now = System.currentTimeMillis()
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(DinizSpacing.sm), verticalAlignment = Alignment.CenterVertically) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.height(26.dp).background(colors.live, CircleShape).padding(horizontal = 10.dp),
        ) {
            Box(Modifier.size(6.dp).background(colors.onLive, CircleShape))
            BasicText(
                tr("EN DIRECT") + " · " + liveClock(startedAt, Instant.ofEpochMilli(now)),
                style = DinizTextStyles.ui(DinizFontSize.label, FontWeight.Bold).copy(color = colors.onLive, letterSpacing = 0.6.sp),
            )
        }
        val spoken = trPlural("%1\$d personnes regardent", "%1\$d personne regarde", viewers)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier.height(26.dp).background(Color.Black.copy(alpha = 0.5f), CircleShape).padding(horizontal = 10.dp)
                .clearAndSetSemantics { contentDescription = spoken },
        ) {
            Image(rememberVectorPainter(Icons.Outlined.Visibility), null, colorFilter = ColorFilter.tint(Color.White), modifier = Modifier.size(14.dp))
            BasicText("$viewers", style = DinizTextStyles.ui(DinizFontSize.label, FontWeight.SemiBold).copy(color = Color.White))
        }
    }
}

/** L'image d'un direct, en plein cadre ([mirror] : l'appareil de face, vu comme dans un miroir). */
@Composable
internal fun LiveVideo(session: LiveSession, track: VideoTrack, mirror: Boolean, modifier: Modifier = Modifier) {
    var renderer by remember { mutableStateOf<TextureViewRenderer?>(null) }
    AndroidView(
        factory = { context ->
            TextureViewRenderer(context).also {
                session.initRenderer(it)
                it.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                renderer = it
            }
        },
        update = { it.setMirror(mirror) },
        onRelease = { it.release() },
        modifier = modifier,
    )
    val view = renderer
    if (view != null) {
        DisposableEffect(track, view) {
            track.addRenderer(view)
            onDispose { track.removeRenderer(view) }
        }
    }
}

package app.diniz.core.designsystem.component

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val frames = LruCache<String, Bitmap>(40)

/** Aperçu d'une vidéo : sa première image, extraite à la demande et gardée en mémoire. */
@Composable
fun VideoThumbnail(url: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current.applicationContext
    val frame by produceState(frames.get(url), url) {
        if (value == null) value = withContext(Dispatchers.IO) { firstFrame(context, url) }?.also { frames.put(url, it) }
    }
    Box(contentAlignment = Alignment.Center, modifier = modifier.fillMaxSize()) {
        frame?.let { Image(it.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        Image(
            rememberVectorPainter(Icons.Filled.PlayArrow), contentDescription = null,
            colorFilter = ColorFilter.tint(Color.White), modifier = Modifier.size(24.dp),
        )
    }
}

private fun firstFrame(context: Context, url: String): Bitmap? = runCatching {
    val retriever = MediaMetadataRetriever()
    try {
        // Une vidéo du téléphone (galerie, appareil) se lit par son adresse locale ; une œuvre publiée, par le réseau.
        if (url.startsWith("content:") || url.startsWith("file:")) retriever.setDataSource(context, Uri.parse(url))
        else retriever.setDataSource(url, emptyMap())
        val frame = retriever.getFrameAtTime(100_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return null
        val scale = 480f / maxOf(frame.width, frame.height)
        if (scale < 1f) Bitmap.createScaledBitmap(frame, (frame.width * scale).toInt(), (frame.height * scale).toInt(), true) else frame
    } finally {
        retriever.release()
    }
}.getOrNull()

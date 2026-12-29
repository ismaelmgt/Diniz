package app.diniz.feature.messages

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.ChatMessage
import app.diniz.core.domain.MediaUpload
import app.diniz.core.domain.tr
import java.io.File
import java.net.URL
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.sqrt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** « 1:07 » : la durée d'un message vocal. */
internal fun voiceClock(seconds: Double): String {
    val total = max(0, Math.round(seconds).toInt())
    return "%d:%02d".format(total / 60, total % 60)
}

/** Un seul message vocal joue à la fois, d'une conversation à l'autre (comme l'iPhone). */
internal object VoicePlayer {
    var playingId by mutableStateOf<String?>(null)
        private set
    var progress by mutableFloatStateOf(0f)
        private set
    private var player: MediaPlayer? = null
    private var ticker: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun toggle(id: String, url: String) {
        if (playingId == id) {
            stop()
            return
        }
        stop()
        playingId = id
        player = MediaPlayer().apply {
            setDataSource(url)
            setOnPreparedListener { prepared ->
                prepared.start()
                ticker = scope.launch {
                    while (isActive) {
                        val duration = prepared.duration
                        if (duration > 0) progress = (prepared.currentPosition.toFloat() / duration).coerceIn(0f, 1f)
                        delay(50)
                    }
                }
            }
            setOnCompletionListener { stop() }
            setOnErrorListener { _, _, _ -> stop(); true }
            prepareAsync()
        }
    }

    fun stop() {
        ticker?.cancel()
        ticker = null
        player?.runCatching { stop() }
        player?.release()
        player = null
        playingId = null
        progress = 0f
    }
}

/** La forme d'onde d'un message vocal, mesurée sur le son lui-même (gardée une fois calculée). */
internal object VoiceWaveform {
    const val BARS = 28
    private val cache = mutableMapOf<String, List<Float>>()

    suspend fun load(context: Context, url: String): List<Float> {
        cache[url]?.let { return it }
        val levels = withContext(Dispatchers.IO) { runCatching { measure(context, url) }.getOrDefault(emptyList()) }
        if (levels.isNotEmpty()) cache[url] = levels
        return levels
    }

    /** L'énergie du son en [BARS] tranches, ramenée entre 0,15 et 1. */
    private fun measure(context: Context, url: String): List<Float> {
        val file = File.createTempFile("diniz-vocal", ".m4a", context.cacheDir)
        try {
            URL(url).openStream().use { input -> file.outputStream().use { input.copyTo(it) } }
            val extractor = MediaExtractor()
            extractor.setDataSource(file.path)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return emptyList()
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec.configure(format, null, null, 0)
            codec.start()
            // Les échantillons, réduits en blocs de 256 (énergie) pour rester légers.
            val blocks = ArrayList<Float>()
            var sum = 0.0
            var count = 0
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            while (!outputDone) {
                if (!inputDone) {
                    val index = codec.dequeueInputBuffer(10_000)
                    if (index >= 0) {
                        val buffer = codec.getInputBuffer(index)!!
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val out = codec.dequeueOutputBuffer(info, 10_000)
                if (out >= 0) {
                    val buffer = codec.getOutputBuffer(out)!!.order(ByteOrder.nativeOrder()).asShortBuffer()
                    while (buffer.hasRemaining()) {
                        val sample = buffer.get() / 32768.0
                        sum += sample * sample
                        if (++count == 256) {
                            blocks += sqrt(sum / count).toFloat()
                            sum = 0.0
                            count = 0
                        }
                    }
                    codec.releaseOutputBuffer(out, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                }
            }
            codec.stop()
            codec.release()
            extractor.release()
            if (blocks.size < BARS) return emptyList()
            val size = blocks.size / BARS
            val levels = (0 until BARS).map { bar -> blocks.subList(bar * size, (bar + 1) * size).average().toFloat() }
            val loudest = max(levels.max(), 0.0001f)
            return levels.map { 0.15f + 0.85f * it / loudest }
        } finally {
            file.delete()
        }
    }
}

/** La bulle d'un message vocal : lecture, forme d'onde (la partie lue en clair), durée. */
@Composable
internal fun VoiceBubble(message: ChatMessage, theme: ChatTheme, longPress: Modifier) {
    val colors = DinizTheme.colors
    val context = androidx.compose.ui.platform.LocalContext.current
    val media = message.media.firstOrNull()
    val url = media?.url
    var levels by remember(url) { mutableStateOf<List<Float>>(emptyList()) }
    LaunchedEffect(url) { if (url != null) levels = VoiceWaveform.load(context, url) }
    val playing = VoicePlayer.playingId == message.id
    val ink = if (message.isMine) theme.onMine() else colors.textPrimary
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = longPress
            .then(
                if (message.isMine) Modifier.background(theme.mine(), RoundedCornerShape(22.dp, 22.dp, 6.dp, 22.dp))
                else Modifier.background(theme.theirs(), RoundedCornerShape(22.dp, 22.dp, 22.dp, 6.dp)),
            )
            .padding(start = 8.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(34.dp)
                .background(if (message.isMine) colors.background else colors.textPrimary, CircleShape)
                .clickable(role = Role.Button) { if (url != null) VoicePlayer.toggle(message.id, url) }
                .semantics { contentDescription = if (playing) tr("Arrêter le message vocal") else tr("Écouter le message vocal") },
        ) {
            Image(
                rememberVectorPainter(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow), null,
                colorFilter = ColorFilter.tint(if (message.isMine) colors.textPrimary else colors.onPrimary), modifier = Modifier.size(16.dp),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(26.dp)) {
            repeat(VoiceWaveform.BARS) { index ->
                val level = levels.getOrNull(index) ?: 0.3f
                val played = playing && index.toFloat() / VoiceWaveform.BARS < VoicePlayer.progress
                Box(
                    Modifier.width(3.dp).height(max(4f, 24f * level).dp)
                        .background(ink.copy(alpha = if (played || !playing) 0.9f else 0.4f), CircleShape),
                )
            }
        }
        BasicText(
            voiceClock(media?.duration ?: 0.0),
            style = DinizTextStyles.ui(DinizFontSize.body).copy(
                color = if (message.isMine) theme.onMine() else colors.textSecondary, fontFamily = FontFamily.Monospace,
            ),
        )
    }
}

/** L'enregistrement d'un message vocal (AAC, comme les sons de l'app) : jusqu'à 2 minutes. */
internal class VoiceRecorder(private val context: Context) {
    var isRecording by mutableStateOf(false)
        private set
    var elapsed by mutableFloatStateOf(0f)
        private set
    private var recorder: MediaRecorder? = null
    private var ticker: Job? = null
    private var startedAt = 0L
    private val file = File(context.cacheDir, "diniz-vocal.m4a")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun start() {
        VoicePlayer.stop()
        val created = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder()
        runCatching {
            created.setAudioSource(MediaRecorder.AudioSource.MIC)
            created.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            created.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            created.setAudioSamplingRate(44_100)
            created.setAudioChannels(1)
            created.setAudioEncodingBitRate(96_000)
            created.setMaxDuration((LIMIT * 1000).toInt())
            created.setOutputFile(file.path)
            created.prepare()
            created.start()
        }.onFailure {
            created.release()
            return
        }
        recorder = created
        isRecording = true
        startedAt = System.currentTimeMillis()
        elapsed = 0f
        ticker = scope.launch {
            while (isActive) {
                elapsed = (System.currentTimeMillis() - startedAt) / 1000f
                if (elapsed >= LIMIT) return@launch
                delay(200)
            }
        }
    }

    /** Arrête et rend le fichier à envoyer ; trop court (moins d'une seconde), rien. */
    fun finish(): MediaUpload? {
        val duration = (System.currentTimeMillis() - startedAt) / 1000f
        stopRecording()
        if (duration < 1f || !file.exists()) return null
        return MediaUpload(file.readBytes(), "vocal.m4a", "audio/mp4")
    }

    fun cancel() {
        stopRecording()
        file.delete()
    }

    private fun stopRecording() {
        ticker?.cancel()
        ticker = null
        recorder?.runCatching { stop() }
        recorder?.release()
        recorder = null
        isRecording = false
    }

    companion object {
        const val LIMIT = 120f
    }
}

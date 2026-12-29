package app.diniz.feature.live

import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import livekit.org.webrtc.AudioTrackSink
import livekit.org.webrtc.VideoFrame
import livekit.org.webrtc.VideoSink
import livekit.org.webrtc.YuvHelper
import kotlin.math.min

/**
 * L'enregistrement du direct, fait par le téléphone de l'artiste pendant qu'il diffuse, comme LiveRecorder.swift :
 * l'image de l'appareil (telle que ses abonnés la voient, debout, 720 × 1280, proportions gardées sur fond noir) et le
 * son du micro, dans un MP4 (H.264 1 Mbit/s, AAC 64 kbit/s). Rien n'est installé sur le serveur : à la fin, s'il le veut,
 * le fichier est envoyé et devient une story (« Le revoir en story »).
 *
 * Environ 7,5 Mo par minute : passé [MAX_BYTES] (la limite d'une vidéo sur DINIZ), l'enregistrement s'arrête et garde
 * le début du direct. Tout se fait sur une file à part ; une image qui arrive pendant qu'on traite la précédente est
 * laissée (l'image du direct, elle, part entière).
 */
internal class LiveRecorder(directory: File) : VideoSink, AudioTrackSink {
    val file = File(directory, "direct-${UUID.randomUUID()}.mp4") // i18n: nom de fichier
    private val queue = Executors.newSingleThreadExecutor()
    private val busy = AtomicBoolean(false)

    // L'image debout, en 720 × 1280 : la dernière reçue (la vignette en est tirée), sous `canvasLock`.
    private val canvasLock = Any()
    private val canvasY = ByteArray(WIDTH * HEIGHT)
    private val canvasU = ByteArray(WIDTH / 2 * (HEIGHT / 2))
    private val canvasV = ByteArray(WIDTH / 2 * (HEIGHT / 2))
    private var hasFrame = false

    // Ce qui suit n'est touché que sur `queue`.
    private var turnedY: ByteBuffer? = null
    private var turnedU: ByteBuffer? = null
    private var turnedV: ByteBuffer? = null
    private var video: MediaCodec? = null
    private var audio: MediaCodec? = null
    private var muxer: MediaMuxer? = null
    private var videoTrack = -1
    private var audioTrack = -1
    private var isMuxing = false
    private var isStopped = false
    private var startNanos = 0L
    private var audioStartUs = -1L
    private var audioSamples = 0L
    private var audioRate = 0
    private var audioChannels = 0
    private var framesSinceCheck = 0
    private var videoSamples = 0
    /** Ce que les codeurs rendent avant que le fichier ne s'ouvre (il attend le format de chaque piste). */
    private val waiting = ArrayList<Triple<Boolean, ByteArray, MediaCodec.BufferInfo>>()

    // ─── L'image ───

    override fun onFrame(frame: VideoFrame) {
        if (!busy.compareAndSet(false, true)) return
        frame.retain()
        queue.execute {
            try {
                if (upright(frame)) encodeVideo()
            } catch (_: Exception) {
                // Une image qui ne se convertit pas : la suivante prendra sa place.
            } finally {
                frame.release()
                busy.set(false)
            }
        }
    }

    /** Une copie debout, en 720 × 1280 (proportions gardées), de l'image de l'appareil, dans le canevas. */
    private fun upright(frame: VideoFrame): Boolean {
        val buffer = frame.buffer
        val quarter = frame.rotation % 180 != 0
        val (turnedWidth, turnedHeight) = if (quarter) buffer.height to buffer.width else buffer.width to buffer.height
        if (turnedWidth <= 0 || turnedHeight <= 0) return false
        val scale = min(WIDTH.toFloat() / turnedWidth, HEIGHT.toFloat() / turnedHeight)
        val fitWidth = (turnedWidth * scale).toInt().coerceIn(2, WIDTH) and 1.inv()
        val fitHeight = (turnedHeight * scale).toInt().coerceIn(2, HEIGHT) and 1.inv()
        val (scaledWidth, scaledHeight) = if (quarter) fitHeight to fitWidth else fitWidth to fitHeight
        val scaled = buffer.cropAndScale(0, 0, buffer.width, buffer.height, scaledWidth, scaledHeight)
        val i420 = try { scaled.toI420() } finally { scaled.release() } ?: return false
        try {
            val chroma = (fitWidth / 2) * (fitHeight / 2)
            if (turnedY?.capacity() != fitWidth * fitHeight) {
                turnedY = ByteBuffer.allocateDirect(fitWidth * fitHeight)
                turnedU = ByteBuffer.allocateDirect(chroma)
                turnedV = ByteBuffer.allocateDirect(chroma)
            }
            val y = turnedY!!
            val u = turnedU!!
            val v = turnedV!!
            YuvHelper.I420Rotate(
                i420.dataY, i420.strideY, i420.dataU, i420.strideU, i420.dataV, i420.strideV,
                y, fitWidth, u, fitWidth / 2, v, fitWidth / 2,
                i420.width, i420.height, frame.rotation,
            )
            synchronized(canvasLock) {
                if (fitWidth != WIDTH || fitHeight != HEIGHT) {
                    canvasY.fill(BLACK_Y)
                    canvasU.fill(BLACK_C)
                    canvasV.fill(BLACK_C)
                }
                val left = (WIDTH - fitWidth) / 2 and 1.inv()
                val top = (HEIGHT - fitHeight) / 2 and 1.inv()
                for (row in 0 until fitHeight) {
                    y.position(row * fitWidth)
                    y.get(canvasY, (top + row) * WIDTH + left, fitWidth)
                }
                val half = fitWidth / 2
                for (row in 0 until fitHeight / 2) {
                    val at = (top / 2 + row) * (WIDTH / 2) + left / 2
                    u.position(row * half)
                    u.get(canvasU, at, half)
                    v.position(row * half)
                    v.get(canvasV, at, half)
                }
                hasFrame = true
            }
            return true
        } finally {
            i420.release()
        }
    }

    private fun encodeVideo() {
        if (isStopped) return
        val codec = video ?: setUpVideo() ?: return
        if (startNanos == 0L) startNanos = System.nanoTime()
        val index = codec.dequeueInputBuffer(0)
        if (index >= 0) {
            val image = codec.getInputImage(index)
            if (image == null) {
                codec.queueInputBuffer(index, 0, 0, presentationUs(), 0)
            } else {
                synchronized(canvasLock) {
                    writePlane(image.planes[0], canvasY, WIDTH, HEIGHT)
                    writePlane(image.planes[1], canvasU, WIDTH / 2, HEIGHT / 2)
                    writePlane(image.planes[2], canvasV, WIDTH / 2, HEIGHT / 2)
                }
                codec.queueInputBuffer(index, 0, WIDTH * HEIGHT * 3 / 2, presentationUs(), 0)
            }
        }
        drain(codec, isVideo = true, endOfStream = false)
        framesSinceCheck += 1
        if (framesSinceCheck >= 60) {
            framesSinceCheck = 0
            if (file.length() >= MAX_BYTES) isStopped = true
        }
    }

    private fun writePlane(plane: android.media.Image.Plane, source: ByteArray, width: Int, height: Int) {
        val buffer = plane.buffer
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        for (row in 0 until height) {
            val base = row * rowStride
            if (pixelStride == 1) {
                buffer.position(base)
                buffer.put(source, row * width, width)
            } else {
                for (column in 0 until width) buffer.put(base + column * pixelStride, source[row * width + column])
            }
        }
    }

    private fun presentationUs(): Long = (System.nanoTime() - startNanos) / 1_000

    private fun setUpVideo(): MediaCodec? = runCatching {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, WIDTH, HEIGHT).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, 1_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, 30)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
        }
        MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).apply {
            configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            start()
        }
    }.getOrNull().also {
        video = it
        if (it == null) isStopped = true
        else muxer = runCatching { MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4) }.getOrNull()
    }

    // ─── Le son ───

    override fun onData(
        audioData: ByteBuffer,
        bitsPerSample: Int,
        sampleRate: Int,
        numberOfChannels: Int,
        numberOfFrames: Int,
        absoluteCaptureTimestampMs: Long,
    ) {
        if (bitsPerSample != 16 || sampleRate <= 0 || numberOfChannels <= 0) return
        val length = min(audioData.remaining(), numberOfFrames * numberOfChannels * 2)
        val pcm = ByteArray(length)
        audioData.duplicate().get(pcm)
        queue.execute { runCatching { encodeAudio(pcm, sampleRate, numberOfChannels) } }
    }

    private fun encodeAudio(pcm: ByteArray, rate: Int, channels: Int) {
        // Le son attend la première image : le fichier commence avec elle.
        if (isStopped || startNanos == 0L) return
        val codec = audio ?: setUpAudio(rate, channels) ?: return
        if (rate != audioRate || channels != audioChannels) return
        if (audioStartUs < 0) audioStartUs = presentationUs()
        val index = codec.dequeueInputBuffer(0)
        if (index >= 0) {
            val input = codec.getInputBuffer(index) ?: return
            input.clear()
            val length = min(pcm.size, input.remaining())
            input.put(pcm, 0, length)
            // L'horloge du son : l'heure du premier tampon, plus les échantillons reçus depuis. Un trou (le micro coupé,
            // l'app en arrière-plan) de plus d'un quart de seconde la recale sur l'heure de ce tampon.
            var time = audioStartUs + audioSamples * 1_000_000L / audioRate
            val now = presentationUs()
            if (now - time > 250_000L) {
                audioStartUs = now
                audioSamples = 0
                time = now
            }
            audioSamples += length / (2 * audioChannels)
            codec.queueInputBuffer(index, 0, length, time, 0)
        }
        drain(codec, isVideo = false, endOfStream = false)
    }

    private fun setUpAudio(rate: Int, channels: Int): MediaCodec? = runCatching {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, channels).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 64_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
        }
        MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
            configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            start()
        }
    }.getOrNull()?.also {
        audio = it
        audioRate = rate
        audioChannels = channels
    }

    // ─── Le fichier ───

    /** Ce que rend un codeur : vers le fichier, ou en attente tant qu'il n'est pas ouvert. */
    private fun drain(codec: MediaCodec, isVideo: Boolean, endOfStream: Boolean) {
        val info = MediaCodec.BufferInfo()
        var idle = 0
        while (true) {
            val index = codec.dequeueOutputBuffer(info, if (endOfStream) 10_000 else 0)
            when {
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val muxer = muxer ?: return
                    if (!isMuxing) {
                        if (isVideo) videoTrack = muxer.addTrack(codec.outputFormat) else audioTrack = muxer.addTrack(codec.outputFormat)
                        startMuxingWhenReady()
                    }
                }
                index >= 0 -> {
                    val output = codec.getOutputBuffer(index)
                    val isConfig = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                    if (output != null && info.size > 0 && !isConfig) write(isVideo, output, info)
                    codec.releaseOutputBuffer(index, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
                index == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!endOfStream || ++idle > 50) return
            }
        }
    }

    /** Le fichier s'ouvre avec l'image et le son ; sans son au bout d'une seconde et demie (micro refusé), sans lui. */
    private fun startMuxingWhenReady() {
        val muxer = muxer ?: return
        if (isMuxing || videoTrack < 0) return
        val waitedForSound = presentationUs() > 1_500_000
        if (audioTrack < 0 && !waitedForSound) return
        runCatching { muxer.start() }.onFailure { isStopped = true; return }
        isMuxing = true
        waiting.forEach { (isVideo, bytes, info) -> writeSample(isVideo, ByteBuffer.wrap(bytes), info) }
        waiting.clear()
    }

    private fun write(isVideo: Boolean, output: ByteBuffer, info: MediaCodec.BufferInfo) {
        if (!isMuxing) {
            startMuxingWhenReady()
            if (!isMuxing) {
                if (waiting.size < 600) {
                    val bytes = ByteArray(info.size)
                    output.position(info.offset)
                    output.get(bytes, 0, info.size)
                    waiting.add(Triple(isVideo, bytes, MediaCodec.BufferInfo().apply { set(0, info.size, info.presentationTimeUs, info.flags) }))
                }
                return
            }
        }
        writeSample(isVideo, output, info)
    }

    private fun writeSample(isVideo: Boolean, output: ByteBuffer, info: MediaCodec.BufferInfo) {
        val track = if (isVideo) videoTrack else audioTrack
        if (track < 0) return
        runCatching { muxer?.writeSampleData(track, output, info) }.onSuccess { if (isVideo) videoSamples += 1 }
    }

    /** La dernière image du direct en petit JPEG (270 × 480), pour sa vignette ; `null` avant la première image. */
    fun snapshot(): ByteArray? {
        val nv21 = ByteArray(SNAP_WIDTH * SNAP_HEIGHT * 3 / 2)
        synchronized(canvasLock) {
            if (!hasFrame) return null
            for (row in 0 until SNAP_HEIGHT) {
                val from = row * HEIGHT / SNAP_HEIGHT * WIDTH
                for (column in 0 until SNAP_WIDTH) nv21[row * SNAP_WIDTH + column] = canvasY[from + column * WIDTH / SNAP_WIDTH]
            }
            val chroma = SNAP_WIDTH * SNAP_HEIGHT
            for (row in 0 until SNAP_HEIGHT / 2) {
                val from = row * HEIGHT / SNAP_HEIGHT * (WIDTH / 2)
                for (column in 0 until SNAP_WIDTH / 2) {
                    val at = from + column * WIDTH / SNAP_WIDTH
                    nv21[chroma + row * SNAP_WIDTH + column * 2] = canvasV[at]
                    nv21[chroma + row * SNAP_WIDTH + column * 2 + 1] = canvasU[at]
                }
            }
        }
        val out = ByteArrayOutputStream()
        val ok = YuvImage(nv21, ImageFormat.NV21, SNAP_WIDTH, SNAP_HEIGHT, null).compressToJpeg(Rect(0, 0, SNAP_WIDTH, SNAP_HEIGHT), 60, out)
        return if (ok) out.toByteArray() else null
    }

    /** Arrête l'enregistrement ; rend le fichier, ou `null` si rien n'a été enregistré. Bloque le temps de fermer le fichier. */
    fun finish(): File? = runCatching {
        queue.submit<File?> {
            isStopped = true
            video?.let { codec -> endStream(codec, isVideo = true) }
            audio?.let { codec -> endStream(codec, isVideo = false) }
            if (!isMuxing && videoTrack >= 0) startMuxingWhenReadyAtEnd()
            val done = isMuxing && videoSamples > 0
            runCatching { if (isMuxing) muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { video?.release() }
            runCatching { audio?.release() }
            video = null
            audio = null
            muxer = null
            if (done) file else { file.delete(); null }
        }.get()
    }.getOrNull().also { queue.shutdown() }

    private fun endStream(codec: MediaCodec, isVideo: Boolean) = runCatching {
        val index = codec.dequeueInputBuffer(10_000)
        if (index >= 0) codec.queueInputBuffer(index, 0, 0, presentationUs(), MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        drain(codec, isVideo, endOfStream = true)
    }

    /** Un direct de moins d'une seconde et demie : le fichier s'ouvre quand même, avec ce qu'il a. */
    private fun startMuxingWhenReadyAtEnd() {
        val muxer = muxer ?: return
        runCatching { muxer.start() }.onFailure { return }
        isMuxing = true
        waiting.forEach { (isVideo, bytes, info) -> writeSample(isVideo, ByteBuffer.wrap(bytes), info) }
        waiting.clear()
    }

    private companion object {
        const val WIDTH = 720
        const val HEIGHT = 1280
        const val SNAP_WIDTH = 270
        const val SNAP_HEIGHT = 480
        const val MAX_BYTES = 290L * 1024 * 1024
        const val BLACK_Y: Byte = 16
        const val BLACK_C: Byte = 128.toByte()
    }
}

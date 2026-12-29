package app.diniz.core.designsystem.montage

import android.content.Context
import app.diniz.core.domain.tr
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.effect.Presentation
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Crop
import androidx.media3.effect.RgbMatrix
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import java.io.File
import java.nio.ByteOrder
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/** Format de sortie du montage. */
enum class MontageAspect(val label: String, val ratio: Float?) {
    ORIGINAL(tr("Original"), null), PORTRAIT("9:16", 9f / 16f), FOUR_FIVE("4:5", 4f / 5f), SQUARE("1:1", 1f), LANDSCAPE("16:9", 16f / 9f),
}

/** Réglages du montage d'une vidéo : coupe, format, volumes, son ajouté calé sur l'image. */
data class MontageSettings(
    /** Début et fin gardés, en millisecondes de la vidéo d'origine. */
    val trimStartMs: Long,
    val trimEndMs: Long,
    val aspect: MontageAspect = MontageAspect.PORTRAIT,
    /** Volume du son d'origine : à 0, il est coupé. */
    val originalVolume: Float = 1f,
    /** Son ajouté (fichier local) ; `null` : aucun. */
    val sound: File? = null,
    /** Instant du son joué au début de la vidéo coupée : c'est ce qu'on règle en faisant glisser la piste. */
    val soundStartMs: Long = 0,
    val soundVolume: Float = 0.8f,
    /** Position du cadre dans l'image, de -1 (bord gauche ou haut) à 1 (bord droit ou bas) ; 0 : centré. */
    val cropX: Float = 0f,
    val cropY: Float = 0f,
    /** Réglages de l'image (photo ou vidéo), de -1 à 1 (0 : inchangé) : lumière, contraste, couleurs. */
    val light: Float = 0f,
    val contrast: Float = 0f,
    val colors: Float = 0f,
) {
    val isAdjusted: Boolean get() = light != 0f || contrast != 0f || colors != 0f

    val lengthMs: Long get() = (trimEndMs - trimStartMs).coerceAtLeast(100)
}

/** Rend le fichier final (MP4, H.264) avec Media3 Transformer, tel qu'il sera publié. */
@OptIn(UnstableApi::class)
object MontageRenderer {
    /** Petit côté de la vidéo publiée, en pixels (1080p). */
    private const val MAX_SHORT_SIDE = 1080

    /** [width] × [height] : taille affichée de la vidéo (rotation appliquée), pour placer le cadre. */
    suspend fun export(context: Context, source: Uri, settings: MontageSettings, width: Int, height: Int): File = withContext(Dispatchers.Main) {
        val output = File(context.cacheDir, "montage-${System.nanoTime()}.mp4") // i18n: nom de fichier
        val clip = MediaItem.ClippingConfiguration.Builder()
            .setStartPositionMs(settings.trimStartMs).setEndPositionMs(settings.trimEndMs).build()
        val video = EditedMediaItem.Builder(MediaItem.Builder().setUri(source).setClippingConfiguration(clip).build())
            .setRemoveAudio(settings.originalVolume <= 0.01f)
            .setEffects(
                Effects(
                    listOf(volume(settings.originalVolume)),
                    // Publication en 1080p au plus : assez pour un écran de téléphone, bien plus léger qu'une vidéo 4K.
                    listOfNotNull(
                        colorFor(settings),
                        cropFor(settings, width, height),
                        Presentation.createForShortSide(MAX_SHORT_SIDE).takeIf { minOf(width, height) > MAX_SHORT_SIDE },
                    ),
                ),
            )
            .build()
        val sequences = mutableListOf(EditedMediaItemSequence.Builder(video).build())
        settings.sound?.let { sound ->
            val soundClip = MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(settings.soundStartMs).setEndPositionMs(settings.soundStartMs + settings.lengthMs).build()
            val added = EditedMediaItem.Builder(MediaItem.Builder().setUri(Uri.fromFile(sound)).setClippingConfiguration(soundClip).build())
                .setEffects(Effects(listOf(volume(settings.soundVolume)), emptyList()))
                .build()
            sequences += EditedMediaItemSequence.Builder(added).build()
        }
        suspendCancellableCoroutine { continuation ->
            val transformer = Transformer.Builder(context)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        continuation.resume(output)
                    }

                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                        continuation.resumeWithException(exportException)
                    }
                })
                .build()
            transformer.start(Composition.Builder(sequences).build(), output.absolutePath)
            continuation.invokeOnCancellation { transformer.cancel() }
        }
    }

    /** Cadre au format choisi, placé selon le réglage (coordonnées normalisées -1…1, y vers le haut). */
    private fun cropFor(settings: MontageSettings, width: Int, height: Int): Crop? {
        val ratio = settings.aspect.ratio ?: return null
        if (width <= 0 || height <= 0) return null
        val frame = cropFrame(width.toFloat(), height.toFloat(), ratio, settings.cropX, settings.cropY)
        val left = 2f * frame.left / width - 1f
        val right = 2f * frame.right / width - 1f
        val top = 1f - 2f * frame.top / height
        val bottom = 1f - 2f * frame.bottom / height
        return Crop(left, right, bottom, top)
    }

    /**
     * Lumière, contraste et couleurs : la matrice des photos (4 × 5, de 0 à 255) mise au format de Media3
     * (4 × 4 par colonnes, de 0 à 1), appliquée à chaque image de la vidéo.
     */
    private fun colorFor(settings: MontageSettings): RgbMatrix? {
        if (!settings.isAdjusted) return null
        val m = adjustMatrix(settings.light, settings.contrast, settings.colors)
        val matrix = floatArrayOf(
            m[0], m[5], m[10], 0f,
            m[1], m[6], m[11], 0f,
            m[2], m[7], m[12], 0f,
            m[4] / 255f, m[9] / 255f, m[14] / 255f, 1f,
        )
        return RgbMatrix { _, _ -> matrix }
    }

    /** Volume constant, en mono comme en stéréo. */
    private fun volume(gain: Float): AudioProcessor = ChannelMixingAudioProcessor().apply {
        putChannelMixingMatrix(ChannelMixingMatrix.createForConstantGain(1, 1).scaleBy(gain))
        putChannelMixingMatrix(ChannelMixingMatrix.createForConstantGain(2, 2).scaleBy(gain))
    }
}

/** Niveaux sonores d'un fichier (0…1), pour dessiner sa forme d'onde réelle et caler le son à l'œil. */
object MontageWaveform {
    suspend fun levels(file: File, count: Int): List<Float> = withContext(Dispatchers.Default) {
        runCatching { decode(file, count) }.getOrDefault(emptyList())
    }

    private fun decode(file: File, count: Int): List<Float> {
        val extractor = MediaExtractor().apply { setDataSource(file.absolutePath) }
        val track = (0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        } ?: return emptyList()
        extractor.selectTrack(track)
        val format = extractor.getTrackFormat(track)
        val durationUs = format.getLong(MediaFormat.KEY_DURATION).coerceAtLeast(1)
        val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        codec.configure(format, null, null, 0)
        codec.start()
        val peaks = FloatArray(count)
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var outputDone = false
        while (!outputDone) {
            if (!inputDone) {
                val inIndex = codec.dequeueInputBuffer(10_000)
                if (inIndex >= 0) {
                    val buffer = codec.getInputBuffer(inIndex)!!
                    val size = extractor.readSampleData(buffer, 0)
                    if (size < 0) {
                        codec.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        codec.queueInputBuffer(inIndex, 0, size, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
            }
            val outIndex = codec.dequeueOutputBuffer(info, 10_000)
            if (outIndex >= 0) {
                val bucket = ((info.presentationTimeUs * count) / durationUs).toInt().coerceIn(0, count - 1)
                val shorts = codec.getOutputBuffer(outIndex)!!.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                var peak = 0
                while (shorts.hasRemaining()) peak = maxOf(peak, abs(shorts.get().toInt()))
                peaks[bucket] = maxOf(peaks[bucket], peak / Short.MAX_VALUE.toFloat())
                codec.releaseOutputBuffer(outIndex, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
            }
        }
        codec.stop()
        codec.release()
        extractor.release()
        return peaks.toList()
    }
}

/** Cadre (en pixels) d'une image [width] × [height] au format [ratio], placé selon [x] et [y] (-1…1). */
fun cropFrame(width: Float, height: Float, ratio: Float, x: Float, y: Float): android.graphics.RectF {
    val (w, h) = if (width / height > ratio) height * ratio to height else width to width / ratio
    val left = (width - w) * (x + 1f) / 2f
    val top = (height - h) * (y + 1f) / 2f
    return android.graphics.RectF(left, top, left + w, top + h)
}

/** Photo recadrée au format choisi (orientation appliquée), en JPEG de bonne qualité. */
/** Matrice de couleur des réglages (lumière, contraste, couleurs) : la même pour l'aperçu et la photo publiée. */
fun adjustMatrix(light: Float, contrast: Float, colors: Float): FloatArray {
    val matrix = android.graphics.ColorMatrix().apply { setSaturation(1 + colors) }
    val c = 1 + contrast * 0.5f
    val t = (1 - c) * 128f + light * 0.25f * 255f
    matrix.postConcat(android.graphics.ColorMatrix(floatArrayOf(c, 0f, 0f, 0f, t, 0f, c, 0f, 0f, t, 0f, 0f, c, 0f, t, 0f, 0f, 0f, 1f, 0f)))
    return matrix.array
}

suspend fun cropPhoto(
    context: Context, source: Uri, aspect: MontageAspect, x: Float, y: Float, adjust: MontageSettings? = null,
): ByteArray? = withContext(Dispatchers.IO) {
    runCatching {
        val bitmap = android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(context.contentResolver, source)) { decoder, _, _ ->
            decoder.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
        }
        val ratio = aspect.ratio ?: (bitmap.width.toFloat() / bitmap.height)
        val frame = cropFrame(bitmap.width.toFloat(), bitmap.height.toFloat(), ratio, x, y)
        val cropped = android.graphics.Bitmap.createBitmap(
            bitmap, frame.left.toInt(), frame.top.toInt(),
            frame.width().toInt().coerceAtMost(bitmap.width), frame.height().toInt().coerceAtMost(bitmap.height),
        )
        // Lumière, contraste et couleurs, comme dans l'aperçu de la retouche.
        val final = if (adjust != null && adjust.isAdjusted) {
            android.graphics.Bitmap.createBitmap(cropped.width, cropped.height, android.graphics.Bitmap.Config.ARGB_8888).also { out ->
                val paint = android.graphics.Paint().apply {
                    colorFilter = android.graphics.ColorMatrixColorFilter(adjustMatrix(adjust.light, adjust.contrast, adjust.colors))
                }
                android.graphics.Canvas(out).drawBitmap(cropped, 0f, 0f, paint)
            }
        } else {
            cropped
        }
        java.io.ByteArrayOutputStream().use { out ->
            final.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, out)
            out.toByteArray()
        }
    }.getOrNull()
}

/** Passage d'un son ([startMs], [lengthMs]) en AAC dans un conteneur MP4 (.m4a), pour le poser sur une publication. */
@OptIn(UnstableApi::class)
suspend fun soundExcerpt(context: Context, sound: File, startMs: Long, lengthMs: Long): File = withContext(Dispatchers.Main) {
    val output = File(context.cacheDir, "son-${System.nanoTime()}.m4a") // i18n: nom de fichier
    val clip = MediaItem.ClippingConfiguration.Builder().setStartPositionMs(startMs).setEndPositionMs(startMs + lengthMs).build()
    val item = EditedMediaItem.Builder(MediaItem.Builder().setUri(Uri.fromFile(sound)).setClippingConfiguration(clip).build()).build()
    suspendCancellableCoroutine { continuation ->
        val transformer = Transformer.Builder(context)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) = continuation.resume(output)
                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) =
                    continuation.resumeWithException(exportException)
            })
            .build()
        transformer.start(item, output.absolutePath)
        continuation.invokeOnCancellation { transformer.cancel() }
    }
}

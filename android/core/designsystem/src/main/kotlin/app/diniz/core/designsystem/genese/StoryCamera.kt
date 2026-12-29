package app.diniz.core.designsystem.genese

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.MirrorMode
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import java.io.File
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * L'appareil des stories (CameraX), comme `StoryCamera` sur l'iPhone : l'aperçu plein écran, une photo d'un toucher,
 * une vidéo d'une minute au plus en maintenant ; l'appareil avant ou arrière, le flash (la torche en vidéo).
 */
internal class StoryCameraEngine(private val context: Context) {
    enum class Availability { STARTING, READY, DENIED, UNAVAILABLE }

    val previewView: PreviewView = PreviewView(context).apply {
        scaleType = PreviewView.ScaleType.FILL_CENTER
        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
    }
    private val executor = ContextCompat.getMainExecutor(context)
    private val preview = Preview.Builder().build()
    private val imageCapture = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
    private val recorder = Recorder.Builder()
        .setQualitySelector(QualitySelector.from(Quality.FHD, FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)))
        .build()
    private val videoCapture = VideoCapture.Builder(recorder).setMirrorMode(MirrorMode.MIRROR_MODE_ON_FRONT_ONLY).build()
    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var recording: Recording? = null
    private var photoBound = false
    var isFront = false
        private set

    /** Installe (ou change) l'appareil avant ou arrière ; `false` sans appareil photo. */
    suspend fun bind(owner: LifecycleOwner, front: Boolean): Boolean {
        val provider: ProcessCameraProvider = provider ?: (cameraProvider() ?: return false).also { provider = it }
        val selector = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
        if (!runCatching { provider.hasCamera(selector) }.getOrDefault(false)) return false
        provider.unbindAll()
        preview.setSurfaceProvider(previewView.surfaceProvider)
        // Aperçu, photo et vidéo ensemble ; un appareil qui ne les tient pas tous prend la photo dans l'aperçu.
        camera = runCatching { provider.bindToLifecycle(owner, selector, preview, imageCapture, videoCapture) }
            .onSuccess { photoBound = true }
            .recoverCatching { provider.unbindAll(); photoBound = false; provider.bindToLifecycle(owner, selector, preview, videoCapture) }
            .getOrNull()
        isFront = front
        return camera != null
    }

    private suspend fun cameraProvider(): ProcessCameraProvider? = suspendCancellableCoroutine { done ->
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({ if (done.isActive) done.resume(runCatching { future.get() }.getOrNull()) }, executor)
    }

    fun unbind() {
        recording?.stop()
        recording = null
        runCatching { provider?.unbindAll() }
        camera = null
    }

    val hasFlash: Boolean get() = camera?.cameraInfo?.hasFlashUnit() == true

    suspend fun photo(flash: Boolean): Bitmap? {
        if (!photoBound) return previewView.bitmap
        imageCapture.flashMode = if (flash && hasFlash) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF
        return suspendCancellableCoroutine { done ->
            imageCapture.takePicture(executor, object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    val shot = runCatching { upright(image.toBitmap(), image.imageInfo.rotationDegrees, mirror = isFront) }.getOrNull()
                    image.close()
                    if (done.isActive) done.resume(shot)
                }

                override fun onError(exception: ImageCaptureException) {
                    if (done.isActive) done.resume(previewView.bitmap)
                }
            })
        }
    }

    /**
     * Filme jusqu'à [stopRecording], ou une minute au plus (la vidéo s'arrête alors d'elle-même et reste bonne) ;
     * [onFinished] reçoit le fichier, ou `null` si rien n'a été enregistré. Sans [withAudio], la vidéo est muette.
     */
    @SuppressLint("MissingPermission")
    fun startRecording(withAudio: Boolean, torch: Boolean, onFinished: (File?) -> Unit): Boolean {
        if (recording != null || camera == null) return false
        val folder = File(context.cacheDir, "appareil").apply { mkdirs() }
        val file = File(folder, "story-${System.nanoTime()}.mp4") // i18n: nom de fichier, jamais affiché
        val options = FileOutputOptions.Builder(file).setDurationLimitMillis(60_000).build()
        if (torch && !isFront && hasFlash) camera?.cameraControl?.enableTorch(true)
        val pending = recorder.prepareRecording(context, options).let { if (withAudio) it.withAudioEnabled() else it }
        recording = runCatching {
            pending.start(executor) { event ->
                if (event is VideoRecordEvent.Finalize) {
                    camera?.cameraControl?.enableTorch(false)
                    recording = null
                    val kept = !event.hasError() || event.error == VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED
                    onFinished(file.takeIf { kept && it.length() > 0 })
                }
            }
        }.getOrNull()
        return recording != null
    }

    fun stopRecording() {
        recording?.stop()
    }

    private fun upright(source: Bitmap, degrees: Int, mirror: Boolean): Bitmap {
        if (degrees == 0 && !mirror) return source
        val matrix = Matrix().apply {
            postRotate(degrees.toFloat())
            if (mirror) postScale(-1f, 1f)
        }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }
}

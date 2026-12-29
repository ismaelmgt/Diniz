package app.diniz.core.designsystem.creation

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import java.io.File

/** Fichier du cache de l'app, partagé avec l'appareil photo par le FileProvider de l'app (dossier cache/appareil). */
private fun shared(context: Context, file: File): Uri = FileProvider.getUriForFile(context, "${context.packageName}.fichiers", file)

/** Une vidéo prise à l'appareil : dix minutes au plus, comme sur l'iPhone. */
private const val VIDEO_LIMIT_SECONDS = 600

/** L'appareil du téléphone en vidéo, arrêté par lui-même au bout de [seconds] secondes. */
private class CaptureVideoUpTo(private val seconds: Int) : ActivityResultContracts.CaptureVideo() {
    override fun createIntent(context: Context, input: Uri): Intent =
        super.createIntent(context, input).putExtra(MediaStore.EXTRA_DURATION_LIMIT, seconds)
}

/**
 * L'appareil du téléphone : une photo ou une vidéo prise sur le moment, gardée dans le cache de l'app.
 * Rend `null` sans appareil photo ; sinon une fonction qui l'ouvre (`true` : vidéo).
 */
@Composable
internal fun rememberCameraCapture(onCaptured: (Uri) -> Unit): ((Boolean) -> Unit)? {
    val context = LocalContext.current
    val available = remember { context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) }
    // Fichier en cours de prise : son chemin survit si Android recrée l'écran pendant que l'appareil est ouvert.
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    val done: (Boolean) -> Unit = { ok ->
        val file = pending?.let(::File)
        pending = null
        if (file != null) {
            if (ok && file.length() > 0) onCaptured(shared(context, file)) else file.delete()
        }
    }
    val photo = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture(), done)
    val video = rememberLauncherForActivityResult(remember { CaptureVideoUpTo(VIDEO_LIMIT_SECONDS) }, done)
    if (!available) return null
    return { isVideo ->
        val folder = File(context.cacheDir, "appareil").apply { mkdirs() }
        val file = File(folder, "prise-${System.currentTimeMillis()}.${if (isVideo) "mp4" else "jpg"}") // i18n: nom de fichier, jamais affiché
        pending = file.absolutePath
        // Sans application d'appareil photo, rien ne s'ouvre et rien n'est gardé.
        runCatching { if (isVideo) video.launch(shared(context, file)) else photo.launch(shared(context, file)) }
            .onFailure { pending = null }
    }
}

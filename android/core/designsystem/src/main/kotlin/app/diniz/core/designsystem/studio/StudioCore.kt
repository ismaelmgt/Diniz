package app.diniz.core.designsystem.studio

import app.diniz.core.domain.Montage
import app.diniz.core.domain.tr
import app.diniz.core.domain.TextLayer
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.media.MediaMetadataRetriever
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import app.diniz.core.domain.Adjustment
import app.diniz.core.domain.DinizFailure
import app.diniz.core.domain.DraftConflict
import app.diniz.core.domain.DraftMediaRef
import app.diniz.core.domain.DraftState
import app.diniz.core.domain.FilterPreset
import app.diniz.core.domain.MediaEdit
import app.diniz.core.domain.PublicationAspect
import app.diniz.core.domain.PublicationDraft
import app.diniz.core.domain.PublicationRepository
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.time.Instant
import java.util.UUID
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

// ─── L'aperçu des retouches : la même formule que le rendu du serveur (qui, lui, fait foi) ───

object StudioLook {
    /** Le filtre dosé par son intensité, plus les réglages de la personne ; et le noir et blanc. */
    fun combined(edit: MediaEdit, filters: List<FilterPreset>): Pair<Map<Adjustment, Int>, Boolean> {
        val total = Adjustment.entries.associateWith { edit.value(it) }.toMutableMap()
        var mono = false
        filters.firstOrNull { it.name == edit.filter }?.let { preset ->
            for ((name, value) in preset.adjust) {
                val adjustment = Adjustment.entries.firstOrNull { it.key == name } ?: continue
                total[adjustment] = (total[adjustment] ?: 0) + (value * edit.intensity / 100.0).roundToInt()
            }
            mono = preset.mono && edit.intensity >= 50
        }
        for (adjustment in Adjustment.entries) {
            val low = if (adjustment.isPositiveOnly) 0 else -100
            total[adjustment] = (total[adjustment] ?: 0).coerceIn(low, 100)
        }
        return total to mono
    }

    /** La courbe d'un canal (0 rouge, 1 vert, 2 bleu), identique à celle du serveur. */
    fun tone(input: Double, a: Map<Adjustment, Int>, channel: Int): Double {
        fun v(adjustment: Adjustment) = (a[adjustment] ?: 0) / 100.0
        var x = input * 2.0.pow(v(Adjustment.EXPOSURE))
        x += v(Adjustment.BRIGHTNESS) * 0.25
        x = (x - 0.5) * (1 + v(Adjustment.CONTRAST)) + 0.5
        x += v(Adjustment.HIGHLIGHTS) * 0.25 * max(0.0, x).pow(2)
        x += v(Adjustment.SHADOWS) * 0.25 * (1 - min(1.0, x)).pow(2)
        val fade = v(Adjustment.FADE) * 0.18
        x = fade + x * (1 - fade)
        x *= when (channel) {
            0 -> 1 + v(Adjustment.WARMTH) * 0.25
            2 -> 1 - v(Adjustment.WARMTH) * 0.25
            else -> 1 - v(Adjustment.TINT) * 0.2
        }
        return x.coerceIn(0.0, 1.0)
    }

    fun straightenZoom(width: Double, height: Double, degrees: Double): Double {
        val a = Math.toRadians(abs(degrees))
        return max((width * cos(a) + height * sin(a)) / width, (width * sin(a) + height * cos(a)) / height)
    }

    /** Le rectangle gardé : celui de la retouche, sinon le format au centre. */
    fun cropRect(width: Int, height: Int, edit: MediaEdit, aspect: PublicationAspect): android.graphics.Rect {
        val c = edit.crop
        if (!c.isFull) {
            return android.graphics.Rect(
                (c.x * width).roundToInt(), (c.y * height).roundToInt(),
                ((c.x + c.w) * width).roundToInt().coerceAtMost(width), ((c.y + c.h) * height).roundToInt().coerceAtMost(height),
            )
        }
        val ratio = aspect.ratio ?: return android.graphics.Rect(0, 0, width, height)
        return if (width.toDouble() / height > ratio) {
            val w = (height * ratio).roundToInt()
            android.graphics.Rect((width - w) / 2, 0, (width - w) / 2 + w, height)
        } else {
            val h = (width / ratio).roundToInt()
            android.graphics.Rect(0, (height - h) / 2, width, (height - h) / 2 + h)
        }
    }

    /** Géométrie (quarts de tour, miroir, redressement sans coins vides) puis cadrage. */
    fun geometry(source: Bitmap, edit: MediaEdit, aspect: PublicationAspect, crop: Boolean = true): Bitmap {
        var bitmap = source
        if (edit.quarterTurns != 0 || edit.mirror) {
            val matrix = Matrix().apply {
                postRotate(90f * edit.quarterTurns)
                if (edit.mirror) postScale(-1f, 1f)
            }
            bitmap = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        }
        if (edit.straighten != 0.0) {
            val w = bitmap.width.toDouble()
            val h = bitmap.height.toDouble()
            val zoom = straightenZoom(w, h, edit.straighten)
            val out = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(out)
            canvas.translate((w / 2).toFloat(), (h / 2).toFloat())
            canvas.rotate(edit.straighten.toFloat())
            canvas.scale(zoom.toFloat(), zoom.toFloat())
            canvas.translate((-w / 2).toFloat(), (-h / 2).toFloat())
            canvas.drawBitmap(bitmap, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
            bitmap = out
        }
        if (!crop) return bitmap
        val rect = cropRect(bitmap.width, bitmap.height, edit, aspect)
        return Bitmap.createBitmap(bitmap, rect.left, rect.top, max(rect.width(), 1), max(rect.height(), 1))
    }

    /** Les couleurs : la courbe de chaque canal, puis saturation et noir et blanc. */
    fun colors(source: Bitmap, edit: MediaEdit, filters: List<FilterPreset>): Bitmap {
        val (a, mono) = combined(edit, filters)
        val lut = Array(3) { channel -> IntArray(256) { (255 * tone(it / 255.0, a, channel)).roundToInt() } }
        val width = source.width
        val height = source.height
        val pixels = IntArray(width * height)
        source.getPixels(pixels, 0, width, 0, 0, width, height)
        for (i in pixels.indices) {
            val p = pixels[i]
            pixels[i] = (p and -0x1000000) or (lut[0][(p shr 16) and 0xFF] shl 16) or (lut[1][(p shr 8) and 0xFF] shl 8) or lut[2][p and 0xFF]
        }
        val toned = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        val saturation = 1f + (a[Adjustment.SATURATION] ?: 0) / 100f + (a[Adjustment.VIBRANCE] ?: 0) / 200f
        if (saturation == 1f && !mono) return toned
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(if (mono) 0f else max(0f, saturation)) }) }
        android.graphics.Canvas(out).drawBitmap(toned, 0f, 0f, paint)
        return out
    }

    fun render(source: Bitmap, edit: MediaEdit, aspect: PublicationAspect, filters: List<FilterPreset>, geometry: Boolean = true): Bitmap =
        colors(if (geometry) geometry(flatten(source, edit), edit, aspect) else source, edit, filters)

    /**
     * Une œuvre photographiée de biais : ses 4 coins (en proportions, origine en haut à gauche) deviennent un rectangle à
     * la taille de ses plus grands côtés, puis le reflet jaune d'un éclairage de salle est neutralisé. Comme le serveur.
     */
    fun flatten(source: Bitmap, edit: MediaEdit): Bitmap {
        var bitmap = source
        val c = edit.corners
        if (c.size == 8) {
            val w = source.width.toFloat()
            val h = source.height.toFloat()
            val points = FloatArray(8) { if (it % 2 == 0) (c[it] * w).toFloat() else (c[it] * h).toFloat() }
            fun dist(a: Int, b: Int) = kotlin.math.hypot(points[a * 2] - points[b * 2], points[a * 2 + 1] - points[b * 2 + 1])
            val outW = max(2, max(dist(0, 1), dist(3, 2)).roundToInt())
            val outH = max(2, max(dist(0, 3), dist(1, 2)).roundToInt())
            val target = floatArrayOf(0f, 0f, outW.toFloat(), 0f, outW.toFloat(), outH.toFloat(), 0f, outH.toFloat())
            val matrix = Matrix()
            if (matrix.setPolyToPoly(points, 0, target, 0, 4)) {
                val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
                android.graphics.Canvas(out).drawBitmap(source, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
                bitmap = out
            }
        }
        if (edit.neutral) bitmap = neutralize(bitmap)
        return bitmap
    }

    /** Les trois couleurs ramenées au même gris moyen, sans forcer (40 % au plus), comme le serveur. */
    private fun neutralize(source: Bitmap): Bitmap {
        val width = source.width
        val height = source.height
        val pixels = IntArray(width * height)
        source.getPixels(pixels, 0, width, 0, 0, width, height)
        var r = 0.0
        var g = 0.0
        var b = 0.0
        for (p in pixels) {
            r += (p shr 16) and 0xFF
            g += (p shr 8) and 0xFF
            b += p and 0xFF
        }
        val n = max(pixels.size, 1).toDouble()
        val means = doubleArrayOf(r / n, g / n, b / n)
        val gray = means.sum() / 3
        val gains = means.map { if (it > 0) (gray / it).coerceIn(0.6, 1.4).toFloat() else 1f }
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val matrix = ColorMatrix().apply { setScale(gains[0], gains[1], gains[2], 1f) }
        android.graphics.Canvas(out).drawBitmap(source, 0f, 0f, Paint().apply { colorFilter = ColorMatrixColorFilter(matrix) })
        return out
    }

    /**
     * Les contours d'une œuvre photographiée (une toile accrochée, une page posée), du plus grand (avec le cadre) au plus
     * petit (la toile seule) ; chacun en 8 proportions, haut-gauche, haut-droit, bas-droit, bas-gauche. Une détection
     * simple : ce qui tranche sur le fond (les bords de la photo), puis, dedans, ce qui tranche sur le cadre. Vide : rien
     * de net, les coins se placent au doigt.
     */
    fun contours(source: Bitmap): List<List<Double>> {
        val side = 160
        val scale = side.toFloat() / max(source.width, source.height)
        val w = max(8, (source.width * scale).roundToInt())
        val h = max(8, (source.height * scale).roundToInt())
        val small = Bitmap.createScaledBitmap(source, w, h, true)
        val pixels = IntArray(w * h)
        small.getPixels(pixels, 0, w, 0, 0, w, h)
        fun channel(p: Int, k: Int) = (p shr (16 - 8 * k)) and 0xFF
        fun meanOf(indices: List<Int>): DoubleArray {
            val m = DoubleArray(3)
            indices.forEach { i -> for (k in 0..2) m[k] += channel(pixels[i], k).toDouble() }
            return DoubleArray(3) { m[it] / max(indices.size, 1) }
        }
        fun distance(p: Int, m: DoubleArray) = kotlin.math.sqrt((0..2).sumOf { k -> (channel(p, k) - m[k]).pow(2) })
        fun threshold(indices: List<Int>, m: DoubleArray): Double {
            val spread = indices.sumOf { distance(pixels[it], m) } / max(indices.size, 1)
            return max(38.0, spread * 2.2)
        }
        // Le fond : l'anneau des bords de la photo.
        val ring = (0 until w * h).filter { i -> val x = i % w; val y = i / w; x < 2 || y < 2 || x >= w - 2 || y >= h - 2 }
        val background = meanOf(ring)
        val limit = threshold(ring, background)
        val outer = largest(BooleanArray(w * h) { distance(pixels[it], background) > limit }, w, h) ?: return emptyList()
        if (outer.size < w * h * 0.2) return emptyList()
        val found = mutableListOf(quad(outer, w, h))
        // Le cadre : la bande au bord de l'œuvre trouvée ; la toile : ce qui, dedans, tranche sur lui.
        val inside = BooleanArray(w * h).also { mask -> outer.forEach { mask[it] = true } }
        var core = inside
        repeat(3) { core = erode(core, w, h) }
        val band = outer.filter { !core[it] }
        val frame = meanOf(band)
        val frameLimit = threshold(band, frame)
        val inner = largest(BooleanArray(w * h) { core[it] && distance(pixels[it], frame) > frameLimit }, w, h)
        if (inner != null && inner.size > outer.size * 0.3 && inner.size < outer.size * 0.9) found += quad(inner, w, h)
        return found
    }

    /** La plus grande tache (4-connexe) d'un masque. */
    private fun largest(mask: BooleanArray, w: Int, h: Int): List<Int>? {
        val seen = BooleanArray(mask.size)
        var best: List<Int>? = null
        for (start in mask.indices) {
            if (!mask[start] || seen[start]) continue
            val blob = ArrayList<Int>()
            val stack = ArrayDeque<Int>().apply { add(start) }
            seen[start] = true
            while (stack.isNotEmpty()) {
                val i = stack.removeLast()
                blob += i
                val x = i % w
                val y = i / w
                for (j in intArrayOf(if (x > 0) i - 1 else -1, if (x < w - 1) i + 1 else -1, if (y > 0) i - w else -1, if (y < h - 1) i + w else -1)) {
                    if (j >= 0 && mask[j] && !seen[j]) {
                        seen[j] = true
                        stack.add(j)
                    }
                }
            }
            if (blob.size > (best?.size ?: 0)) best = blob
        }
        return best
    }

    private fun erode(mask: BooleanArray, w: Int, h: Int) = BooleanArray(mask.size) { i ->
        val x = i % w
        val y = i / w
        mask[i] && x > 0 && y > 0 && x < w - 1 && y < h - 1 && mask[i - 1] && mask[i + 1] && mask[i - w] && mask[i + w]
    }

    /** Les 4 coins d'une tache : ses points extrêmes en diagonale. */
    private fun quad(blob: List<Int>, w: Int, h: Int): List<Double> {
        val tl = blob.minBy { it % w + it / w }
        val br = blob.maxBy { it % w + it / w }
        val tr = blob.maxBy { it % w - it / w }
        val bl = blob.minBy { it % w - it / w }
        return listOf(tl, tr, br, bl).flatMap { listOf((it % w + 0.5) / w, (it / w + 0.5) / h) }
    }

    /** Une image remise droite et réduite pour l'écran. */
    fun decode(context: Context, uri: Uri, maxSide: Int = 1600): Bitmap? = runCatching {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            val side = max(info.size.width, info.size.height)
            if (side > maxSide) decoder.setTargetSize(info.size.width * maxSide / side, info.size.height * maxSide / side)
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }.getOrNull()

    fun decode(bytes: ByteArray, maxSide: Int = 1600): Bitmap? = runCatching {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(java.nio.ByteBuffer.wrap(bytes))) { decoder, info, _ ->
            val side = max(info.size.width, info.size.height)
            if (side > maxSide) decoder.setTargetSize(info.size.width * maxSide / side, info.size.height * maxSide / side)
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }.getOrNull()
}

// ─── La file d'envoi des originaux ───

/**
 * Les originaux partent par morceaux dès qu'on les choisit, dans l'ordre. La file est écrite sur le disque : si l'app se
 * ferme, elle reprend au prochain lancement là où elle s'était arrêtée (le serveur dit ce qu'il a reçu), et repart au
 * retour du réseau.
 */
class StudioUploads(private val context: Context, private val repository: PublicationRepository, private val scope: CoroutineScope) {
    data class Job(
        val id: String, val file: String, val mime: String, val size: Long, val sha256: String,
        val uploadId: String, val sent: Long, val ready: Boolean, val failure: String,
    )

    private val directory = File(context.filesDir, "uploads").apply { mkdirs() }
    private val queueFile = File(directory, "queue.json")
    val jobs = mutableStateListOf<Job>()
    private var pump: kotlinx.coroutines.Job? = null
    private val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    /** L'écoute du retour du réseau : inscrite tant qu'un envoi attend, désinscrite dès que la file n'a plus rien à faire. */
    private var networkWatch: ConnectivityManager.NetworkCallback? = null

    init {
        jobs.addAll(read())
        watchNetwork()
    }

    /** Inscrit ou désinscrit l'écoute du réseau selon ce qui reste à envoyer (appelé à chaque changement de la file). */
    @Synchronized
    private fun watchNetwork() {
        val manager = connectivity ?: return
        val pending = jobs.any { !it.ready && it.failure.isEmpty() }
        val current = networkWatch
        if (pending && current == null) {
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) { scope.launch { resume() } }
            }
            // Trop d'écoutes inscrites (limite d'Android) : la file repartira au prochain envoi ou au prochain lancement.
            if (runCatching { manager.registerDefaultNetworkCallback(callback) }.isSuccess) networkWatch = callback
        } else if (!pending && current != null) {
            runCatching { manager.unregisterNetworkCallback(current) }
            networkWatch = null
        }
    }

    /** Ajoute un fichier, le déclare au serveur ; rend l'identifiant de l'envoi (le brouillon s'y réfère). */
    suspend fun enqueue(bytes: ByteArray, mime: String): String {
        val id = UUID.randomUUID().toString()
        val name = "$id.bin"
        withContext(Dispatchers.IO) { File(directory, name).writeBytes(bytes) }
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        val ticket = repository.startUpload(mime, bytes.size.toLong(), digest)
        val job = Job(id, name, mime, bytes.size.toLong(), digest, ticket.id, ticket.received, ticket.isReady, "")
        if (job.ready) File(directory, name).delete()
        jobs.add(job)
        persist()
        resume()
        return ticket.id
    }

    /**
     * Ajoute un fichier de l'appareil tel quel (un export de studio : WAV, AIFF, vidéo…), sans le charger en mémoire :
     * copié dans la file, son empreinte calculée par morceaux. Rend l'identifiant de l'envoi.
     */
    suspend fun enqueue(source: android.net.Uri, mime: String): String {
        val id = UUID.randomUUID().toString()
        val name = "$id.bin"
        val copy = File(directory, name)
        val (size, digest) = withContext(Dispatchers.IO) {
            val hasher = MessageDigest.getInstance("SHA-256")
            var total = 0L
            context.contentResolver.openInputStream(source).use { input ->
                checkNotNull(input)
                copy.outputStream().use { output ->
                    val buffer = ByteArray(1024 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        hasher.update(buffer, 0, read)
                        output.write(buffer, 0, read)
                        total += read
                    }
                }
            }
            total to hasher.digest().joinToString("") { "%02x".format(it) }
        }
        val ticket = try {
            repository.startUpload(mime, size, digest)
        } catch (error: Throwable) {
            copy.delete()
            throw error
        }
        val job = Job(id, name, mime, size, digest, ticket.id, ticket.received, ticket.isReady, "")
        if (job.ready) copy.delete()
        jobs.add(job)
        persist()
        resume()
        return ticket.id
    }

    /** Pourquoi l'envoi a échoué ; `null` s'il n'a pas échoué (ou est inconnu de la file). */
    fun failure(uploadId: String): String? = jobs.firstOrNull { it.uploadId == uploadId && it.failure.isNotEmpty() }?.failure

    fun progress(uploadId: String): Float? {
        val job = jobs.firstOrNull { it.uploadId == uploadId } ?: return null
        if (job.ready) return 1f
        return if (job.size > 0) min(job.sent.toFloat() / job.size, 0.99f) else 0f
    }

    fun overall(uploadIds: List<String>): Float {
        val known = uploadIds.mapNotNull { id -> jobs.firstOrNull { it.uploadId == id } }
        if (known.isEmpty()) return 1f
        val total = known.sumOf { it.size }
        val sent = known.sumOf { if (it.ready) it.size else it.sent }
        return if (total > 0) sent.toFloat() / total else 1f
    }

    fun resume() {
        if (pump?.isActive == true || jobs.none { !it.ready && it.failure.isEmpty() }) return
        pump = scope.launch { drain() }
    }

    private suspend fun drain() {
        while (true) {
            val index = jobs.indexOfFirst { !it.ready && it.failure.isEmpty() }
            if (index < 0) return
            try {
                send(index)
            } catch (rejected: DinizFailure.Rejected) {
                jobs[index] = jobs[index].copy(failure = rejected.message ?: tr("Envoi refusé."))
                persist()
            } catch (_: Exception) {
                return // réseau perdu : la file repartira à son retour
            }
        }
    }

    private suspend fun send(index: Int) {
        var job = jobs[index]
        val status = repository.uploadStatus(job.uploadId)
        job = job.copy(sent = status.received, ready = status.isReady, failure = if (status.isFailed) status.failure.ifEmpty { tr("L'envoi a échoué.") } else "")
        jobs[index] = job
        if (job.ready || job.failure.isNotEmpty()) return persist()
        val file = File(directory, job.file)
        withContext(Dispatchers.IO) {
            RandomAccessFile(file, "r").use { raf ->
                while (job.sent < job.size) {
                    val length = min(status.chunkSize.toLong(), job.size - job.sent).toInt()
                    val chunk = ByteArray(length)
                    raf.seek(job.sent)
                    raf.readFully(chunk)
                    val ticket = repository.sendChunk(job.uploadId, job.sent, chunk)
                    job = job.copy(sent = ticket.received)
                    withContext(Dispatchers.Main) {
                        jobs[index] = job
                        persist()
                    }
                }
            }
        }
        val done = repository.completeUpload(job.uploadId)
        job = job.copy(ready = done.isReady, failure = if (done.isFailed) done.failure else "")
        jobs[index] = job
        if (job.ready) file.delete()
        persist()
    }

    private fun persist() {
        val array = JSONArray()
        jobs.forEach {
            array.put(JSONObject().put("id", it.id).put("file", it.file).put("mime", it.mime).put("size", it.size).put("sha256", it.sha256)
                .put("uploadId", it.uploadId).put("sent", it.sent).put("ready", it.ready).put("failure", it.failure))
        }
        runCatching { queueFile.writeText(array.toString()) }
        watchNetwork()
    }

    private fun read(): List<Job> = runCatching {
        val array = JSONArray(queueFile.readText())
        (0 until array.length()).map {
            val o = array.getJSONObject(it)
            Job(o.getString("id"), o.getString("file"), o.getString("mime"), o.getLong("size"), o.getString("sha256"),
                o.getString("uploadId"), o.getLong("sent"), o.getBoolean("ready"), o.getString("failure"))
        }
    }.getOrDefault(emptyList())
}

// ─── Le centre des publications ───

/** Une publication qui part : la barre en haut de l'app la suit d'un onglet à l'autre. */
data class TrackedPublication(
    val id: String, val title: String, val thumbnail: Bitmap?, val state: DraftState, val progress: Float,
    val failure: String, val contentId: String, val finishedAt: Long? = null,
    /** Une réponse de l'écho : l'œuvre à laquelle elle répond ; vide sinon. */
    val replyTo: String = "",
    /** Où elle paraît, et les personnes créditées (prévenues de leur crédit) : l'écran « En ligne ». */
    val salon: app.diniz.core.domain.ArtDomain? = null,
    val credits: List<String> = emptyList(),
)

/**
 * Le chemin des publications pour toute l'app : filtres, brouillons, envoi, publications en cours, programmées. Un seul
 * pour tout le processus (l'app le fournit en singleton) : il survit aux écrans recréés, et sa file d'envoi ne tourne
 * jamais en double.
 */
class PublicationCenter(context: Context, val repository: PublicationRepository) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val uploads = StudioUploads(context.applicationContext, repository, scope)
    var filters by mutableStateOf(emptyList<FilterPreset>())
        private set
    var drafts by mutableStateOf(emptyList<PublicationDraft>())
        private set
    val tracked = mutableStateListOf<TrackedPublication>()
    /** Une publication vient d'aboutir : le profil et les fils se rechargent. */
    var onPublished: (() -> Unit)? = null
    /** Une réponse de l'écho vient d'aboutir (l'œuvre visée, puis la nouvelle suite) : l'écho et mon don se rechargent. */
    var onReplied: ((String, String) -> Unit)? = null
    private var polling: kotlinx.coroutines.Job? = null

    fun start() {
        uploads.resume()
        scope.launch {
            loadFilters()
            refreshDrafts()
            drafts.filter { it.state == DraftState.EN_PUBLICATION }.forEach { track(it, null) }
        }
    }

    suspend fun loadFilters() {
        if (filters.isEmpty()) filters = runCatching { repository.filters() }.getOrDefault(emptyList())
    }

    suspend fun refreshDrafts() {
        runCatching { repository.drafts() }.onSuccess { drafts = it }
    }

    /** Remixer l'œuvre d'un autre : le serveur prépare un brouillon garni de ses médias, que le studio ouvre au montage. */
    suspend fun startRemix(contentId: String): PublicationDraft {
        val draft = repository.startRemix(contentId)
        refreshDrafts()
        return draft
    }

    suspend fun publish(draft: PublicationDraft, key: String, thumbnail: Bitmap?) {
        track(repository.publish(draft.id, key), thumbnail)
        refreshDrafts()
    }

    suspend fun schedule(draft: PublicationDraft, at: Instant) {
        repository.schedule(draft.id, at)
        refreshDrafts()
    }

    fun unschedule(id: String) = scope.launch {
        runCatching { repository.unschedule(id) }
        refreshDrafts()
    }

    fun retry(id: String) = scope.launch {
        runCatching { repository.retry(id) }.onSuccess { track(it, tracked.firstOrNull { t -> t.id == id }?.thumbnail) }
        refreshDrafts()
    }

    fun delete(id: String) = scope.launch {
        runCatching { repository.delete(id) }
        tracked.removeAll { it.id == id }
        refreshDrafts()
    }

    fun dismiss(id: String) {
        tracked.removeAll { it.id == id }
    }

    /** « Publier tout de suite » une programmée (Reprendre) : elle part maintenant, la barre suit la suite. */
    fun publishNow(draft: PublicationDraft) = scope.launch {
        runCatching { publish(draft, UUID.randomUUID().toString(), null) }
        refreshDrafts()
    }

    private fun progressOf(draft: PublicationDraft): Float = when (draft.state) {
        DraftState.PUBLIE -> 1f
        DraftState.EN_PUBLICATION -> {
            val ids = draft.media.map { it.uploadId } + listOfNotNull(draft.soundUploadId.takeIf { it.isNotEmpty() })
            min(uploads.overall(ids) * 0.85f, 0.85f) + if (draft.media.all { it.ready }) 0.1f else 0f
        }
        else -> 0f
    }

    private fun track(draft: PublicationDraft, thumbnail: Bitmap?) {
        val entry = TrackedPublication(
            draft.id, draft.text.lineSequence().firstOrNull().orEmpty().ifBlank { draft.page?.heading.orEmpty() }, thumbnail, draft.state, progressOf(draft), draft.failure, draft.contentId,
            if (draft.state == DraftState.PUBLIE) System.currentTimeMillis() else null, draft.replyTo,
            draft.salon, draft.credits.map { it.handle }.filter { it.isNotEmpty() },
        )
        val index = tracked.indexOfFirst { it.id == draft.id }
        if (index >= 0) tracked[index] = entry else tracked.add(0, entry)
        if (draft.state == DraftState.PUBLIE) finished(entry)
        startPolling()
    }

    private fun finished(entry: TrackedPublication) {
        if (entry.replyTo.isEmpty()) onPublished?.invoke() else onReplied?.invoke(entry.replyTo, entry.contentId)
    }

    private fun startPolling() {
        if (polling?.isActive == true) return
        polling = scope.launch {
            while (isActive) {
                tracked.removeAll { it.state == DraftState.PUBLIE && System.currentTimeMillis() - (it.finishedAt ?: 0) > 4000 }
                val active = tracked.filter { it.state == DraftState.EN_PUBLICATION }
                if (active.isEmpty() && tracked.none { it.state == DraftState.PUBLIE }) break
                for (entry in active) {
                    val draft = runCatching { repository.draft(entry.id) }.getOrNull() ?: continue
                    val finished = draft.state == DraftState.PUBLIE
                    val updated = entry.copy(
                        state = draft.state, progress = max(entry.progress, progressOf(draft)), failure = draft.failure,
                        contentId = draft.contentId, finishedAt = if (finished) System.currentTimeMillis() else null,
                    )
                    val index = tracked.indexOfFirst { it.id == entry.id }
                    if (index >= 0) tracked[index] = updated
                    if (finished) finished(updated)
                }
                delay(1200)
            }
        }
    }
}

val LocalPublications = staticCompositionLocalOf<PublicationCenter?> { null }

// ─── La session d'édition ───

/** Un média de la publication en cours : son aperçu, l'envoi de son original, ses retouches. */
class StudioItem(
    val isVideo: Boolean,
    val preview: Bitmap?,
    val videoUri: Uri?,
    val width: Int,
    val height: Int,
    val durationMs: Long,
    uploadId: String = "",
    edit: MediaEdit = MediaEdit(),
    /** Le média de la galerie d'où il vient (pour le retrouver coché). */
    val source: Uri? = null,
) {
    val key = UUID.randomUUID().toString()
    var uploadId by mutableStateOf(uploadId)
    var edit by mutableStateOf(edit)
}

/** Le son de la publication : un passage posé sur les photos, ou le morceau entier publié seul. */
data class StudioSound(
    val name: String,
    val durationMs: Long,
    val uploadId: String,
    val file: File?,
    /** Un morceau de la bibliothèque libre (rien à envoyer) ; vide : un fichier envoyé. */
    val trackId: String = "",
    val remoteUrl: String? = null,
    /** La licence d'un morceau de la bibliothèque (« Domaine public », « CC BY »…) ; vide : un fichier à moi. */
    val license: String = "",
    /** Un son repris sur DINIZ (rien à envoyer : le serveur l'a) ; vide sinon. */
    val soundId: String = "",
) {
    /** Un fichier à moi (ni un morceau de la bibliothèque, ni un son repris). */
    val isMine: Boolean get() = trackId.isEmpty() && soundId.isEmpty()

    /** Ce qu'on écoute : le fichier sur le téléphone, ou le morceau chez sa source. */
    val playableUrl: String? get() = file?.let { android.net.Uri.fromFile(it).toString() } ?: remoteUrl

    /** Prêt pour le serveur : envoyé, ou pris dans la bibliothèque. */
    val isDeclared: Boolean get() = uploadId.isNotEmpty() || trackId.isNotEmpty() || soundId.isNotEmpty()
}

/** Continuer une de mes œuvres dans l'infini : laquelle, et comment la nommer à l'écran. */
/** [subject] : le titre de l'œuvre continuée, sans guillemets ; vide si elle n'en a pas (ou s'il n'est pas connu). */
data class StudioReply(val parentId: String, val subject: String)

/** Une prise de la piste Vidéo du montage : un média de la publication, avec sa coupe et sa vitesse à elle. */
data class StudioClip(
    val id: String = UUID.randomUUID().toString(),
    val itemKey: String,
    val edit: MediaEdit,
    val photoDuration: Double = Montage.PHOTO_DURATION,
)

/** Une photo ou une vidéo posée par-dessus le montage, de [start] à [end] ; centre et largeur en proportion du cadre. */
data class StudioLayer(
    val id: String = UUID.randomUUID().toString(),
    val itemKey: String,
    val start: Double,
    val end: Double,
    val x: Double = 0.5,
    val y: Double = 0.3,
    val width: Double = 0.4,
    /** En degrés, dans le sens des aiguilles. */
    val rotation: Double = 0.0,
)

/**
 * Un morceau de son posé sur le montage : le passage d'un fichier son ([offset], [length]), à [start] (secondes du
 * montage). Couper aux ciseaux donne deux morceaux du même fichier ; la piste reste.
 */
data class StudioSoundPiece(
    val id: String = UUID.randomUUID().toString(),
    val fileId: String,
    val start: Double,
    val offset: Double = 0.0,
    val length: Double,
    val volume: Int = 100,
    val fadeIn: Double = 0.0,
    val fadeOut: Double = 0.0,
    /** La piste Son où il est posé : le mixeur règle chaque piste (volume, muet, baisse sous les autres). */
    val lane: Int = 0,
    /**
     * Les fondus choisis à la main ; ceux qu'on entend ([fadeIn], [fadeOut]) peuvent être plus longs, quand le morceau en
     * croise un autre sur sa piste. Séparés, ils reviennent à ceux-là. `null` : ceux qu'il avait en s'ouvrant.
     */
    val chosenFadeIn: Double? = null,
    val chosenFadeOut: Double? = null,
) {
    val end: Double get() = start + length
}

/** La publication en cours de création : le brouillon (gardé sur le serveur) et ce que le téléphone en montre. */
class StudioSession(val center: PublicationCenter, private val context: Context, draft: PublicationDraft = PublicationDraft()) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    var draft by mutableStateOf(draft)
    /** Une suite dans l'infini : pas de texte, son art au choix ; seul l'auteur continue son œuvre. */
    var reply by mutableStateOf<StudioReply?>(null)
    /** « Utiliser ce son » : la publication part d'un son repris (C20). */
    var isUsingSound by mutableStateOf(false)
    val items = mutableStateListOf<StudioItem>()
    var selected by mutableStateOf(0)
    var sound by mutableStateOf<StudioSound?>(null)
    var isLoading by mutableStateOf(false)
    var message by mutableStateOf<String?>(null)
    private var saving: kotlinx.coroutines.Job? = null
    /** Une seule vidéo montée sur des pistes, plutôt qu'un carrousel. */
    var isMontage by mutableStateOf(false)
    val clips = mutableStateListOf<StudioClip>()
    val layers = mutableStateListOf<StudioLayer>()
    var montageTexts by mutableStateOf<List<TextLayer>>(emptyList())
    var soundStart by mutableStateOf(0.0)
    var soundVolume by mutableStateOf(100)
    var soundFadeIn by mutableStateOf(0.0)
    var soundFadeOut by mutableStateOf(0.0)
    /** Les fichiers son du montage (envoyés au serveur), et les morceaux posés sur ses pistes Son. */
    val soundFiles = androidx.compose.runtime.mutableStateMapOf<String, StudioSound>()
    var sounds by mutableStateOf<List<StudioSoundPiece>>(emptyList())
    /** Le mixeur : les réglages de chaque piste Son, par numéro (une piste absente : 100 %, entendue). */
    var soundLanes by mutableStateOf<List<Montage.SoundLane>>(emptyList())
    /** Le son des prises vidéo, réglé par la ligne « Son de la vidéo » du mixeur. */
    var clipLane by mutableStateOf(Montage.SoundLane())
    /**
     * Des pistes Son seules, sans prise : la musique des photos (jouée en boucle) ou un morceau publié seul, mêlés en un
     * son de [mixLength] secondes, réglées à la seconde près.
     */
    var mixLength by mutableStateOf(30.0)
    /** La durée a été raccourcie exprès (outil Durée) : elle ne suit plus la fin du son le plus long. */
    var mixLengthPinned by mutableStateOf(false)
    /** Annuler / Rétablir dans le montage : l'état d'avant chaque geste. */
    val undoStack = mutableStateListOf<MontageSnapshot>()
    val redoStack = mutableStateListOf<MontageSnapshot>()

    val isTrack: Boolean get() = draft.habillage != null
    /** Rien de choisi ni d'écrit : le studio se referme comme une page au retour dans l'app (DinizResume). */
    val isBlank: Boolean get() = items.isEmpty() && clips.isEmpty() && sound == null && sounds.isEmpty() &&
        draft.habillage == null && draft.page == null && draft.text.isBlank()

    /** Le crédit d'un son repris : posé d'office, il ne se retire pas (Crédits). */
    val reusedSoundCredits: List<String>
        get() {
            val lines = sortedSetOf<String>()
            sounds.forEach { piece -> soundFiles[piece.fileId]?.takeIf { it.soundId.isNotEmpty() }?.let { lines += "♪ " + it.name } }
            sound?.takeIf { it.soundId.isNotEmpty() }?.let { lines += "♪ " + it.name }
            return lines.toList()
        }
    val isDeclared: Boolean get() = items.all { it.uploadId.isNotEmpty() } &&
        (draft.habillage == null || sound?.uploadId?.isNotEmpty() == true || hasSoundMix) &&
        sounds.all { soundFiles[it.fileId]?.isDeclared == true }

    /** Des pistes Son seules (sans prise vidéo) : la musique des photos, ou un morceau monté. */
    val hasSoundMix: Boolean get() = !isMontage && sounds.isNotEmpty()

    /** La plus longue durée des pistes Son seules : une boucle d'une minute sur des photos, un quart d'heure pour un morceau. */
    val mixMaxLength: Double get() = if (isTrack) 900.0 else PASSAGE_SECONDS

    /**
     * La place pour poser un son : la durée du montage vidéo ; la durée choisie pour la musique des photos ; jusqu'à un
     * quart d'heure pour un morceau (il dure jusqu'à la fin de son dernier son).
     */
    val timelineLength: Double get() = when {
        isMontage -> montageDuration
        isTrack -> mixMaxLength
        else -> mixLength
    }

    /** Un morceau dure jusqu'à la fin de son dernier son. */
    fun fitSongLength() {
        if (!isTrack || isMontage) return
        val end = sounds.maxOfOrNull { it.end } ?: return
        mixLength = (Math.round(end * 10) / 10.0).coerceIn(1.0, mixMaxLength)
    }

    /** « Titre » ou « Titre + 2 », et la licence du premier : ce que montrent la pastille et la ligne Son. */
    val mixLabel: String
        get() {
            val names = sounds.map { soundName(it) }.distinct()
            val first = names.firstOrNull() ?: return ""
            val license = sounds.firstOrNull()?.let { soundFiles[it.fileId]?.license }.orEmpty()
            val head = if (names.size > 1) "$first + ${names.size - 1}" else first
            return if (license.isEmpty()) head else "$head · $license"
        }

    /**
     * Commencer des pistes Son seules avec un morceau de la bibliothèque, posé au début : la durée suit le morceau (30 s au
     * plus sur des photos, on la règle ensuite à la seconde près).
     */
    fun startSoundMix(track: app.diniz.core.domain.LibraryTrack) {
        clearSoundMix()
        val heard = if (track.duration > 0) track.duration else 30.0
        mixLength = minOf(heard, if (isTrack) mixMaxLength else 30.0)
        val piece = addLibrarySound(track, 0.0)
        sounds = sounds.map { if (it.id == piece.id) it.copy(length = minOf(heard, mixLength)) else it }
        undoStack.clear()
        redoStack.clear()
        scheduleSave()
    }

    /** Commencer des pistes Son seules avec un de mes fichiers (envoyé en entier) : la durée suit le fichier. */
    suspend fun startSoundMix(uri: Uri) {
        clearSoundMix()
        mixLength = mixMaxLength
        val piece = addMontageSound(uri, 0.0) ?: return
        val heard = soundFileDuration(piece)
        mixLength = minOf(if (heard > 0) heard else 30.0, if (isTrack) mixMaxLength else 30.0)
        sounds = sounds.map { if (it.id == piece.id) it.copy(length = minOf(it.length, mixLength)) else it }
        undoStack.clear()
        redoStack.clear()
        scheduleSave()
    }

    /**
     * Commencer des pistes Son seules avec un son repris sur DINIZ (« Utiliser ce son ») : posé au début, son nom reste sur
     * l'œuvre.
     */
    fun startSoundMix(sound: app.diniz.core.domain.DinizSound) {
        clearSoundMix()
        val fileId = UUID.randomUUID().toString()
        soundFiles[fileId] = StudioSound(
            sound.name, (sound.duration * 1000).toLong(), "", null, remoteUrl = sound.url,
            license = if (sound.authorHandle.isEmpty()) "" else "@${sound.authorHandle}", soundId = sound.id,
        )
        val heard = if (sound.duration > 0) sound.duration else 30.0
        mixLength = minOf(heard, mixMaxLength)
        sounds = listOf(StudioSoundPiece(fileId = fileId, start = 0.0, length = minOf(heard, mixLength)))
        sound.url?.let { keepNearby(fileId, it) }
        scheduleSave()
    }

    /**
     * Le son sera à moi (il naît avec l'œuvre, je le nomme, je dis s'il est ouvert) : des pistes faites d'au moins un
     * fichier à moi, sans son repris (une reprise garde le nom de son auteur).
     */
    val ownsSound: Boolean
        get() {
            val files = sounds.mapNotNull { soundFiles[it.fileId] }
            return hasSoundMix && files.any { it.isMine } && files.all { it.soundId.isEmpty() }
        }

    /** Retirer les pistes Son seules (et l'ancien son unique). */
    fun clearSoundMix() {
        removeSound()
        sounds = emptyList()
        soundFiles.clear()
    }
    val current: StudioItem? get() = items.getOrNull(selected) ?: items.firstOrNull()

    fun update(change: (PublicationDraft) -> PublicationDraft) {
        draft = change(draft)
        scheduleSave()
    }

    /** Ajoute les médias choisis, dans l'ordre ; l'envoi de chaque original part aussitôt. */
    fun add(uris: List<Uri>) = scope.launch {
        isLoading = true
        for (uri in uris) {
            if (items.size >= 10) break
            prepare(uri)?.let { items.add(it) }
        }
        selected = selected.coerceIn(0, max(items.size - 1, 0))
        isLoading = false
        syncMontage()
        scheduleSave()
    }

    /** Change la place d'un média du carrousel. */
    fun moveItem(from: Int, to: Int) {
        if (from !in items.indices || to !in items.indices || from == to) return
        val chosen = items.getOrNull(selected)
        items.add(to, items.removeAt(from))
        selected = chosen?.let { items.indexOf(it) }?.coerceAtLeast(0) ?: selected
        syncMontage()
        scheduleSave()
    }

    fun remove(item: StudioItem) {
        items.remove(item)
        selected = selected.coerceIn(0, max(items.size - 1, 0))
        syncMontage()
        scheduleSave()
    }

    // ─── Montage ───

    /** L'état du montage, pour Annuler / Rétablir. */
    data class MontageSnapshot(
        val clips: List<StudioClip>,
        val layers: List<StudioLayer>,
        val texts: List<TextLayer>,
        val soundStart: Double,
        val soundVolume: Int,
        val soundFadeIn: Double,
        val soundFadeOut: Double,
        val sounds: List<StudioSoundPiece> = emptyList(),
        val mixLength: Double = 30.0,
        val soundLanes: List<Montage.SoundLane> = emptyList(),
        val clipLane: Montage.SoundLane = Montage.SoundLane(),
    )

    var montageSnapshot: MontageSnapshot
        get() = MontageSnapshot(clips.toList(), layers.toList(), montageTexts, soundStart, soundVolume, soundFadeIn, soundFadeOut, sounds, mixLength, soundLanes, clipLane)
        set(value) {
            if (clips.toList() != value.clips) { clips.clear(); clips.addAll(value.clips) }
            if (layers.toList() != value.layers) { layers.clear(); layers.addAll(value.layers) }
            montageTexts = value.texts
            soundStart = value.soundStart
            soundVolume = value.soundVolume
            soundFadeIn = value.soundFadeIn
            soundFadeOut = value.soundFadeOut
            sounds = value.sounds
            mixLength = value.mixLength
            soundLanes = value.soundLanes
            clipLane = value.clipLane
        }

    /** Avant chaque geste qui change le montage : l'état d'avant part dans « Annuler ». */
    fun checkpoint() {
        val now = montageSnapshot
        if (undoStack.lastOrNull() == now) return
        undoStack.add(now)
        if (undoStack.size > 60) undoStack.removeAt(0)
        redoStack.clear()
    }

    fun undo() {
        val previous = undoStack.removeLastOrNull() ?: return
        redoStack.add(montageSnapshot)
        montageSnapshot = previous
        scheduleSave()
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.add(montageSnapshot)
        montageSnapshot = next
        scheduleSave()
    }

    /** Annuler un outil en mode, ou un geste qui n'a rien changé : retour à cet état, sans trace dans « Annuler ». */
    fun revert(to: MontageSnapshot) {
        montageSnapshot = to
        if (undoStack.lastOrNull() == to) undoStack.removeAt(undoStack.lastIndex)
        scheduleSave()
    }

    fun item(key: String): StudioItem? = items.firstOrNull { it.key == key }

    // ─── Les règles du montage (planche M4) : voir MontageRules ───

    /**
     * Toutes les prises sont là, avec leur durée : avant, la durée du film n'est pas encore connue et rien ne doit être
     * rogné ni retiré (un brouillon qu'on rouvre charge ses vidéos un instant).
     */
    val montageIsLoaded: Boolean
        get() = clips.all { clip -> item(clip.itemKey)?.let { !it.isVideo || it.durationMs > 0 } ?: false }

    /** Ce qui est posé sur le film, tel quel. */
    private val placed: MontageRules.Placed get() = MontageRules.Placed(layers.toList(), montageTexts, sounds)

    private fun applyPlaced(placed: MontageRules.Placed) {
        if (layers.toList() != placed.layers) {
            layers.clear()
            layers.addAll(placed.layers)
        }
        if (montageTexts != placed.texts) montageTexts = placed.texts
        if (sounds != placed.sounds) sounds = placed.sounds
    }

    /**
     * Après un changement des prises (déplacée, rognée, ralentie, ajoutée, retirée) : chaque élément et chaque texte garde
     * sa place dans la prise où il commençait ; puis rien ne dépasse le film. [before] : le montage d'avant.
     */
    fun settleMontage(before: MontageSnapshot) {
        if (!isMontage || !montageIsLoaded) return
        applyPlaced(
            MontageRules.settle(
                before.clips, MontageRules.Placed(before.layers, before.texts, before.sounds), clips.toList(), placed, ::duration,
            ),
        )
        fitMontageToFilm()
    }

    /**
     * Rien ne dépasse le film, et tout tombe sur une image : ce qui finit après la dernière prise est rogné, ce qui
     * commence après est retiré (« Annuler » le rend). Les pistes Son seules (musique des photos) n'ont pas de film.
     */
    fun fitMontageToFilm() {
        if (!isMontage || clips.isEmpty() || !montageIsLoaded) return
        applyPlaced(MontageRules.fit(montageDuration, placed))
    }

    // ─── Les pistes Son et le mixeur (planches S1, S1b, S3 ; règles S4) : voir MontageRules ───

    /** Les réglages d'une piste ; une piste que le mixeur n'a pas touchée : 100 %, entendue, ne baisse pas. */
    fun lane(index: Int): Montage.SoundLane = MontageRules.lane(soundLanes, index)

    /** Change les réglages d'une piste (le mixeur) ; le brouillon les garde. « Annuler » : le geste appelle [checkpoint]. */
    fun setLane(index: Int, change: (Montage.SoundLane) -> Montage.SoundLane) {
        if (index !in 0 until Montage.SOUND_LANES) return
        val lanes = soundLanes.toMutableList()
        while (lanes.size <= index) lanes.add(Montage.SoundLane())
        lanes[index] = change(lanes[index])
        soundLanes = lanes
        scheduleSave()
    }

    /** Change la ligne « Son de la vidéo » du mixeur ; le brouillon la garde. « Annuler » : le geste appelle [checkpoint]. */
    fun setClipLane(change: (Montage.SoundLane) -> Montage.SoundLane) {
        clipLane = change(clipLane)
        scheduleSave()
    }

    /** Le montage a-t-il du son de prise (une vidéo) ? Sa ligne n'apparaît dans le mixeur que dans ce cas. */
    val hasClipSound: Boolean get() = isMontage && clips.any { item(it.itemKey)?.isVideo == true }

    /**
     * Ce qu'on entend du montage à [at], comme à la sortie : les pistes Son passées au mixeur et le son des prises passé
     * par sa ligne (voir [MontageRules.heardMontage]), avec leurs fichiers et leurs vitesses.
     */
    fun heardMontage(at: Double, solo: Int?): ClipAudio {
        val clip = clipAudio()
        return ClipAudio(MontageRules.heardMontage(sounds, soundLanes, clipLane, clip.pieces, at, solo), clip.files + soundFiles, clip.rates)
    }

    /** La première piste où un morceau de [start] à [end] tient sans en chevaucher un autre ; la dernière sinon. */
    fun freeLane(start: Double, end: Double, ignoring: String? = null): Int = MontageRules.freeLane(sounds, start, end, ignoring)

    /**
     * Ce qu'on entend à cet instant, comme à la sortie : chaque morceau au volume de sa piste ; une piste muette se tait ;
     * « Seule » ([solo], écoute seulement) fait taire les autres ; une piste qui baisse sous les autres descend au quart
     * dès qu'une autre piste ou le son des prises ([clipsSpeak]) se fait entendre.
     */
    fun audibleSounds(at: Double, solo: Int?, clipsSpeak: Boolean): List<StudioSoundPiece> =
        MontageRules.audible(sounds, soundLanes, at, solo, clipsSpeak)

    /**
     * Deux morceaux d'une même piste qui se chevauchent se fondent l'un dans l'autre (fondu croisé, règle 7), et un fondu
     * ne dépasse jamais la moitié de son morceau ni dix secondes. Le croisement ne fait qu'allonger les fondus choisis.
     */
    fun settleSoundFades() {
        val settled = MontageRules.settleFades(MontageRules.settleLanes(sounds))
        if (settled != sounds) sounds = settled
    }

    /**
     * Une piste joue un morceau à la fois, deux le temps d'un fondu croisé, jamais plus ; [moved] (le morceau qu'on vient
     * de bouger) cède la place : il va sur la piste la plus proche où il tient, sinon se cale juste après son voisin.
     */
    fun settleLanes(moved: String? = null) {
        val settled = MontageRules.settleLanes(sounds, moved)
        if (settled != sounds) sounds = settled
    }

    /** Jusqu'où tirer les bords d'un morceau sans couvrir ses voisins de piste plus que d'un fondu croisé. */
    fun edgeBounds(piece: StudioSoundPiece): Pair<Double, Double> = MontageRules.edgeBounds(sounds, piece)

    /** Un fondu choisi à la main (outil Volume et fondus, ou les pastilles sur le morceau), puis les règles des fondus. */
    fun chooseFade(id: String, fadeIn: Double? = null, fadeOut: Double? = null) {
        sounds = sounds.map { piece ->
            if (piece.id != id) return@map piece
            var chosen = piece
            if (fadeIn != null) chosen = chosen.copy(chosenFadeIn = fadeIn, fadeIn = fadeIn)
            if (fadeOut != null) chosen = chosen.copy(chosenFadeOut = fadeOut, fadeOut = fadeOut)
            chosen
        }
        settleSoundFades()
    }

    /** Le son des prises vidéo : les morceaux, leurs fichiers (les vidéos) et la vitesse de chacun. */
    data class ClipAudio(val pieces: List<StudioSoundPiece>, val files: Map<String, StudioSound>, val rates: Map<String, Double>)

    /**
     * Le son des prises vidéo, comme au rendu (règle 9) : chaque prise est un morceau de son à sa place dans le film, à son
     * volume, avec ses fondus et à sa vitesse. Joué avec les pistes Son pendant la lecture, et dans l'Aperçu.
     */
    fun clipAudio(): ClipAudio {
        val list = clips.toList()
        val pieces = MontageRules.clipSounds(list, ::duration) { clip -> item(clip.itemKey)?.let { it.isVideo && it.videoUri != null } == true }
        val files = pieces.mapNotNull { piece ->
            val item = item(piece.fileId) ?: return@mapNotNull null
            piece.fileId to StudioSound("", item.durationMs, "", null, remoteUrl = item.videoUri.toString())
        }.toMap()
        val speeds = list.associate { it.id to it.edit.speed }
        return ClipAudio(pieces, files, pieces.associate { it.id to (speeds[it.id] ?: 1.0) })
    }

    /** La durée d'une prise dans le montage : une photo, le temps choisi ; une vidéo, le passage gardé à sa vitesse. */
    fun duration(clip: StudioClip): Double {
        val item = item(clip.itemKey)
        if (item == null || !item.isVideo) return clip.photoDuration
        val end = if (clip.edit.trimEnd > 0) clip.edit.trimEnd else item.durationMs / 1000.0
        return ((end - clip.edit.trimStart) / clip.edit.speed).coerceAtLeast(0.1)
    }

    val montageDuration: Double get() = clips.sumOf { duration(it) }

    /** Quand commence la prise [index], en secondes du montage. */
    fun startOf(index: Int): Double = clips.take(index).sumOf { duration(it) }

    /** La prise sous cet instant, et l'instant dans cette prise. */
    fun clipAt(time: Double): Pair<Int, Double>? {
        var start = 0.0
        clips.forEachIndexed { index, clip ->
            val length = duration(clip)
            if (time < start + length || index == clips.lastIndex) return index to (time - start).coerceIn(0.0, length)
            start += length
        }
        return null
    }

    /** Passer en montage : chaque média devient une prise, dans l'ordre (les retouches suivent). */
    fun startMontage() {
        if (clips.isEmpty()) clips.addAll(items.map { StudioClip(itemKey = it.key, edit = it.edit) })
        isMontage = true
        syncMontage()
        adoptDraftSound()
        scheduleSave()
    }

    fun stopMontage() {
        isMontage = false
        scheduleSave()
    }

    /** Les médias ont changé : un média nouveau devient une prise à la fin ; ce dont le média a disparu s'en va. */
    fun syncMontage() {
        if (!isMontage) return
        val present = items.map { it.key }.toSet()
        clips.removeAll { it.itemKey !in present }
        layers.removeAll { it.itemKey !in present }
        val used = clips.map { it.itemKey }.toSet() + layers.map { it.itemKey }
        clips.addAll(items.filter { it.key !in used }.map { StudioClip(itemKey = it.key, edit = it.edit) })
    }

    /** Un média ajouté depuis le montage (une prise ou un élément par-dessus) : préparé et envoyé comme les autres. */
    suspend fun addMedia(uri: Uri): StudioItem? {
        if (items.size >= 10) {
            message = tr("Une publication utilise 10 médias au plus.")
            return null
        }
        return prepare(uri)?.also { items.add(it) }
    }

    private fun montagePayload(): Montage {
        fun upload(key: String) = item(key)?.uploadId?.takeIf { it.isNotEmpty() }
        return Montage(
            clips = clips.mapNotNull { c -> upload(c.itemKey)?.let { Montage.Clip(uploadId = it, edit = c.edit, photoDuration = c.photoDuration) } },
            layers = layers.mapNotNull { l ->
                upload(l.itemKey)?.let { Montage.Layer(uploadId = it, start = l.start, end = l.end, x = l.x, y = l.y, width = l.width, rotation = l.rotation) }
            },
            texts = montageTexts,
            soundStart = soundStart,
            soundVolume = soundVolume,
            soundFadeIn = soundFadeIn,
            soundFadeOut = soundFadeOut,
            sounds = sounds.mapNotNull { piece ->
                soundFiles[piece.fileId]?.takeIf { it.isDeclared }?.let {
                    Montage.Sound(
                        uploadId = if (it.isMine) it.uploadId else "", trackId = it.trackId, soundId = it.soundId, start = piece.start,
                        offset = piece.offset, length = piece.length, volume = piece.volume, fadeIn = piece.fadeIn, fadeOut = piece.fadeOut,
                        lane = piece.lane,
                    )
                }
            },
            lanes = soundLanes,
            clipLane = clipLane,
        )
    }

    fun edit(item: StudioItem, change: (MediaEdit) -> MediaEdit) {
        item.edit = change(item.edit)
        scheduleSave()
    }

    private suspend fun prepare(uri: Uri): StudioItem? = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val mime = resolver.getType(uri) ?: return@withContext null
        val bytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: return@withContext null
        if (mime.startsWith("video/")) {
            val retriever = MediaMetadataRetriever()
            val item = runCatching {
                retriever.setDataSource(context, uri)
                val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toInt() ?: 9
                val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toInt() ?: 16
                val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toInt() ?: 0
                val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() ?: 0L
                val (width, height) = if (rotation % 180 != 0) h to w else w to h
                StudioItem(true, retriever.frameAtTime, uri, width, height, duration, source = uri)
            }.getOrNull()
            retriever.release()
            item?.also { send(it, bytes, if (mime == "video/mp4") "video/mp4" else "video/quicktime") }
        } else {
            val preview = StudioLook.decode(context, uri) ?: return@withContext null
            // Le serveur lit JPEG, PNG et WebP : une photo HEIC part en JPEG.
            val payload = if (mime in setOf("image/jpeg", "image/png", "image/webp")) bytes to mime else {
                val full = StudioLook.decode(bytes, 4096) ?: preview
                java.io.ByteArrayOutputStream().also { full.compress(Bitmap.CompressFormat.JPEG, 94, it) }.toByteArray() to "image/jpeg"
            }
            StudioItem(false, preview, null, preview.width, preview.height, 0, source = uri).also { send(it, payload.first, payload.second) }
        }
    }

    private fun send(item: StudioItem, bytes: ByteArray, mime: String) = scope.launch {
        try {
            item.uploadId = center.uploads.enqueue(bytes, mime)
            scheduleSave()
        } catch (rejected: DinizFailure.Rejected) {
            message = rejected.message
            remove(item)
        } catch (_: Exception) {
            message = tr("Pas de réseau : l'envoi partira dès son retour.")
        }
    }

    /** Un fichier audio : `passage` le pose sur les photos (30 secondes), sinon c'est le morceau entier, publié seul. */
    /** Le son choisi avant le montage devient un morceau de sa piste Son (une seule façon de poser un son). */
    private fun adoptDraftSound() {
        val chosen = sound ?: return
        if (!isMontage || sounds.isNotEmpty() || !chosen.isDeclared) return
        val fileId = UUID.randomUUID().toString()
        soundFiles[fileId] = chosen
        val heard = if (chosen.durationMs > 0) chosen.durationMs / 1000.0 else montageDuration
        sounds = listOf(
            StudioSoundPiece(
                fileId = fileId, start = soundStart, offset = if (chosen.trackId.isEmpty()) 0.0 else draft.soundStart,
                length = max(minOf(heard, montageDuration - soundStart), 0.5), volume = soundVolume, fadeIn = soundFadeIn, fadeOut = soundFadeOut,
            ),
        )
        sound = null
        draft = draft.copy(soundUploadId = "", soundTrackId = "", soundStart = 0.0)
    }

    /** Un son ajouté au montage : lu, envoyé, posé à [start] sur une piste Son (une nouvelle s'il le faut). */
    suspend fun addMontageSound(uri: Uri, start: Double): StudioSoundPiece? {
        val (file, bytes, mime) = readSound(uri) ?: return null
        val fileId = UUID.randomUUID().toString()
        soundFiles[fileId] = file
        val heard = if (file.durationMs > 0) file.durationMs / 1000.0 else timelineLength
        val placed = StudioSoundPiece(fileId = fileId, start = start, length = max(minOf(heard, timelineLength - start), 0.5))
        // Sur la première piste libre à cet endroit (règle : pas de chevauchement imprévu sur une piste).
        val piece = placed.copy(lane = freeLane(placed.start, placed.end))
        checkpoint()
        sounds = sounds + piece
        try {
            val id = center.uploads.enqueue(bytes, mime)
            soundFiles[fileId] = file.copy(uploadId = id)
            scheduleSave()
        } catch (rejected: DinizFailure.Rejected) {
            message = rejected.message
            sounds = sounds.filterNot { it.fileId == fileId }
            return null
        } catch (_: Exception) {
            // Un son du montage qui ne part pas est retiré : la publication ne doit pas l'attendre.
            message = tr("Le son n'a pas pu être envoyé.")
            sounds = sounds.filterNot { it.fileId == fileId }
            return null
        }
        return piece
    }

    /** Un morceau de la bibliothèque libre posé à [start] sur une piste Son : rien à envoyer. */
    /** Un son repris sur DINIZ posé à [start] sur une piste : rien à envoyer, son nom reste. */
    fun addReusedSound(card: app.diniz.core.domain.SoundCard, start: Double): StudioSoundPiece {
        val fileId = soundFiles.entries.firstOrNull { it.value.soundId == card.id }?.key ?: UUID.randomUUID().toString()
        soundFiles[fileId] = StudioSound(
            card.name, (card.duration * 1000).toLong(), "", soundFiles[fileId]?.file, remoteUrl = card.url,
            license = "@${card.authorHandle}", soundId = card.id,
        )
        card.url?.let { keepNearby(fileId, it) }
        val heard = if (card.duration > 0) card.duration else timelineLength
        val placed = StudioSoundPiece(fileId = fileId, start = start, length = max(minOf(heard, timelineLength - start), 0.5))
        // Sur la première piste libre à cet endroit (règle : pas de chevauchement imprévu sur une piste).
        val piece = placed.copy(lane = freeLane(placed.start, placed.end))
        checkpoint()
        sounds = sounds + piece
        scheduleSave()
        return piece
    }

    fun addLibrarySound(track: app.diniz.core.domain.LibraryTrack, start: Double): StudioSoundPiece {
        val fileId = soundFiles.entries.firstOrNull { it.value.trackId == track.id }?.key ?: UUID.randomUUID().toString()
        soundFiles[fileId] = StudioSound(
            track.title, (track.duration * 1000).toLong(), "", null, trackId = track.id, remoteUrl = track.url, license = track.licenseLabel,
        )
        keepNearby(fileId, track.url)
        val heard = if (track.duration > 0) track.duration else timelineLength
        val placed = StudioSoundPiece(fileId = fileId, start = start, length = max(minOf(heard, timelineLength - start), 0.5))
        // Sur la première piste libre à cet endroit (règle : pas de chevauchement imprévu sur une piste).
        val piece = placed.copy(lane = freeLane(placed.start, placed.end))
        checkpoint()
        sounds = sounds + piece
        scheduleSave()
        return piece
    }

    /**
     * Un morceau de la bibliothèque, gardé sur le téléphone le temps de la création : il se lit et se cale sans attendre le
     * réseau (le serveur, lui, le reprend chez sa source).
     */
    private fun keepNearby(fileId: String, url: String) {
        if (soundFiles[fileId]?.file != null || url.isEmpty()) return
        scope.launch {
            val kept = withContext(Dispatchers.IO) {
                runCatching {
                    // L'extension du dernier segment de l'adresse, s'il en a une (un son envoyé n'en a pas toujours).
                    val extension = Uri.parse(url).lastPathSegment.orEmpty().substringAfterLast('.', "")
                        .takeIf { it.length in 2..4 && it.all(Char::isLetterOrDigit) } ?: "mp3"
                    val target = File(context.cacheDir, "morceau-${UUID.randomUUID()}.$extension") // i18n: nom de fichier
                    java.net.URL(url).openStream().use { input -> target.outputStream().use { input.copyTo(it) } }
                    // Un son rouvert ne disait pas sa durée : le fichier, lui, la donne.
                    val duration = runCatching {
                        MediaMetadataRetriever().run {
                            try {
                                setDataSource(target.path)
                                extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                            } finally {
                                release()
                            }
                        }
                    }.getOrNull() ?: 0L
                    target to duration
                }.getOrNull()
            } ?: return@launch
            soundFiles[fileId]?.let { soundFiles[fileId] = it.copy(file = kept.first, durationMs = if (it.durationMs > 0) it.durationMs else kept.second) }
        }
    }

    fun soundName(piece: StudioSoundPiece): String = soundFiles[piece.fileId]?.name ?: tr("Son")

    /** La durée du fichier d'un morceau, en secondes (0 : inconnue). */
    fun soundFileDuration(piece: StudioSoundPiece): Double = (soundFiles[piece.fileId]?.durationMs ?: 0L) / 1000.0

    /** Un fichier son choisi : ses octets, sa durée, son nom et le type que le serveur accepte. */
    private suspend fun readSound(uri: Uri): Triple<StudioSound, ByteArray, String>? {
        val resolver = context.contentResolver
        val mime = resolver.getType(uri) ?: "audio/mpeg"
        val accepted = when {
            mime.contains("mpeg") || mime.contains("mp3") -> "audio/mpeg"
            mime.contains("aac") -> "audio/aac"
            else -> "audio/mp4"
        }
        // Un fichier qu'on ne peut pas lire jusqu'au bout : « Le son n'a pas pu être préparé. »
        val read = withContext(Dispatchers.IO) {
            runCatching {
                val bytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: return@runCatching null
                bytes to File(context.cacheDir, "son-${UUID.randomUUID()}").apply { writeBytes(bytes) }
            }.getOrNull()
        }
        if (read == null) {
            message = tr("Le son n'a pas pu être préparé.")
            return null
        }
        val (bytes, file) = read
        val duration = withContext(Dispatchers.IO) {
            runCatching {
                MediaMetadataRetriever().run {
                    try {
                        setDataSource(file.path)
                        extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                    } finally {
                        release()
                    }
                }
            }.getOrNull() ?: 0L
        }
        // Sans durée, ce n'est pas un son qu'on sait lire : il est refusé, comme sur l'iPhone.
        if (duration <= 0L) {
            file.delete()
            message = tr("Ce son est illisible.")
            return null
        }
        val name = resolver.query(uri, null, null, null, null)?.use { c ->
            val column = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (column >= 0 && c.moveToFirst()) c.getString(column).substringBeforeLast('.') else null
        } ?: tr("Son")
        return Triple(StudioSound(name, duration, "", file), bytes, accepted)
    }

    fun removeSound() {
        sound = null
        update { it.copy(soundUploadId = "", soundTrackId = "", soundStart = 0.0, soundLength = PASSAGE_SECONDS) }
    }

    /** Rouvrir un brouillon : ses originaux sont relus pour l'aperçu. */
    fun reopen() = scope.launch {
        isLoading = true
        items.clear()
        for (ref in draft.media) {
            val url = ref.url
            if (ref.kind == "video" && url != null) {
                // Sa durée, sa taille et sa première image : sans elles, la durée du montage n'est pas connue.
                val facts = withContext(Dispatchers.IO) {
                    val retriever = MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(url, emptyMap())
                        val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 9
                        val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 16
                        val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                        val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                        val poster = retriever.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 1200, 1200)
                        val (width, height) = if (rotation % 180 != 0) h to w else w to h
                        StudioItem(true, poster, Uri.parse(url), width, height, duration, ref.uploadId, ref.edit)
                    } catch (_: Exception) {
                        null
                    } finally {
                        runCatching { retriever.release() }
                    }
                }
                items.add(facts ?: StudioItem(true, null, Uri.parse(url), 9, 16, 0, ref.uploadId, ref.edit))
            } else {
                val bitmap = url?.let { withContext(Dispatchers.IO) { runCatching { java.net.URL(it).readBytes() }.getOrNull() } }?.let { StudioLook.decode(it) }
                items.add(StudioItem(false, bitmap, null, bitmap?.width ?: 4, bitmap?.height ?: 5, 0, ref.uploadId, ref.edit))
            }
        }
        if (draft.soundUploadId.isNotEmpty()) {
            sound = StudioSound(tr("Son choisi"), 0, draft.soundUploadId, null)
        } else if (draft.soundTrackId.isNotEmpty()) {
            sound = StudioSound(tr("Morceau libre"), 0, "", null, trackId = draft.soundTrackId)
        }
        val montage = draft.montage
        // Un montage, ou des pistes Son seules (la musique de photos, un morceau) : rouvert, on retrouve tout.
        if (!montage.isEmpty || montage.sounds.isNotEmpty()) {
            val byUpload = items.associateBy { it.uploadId }
            clips.clear()
            clips.addAll(montage.clips.mapNotNull { c -> byUpload[c.uploadId]?.let { StudioClip(itemKey = it.key, edit = c.edit, photoDuration = c.photoDuration) } })
            layers.clear()
            layers.addAll(
                montage.layers.mapNotNull { l ->
                    byUpload[l.uploadId]?.let { StudioLayer(itemKey = it.key, start = l.start, end = l.end, x = l.x, y = l.y, width = l.width, rotation = l.rotation) }
                },
            )
            montageTexts = montage.texts
            soundStart = montage.soundStart
            soundVolume = montage.soundVolume
            soundFadeIn = montage.soundFadeIn
            soundFadeOut = montage.soundFadeOut
            val files = mutableMapOf<String, String>()
            soundFiles.clear()
            sounds = montage.sounds.map { piece ->
                val key = when {
                    piece.soundId.isNotEmpty() -> "s:${piece.soundId}"
                    piece.trackId.isEmpty() -> piece.uploadId
                    else -> "t:${piece.trackId}"
                }
                val fileId = files.getOrPut(key) {
                    UUID.randomUUID().toString().also {
                        val name = when {
                            piece.soundId.isNotEmpty() -> tr("Son repris")
                            piece.trackId.isEmpty() -> tr("Son")
                            else -> tr("Morceau libre")
                        }
                        // Un son envoyé : là où le serveur le garde, pour l'écouter et lire son onde (sur le téléphone).
                        val remote = if (piece.trackId.isEmpty() && piece.soundId.isEmpty()) draft.soundFileUrls[piece.uploadId] else null
                        soundFiles[it] = StudioSound(name, 0, piece.uploadId, null, trackId = piece.trackId, remoteUrl = remote, soundId = piece.soundId)
                        remote?.let { url -> keepNearby(it, url) }
                    }
                }
                StudioSoundPiece(
                    fileId = fileId, start = piece.start, offset = piece.offset, length = piece.length, volume = piece.volume,
                    fadeIn = piece.fadeIn, fadeOut = piece.fadeOut, lane = piece.lane.coerceIn(0, Montage.SOUND_LANES - 1),
                )
            }
            soundLanes = montage.lanes
            clipLane = montage.clipLane
            // Un brouillon d'avant le mixeur : tous ses morceaux sur la piste 1, même ceux qui se chevauchent. Ils sont rangés
            // une fois sur des pistes distinctes, pour qu'un chevauchement ne devienne pas un fondu croisé.
            if (montage.lanes.isEmpty() && sounds.all { it.lane == 0 }) sounds = MontageRules.arrangeLanes(sounds)
            // Un brouillon d'une version d'avant la règle : une piste ne joue jamais plus de deux morceaux à la fois.
            settleLanes()
            isMontage = clips.isNotEmpty()
            if (clips.isEmpty() && sounds.isNotEmpty()) mixLength = draft.soundLength
            adoptDraftSound()
        }
        isLoading = false
    }

    // ─── Enregistrer au fil de l'eau ───

    fun scheduleSave() {
        saving?.cancel()
        saving = scope.launch {
            delay(700)
            save()
        }
    }

    suspend fun flush() {
        saving?.cancel()
        save()
    }

    private suspend fun save() {
        // Rien à garder tant que rien n'est choisi ni écrit ; une page (Un texte) se garde dès qu'elle existe.
        if (items.isEmpty() && sound == null && sounds.isEmpty() && draft.page == null) return
        repeat(3) {
            val outgoing = draft.copy(
                media = items.filter { it.uploadId.isNotEmpty() }.map { DraftMediaRef(it.uploadId, it.edit) },
                // Un montage : une seule vidéo faite de ces médias ; des pistes Son seules : mêlées en un son de la durée
                // choisie ; sinon un carrousel (montage vide).
                montage = when {
                    isMontage -> montagePayload()
                    // Le son seul garde aussi le mixeur (les réglages de chaque piste), pas seulement ses morceaux.
                    hasSoundMix -> montagePayload().let { Montage(sounds = it.sounds, lanes = it.lanes) }
                    else -> Montage()
                },
                soundLength = if (hasSoundMix) mixLength else draft.soundLength,
            )
            try {
                val saved = center.repository.save(outgoing)
                draft = draft.copy(version = saved.version, state = saved.state)
                return
            } catch (_: DraftConflict) {
                // Un autre appareil l'a modifié : on reprend sa version, la nôtre l'emporte.
                val fresh = runCatching { center.repository.draft(draft.id) }.getOrNull() ?: return
                draft = draft.copy(version = fresh.version)
            } catch (_: Exception) {
                return // hors ligne : le brouillon partira au prochain changement
            }
        }
    }
}

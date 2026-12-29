package app.diniz.core.designsystem.studio

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Les deux tailles d'image du montage. */
internal enum class FrameSize(val side: Int, val step: Double, val option: Int) {
    /** L'aperçu : 720 px au plus, au dixième de seconde, l'image la plus proche. */
    PREVIEW(720, 0.1, MediaMetadataRetriever.OPTION_CLOSEST),
    /** Une vignette de la frise : 160 px, à la demi-seconde, l'image clé voisine (rien à décoder en plus). */
    THUMB(160, 0.5, MediaMetadataRetriever.OPTION_CLOSEST_SYNC),
}

/**
 * Les images des vidéos du montage : une seule réserve pour toute l'app, partagée par l'atelier et l'Aperçu. Le décodeur
 * vidéo du téléphone est partagé par tout le système : le saturer fige l'appareil entier (l'iPhone l'a montré à 1,7 Go).
 * D'où : un lecteur par vidéo et par taille, réutilisé, huit au plus (les plus anciens libérés) ; deux images tirées à
 * la fois au plus, les autres en file ; une demande devenue inutile (l'écran a changé d'instant) abandonnée avant de
 * décoder ; une mémoire bornée à 64 Mo, comptée en octets.
 */
internal object MontageFrameReserve {
    private const val MAX_DECODERS = 8
    private const val PARALLEL = 2

    private val cache = object : LruCache<String, Bitmap>(64 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }

    /** Un lecteur d'une vidéo, pour une taille : un seul tirage à la fois. */
    private class Decoder(val uri: Uri) {
        val lock = Mutex()
        var retriever: MediaMetadataRetriever? = null
        var users = 0
        var broken = false
    }

    private val decoders = LinkedHashMap<String, Decoder>(16, 0.75f, true)
    private val registry = Mutex()
    private val permits = Semaphore(PARALLEL)

    /** L'instant réellement tiré : arrondi au pas de la taille (on ne décode jamais deux fois presque la même image). */
    fun slot(time: Double, size: FrameSize): Double = Math.round(max(time, 0.0) / size.step) * size.step

    private fun key(uri: Uri, slot: Double, size: FrameSize) = "$uri@${Math.round(slot * 10)}${size.name}"

    /** L'image déjà tirée, s'il y en a une. */
    fun cached(uri: Uri, time: Double, size: FrameSize): Bitmap? = cache.get(key(uri, slot(time, size), size))

    suspend fun load(context: Context, uri: Uri, time: Double, size: FrameSize): Bitmap? {
        val slot = slot(time, size)
        val id = key(uri, slot, size)
        cache.get(id)?.let { return it }
        return permits.withPermit {
            // Attendu longtemps derrière d'autres : si la demande n'a plus lieu d'être, on ne décode rien.
            kotlin.coroutines.coroutineContext.ensureActive()
            cache.get(id)?.let { return@withPermit it }
            val decoder = registry.withLock {
                decoders.getOrPut("$uri#${size.name}") { Decoder(uri) }.also {
                    it.users++
                    evict()
                }
            }
            try {
                decoder.lock.withLock {
                    withContext(Dispatchers.IO) { decode(context.applicationContext, decoder, slot, size) }
                }
            } finally {
                registry.withLock {
                    decoder.users--
                    // Un lecteur qui a échoué est refait à la demande suivante.
                    if (decoder.broken && decoder.users == 0 && decoders.entries.removeAll { it.value === decoder }) close(decoder)
                    evict()
                }
            }?.also { cache.put(id, it) }
        }
    }

    private fun decode(context: Context, decoder: Decoder, slot: Double, size: FrameSize): Bitmap? = try {
        val retriever = decoder.retriever ?: MediaMetadataRetriever().also { opened ->
            try {
                val uri = decoder.uri
                if (uri.scheme == "http" || uri.scheme == "https") opened.setDataSource(uri.toString(), emptyMap()) else opened.setDataSource(context, uri)
            } catch (error: Exception) {
                runCatching { opened.release() }
                throw error
            }
            decoder.retriever = opened
        }
        retriever.getScaledFrameAtTime((slot * 1_000_000).toLong(), size.option, size.side, size.side)
    } catch (_: Exception) {
        decoder.broken = true
        null
    }

    /** Au-delà de huit lecteurs : les plus anciens qui ne servent pas sont libérés. */
    private fun evict() {
        val iterator = decoders.entries.iterator()
        while (decoders.size > MAX_DECODERS && iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.value.users == 0) {
                iterator.remove()
                close(entry.value)
            }
        }
    }

    private fun close(decoder: Decoder) {
        decoder.retriever?.let { runCatching { it.release() } }
        decoder.retriever = null
    }

    /** L'écran du montage s'en va : les lecteurs qui ne servent pas se ferment (les images restent en mémoire). */
    suspend fun trim() {
        registry.withLock {
            val iterator = decoders.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                if (entry.value.users == 0) {
                    iterator.remove()
                    close(entry.value)
                }
            }
        }
    }
}

/** Une taille de la réserve, pour un écran. */
internal class MontageFrames(private val context: Context, private val size: FrameSize) {
    fun slot(time: Double): Double = MontageFrameReserve.slot(time, size)
    fun cached(uri: Uri, time: Double): Bitmap? = MontageFrameReserve.cached(uri, time, size)
    suspend fun load(uri: Uri, time: Double): Bitmap? = MontageFrameReserve.load(context, uri, time, size)
}

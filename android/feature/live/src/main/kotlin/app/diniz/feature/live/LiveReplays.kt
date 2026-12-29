package app.diniz.feature.live

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import app.diniz.core.designsystem.studio.StudioUploads
import app.diniz.core.domain.DinizFailure
import app.diniz.core.domain.PublicationRepository
import app.diniz.core.domain.StreamRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Les rediffusions en route, comme LiveReplays.swift : l'enregistrement part par la file d'envoi des originaux (par
 * morceaux, repris après une coupure ou au prochain lancement), puis devient une story dès que le serveur l'a reçu en
 * entier. Écrites sur l'appareil : une rediffusion interrompue repart au lancement suivant ou au retour du réseau.
 *
 * Tant que la file ne l'a pas pris (le serveur injoignable au moment de l'envoi), l'enregistrement reste sur le
 * téléphone, dans un dossier à lui : il n'est effacé qu'une fois copié dans la file, ou refusé par le serveur.
 *
 * [scope] vit autant que l'app : c'est aussi là que se termine un direct quand on quitte son écran.
 */
@Singleton
class LiveReplays @Inject constructor(
    @ApplicationContext context: Context,
    internal val streams: StreamRepository,
    private val publications: PublicationRepository,
) {
    private data class Pending(val streamId: String, val uploadId: String)

    /** Un enregistrement que la file d'envoi n'a pas encore pris : son nom dans [directory]. */
    private data class Waiting(val streamId: String, val file: String)

    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val preferences = context.getSharedPreferences("app.diniz.live", Context.MODE_PRIVATE) // i18n: nom de fichier
    private val pending = read().toMutableList()
    private val waiting = readWaiting().toMutableList()
    /** Hors du cache (que le système peut vider) tant qu'un enregistrement n'est pas dans la file d'envoi. */
    private val directory = File(context.filesDir, "DinizReplays").apply { mkdirs() } // i18n: nom de dossier
    private var uploads: StudioUploads? = null
    private var pump: Job? = null
    private var isHanding = false

    init {
        // Le réseau revient : ce qui attendait repart.
        runCatching {
            context.getSystemService(ConnectivityManager::class.java)?.registerDefaultNetworkCallback(
                object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        scope.launch { resume() }
                    }
                },
            )
        }
    }

    /** La file d'envoi de l'app (celle des publications) ; les rediffusions en attente repartent (au lancement). */
    fun attach(uploads: StudioUploads) {
        this.uploads = uploads
        resume()
    }

    /**
     * Envoie l'enregistrement d'un direct terminé ; il devient sa story une fois reçu. Sans réseau, il attend sur le
     * téléphone et repart plus tard.
     */
    internal fun send(file: File, streamId: String) {
        scope.launch {
            val name = "${UUID.randomUUID()}.mp4" // i18n: nom de fichier
            val kept = File(directory, name)
            val moved = withContext(Dispatchers.IO) {
                file.renameTo(kept) || runCatching { file.copyTo(kept, overwrite = true); file.delete() }.isSuccess
            }
            if (!moved) {
                // Pas de place pour le garder : il part tout de suite, ou il est perdu.
                val uploads = uploads
                if (uploads != null) {
                    runCatching { uploads.enqueue(Uri.fromFile(file), "video/mp4") }.onSuccess { // i18n: type de fichier
                        pending.add(Pending(streamId, it))
                        persist()
                    }
                }
                withContext(Dispatchers.IO) { file.delete() }
                resume()
                return@launch
            }
            waiting.add(Waiting(streamId, name))
            persist()
            hand()
            resume()
        }
    }

    /** Reprend les rediffusions en attente (au lancement, au retour du réseau, puis après chaque envoi). */
    private fun resume() {
        if (pump?.isActive == true || (pending.isEmpty() && waiting.isEmpty())) return
        pump = scope.launch {
            hand()
            drain()
        }
    }

    /**
     * Passe à la file d'envoi les enregistrements qui attendent ; chacun quitte son dossier une fois copié dans la file.
     * Sans réseau, ils restent là jusqu'à la prochaine fois.
     */
    private suspend fun hand() {
        val uploads = uploads ?: return
        // Un seul passage à la fois : un enregistrement n'entre pas deux fois dans la file.
        if (isHanding) return
        isHanding = true
        try {
            while (true) {
                val next = waiting.firstOrNull() ?: return
                val file = File(directory, next.file)
                if (!withContext(Dispatchers.IO) { file.exists() }) {
                    waiting.remove(next)
                    persist()
                    continue
                }
                try {
                    val uploadId = uploads.enqueue(Uri.fromFile(file), "video/mp4") // i18n: type de fichier
                    pending.add(Pending(next.streamId, uploadId))
                } catch (_: DinizFailure.Rejected) {
                    // Refusé par le serveur : il ne repartira pas.
                } catch (_: Exception) {
                    return
                }
                withContext(Dispatchers.IO) { file.delete() }
                waiting.remove(next)
                persist()
            }
        } finally {
            isHanding = false
        }
    }

    private suspend fun drain() {
        while (true) {
            val next = pending.firstOrNull() ?: return
            val ticket = try {
                publications.uploadStatus(next.uploadId)
            } catch (_: DinizFailure.Rejected) {
                drop(next)
                continue
            } catch (_: Exception) {
                return // pas de réseau : la rediffusion repartira au retour du réseau ou au prochain lancement
            }
            when {
                ticket.isReady -> try {
                    streams.replay(next.streamId, ticket.mediaId)
                    drop(next)
                } catch (_: DinizFailure.Rejected) {
                    drop(next)
                } catch (_: Exception) {
                    return
                }
                ticket.isFailed -> drop(next)
                else -> {
                    uploads?.resume()
                    delay(3_000)
                }
            }
        }
    }

    private fun drop(item: Pending) {
        pending.remove(item)
        persist()
    }

    private fun persist() {
        val array = JSONArray()
        pending.forEach { array.put(JSONObject().put("streamID", it.streamId).put("uploadID", it.uploadId)) } // i18n: champs enregistrés
        val held = JSONArray()
        waiting.forEach { held.put(JSONObject().put("streamID", it.streamId).put("file", it.file)) } // i18n: champs enregistrés
        preferences.edit().putString(KEY, array.toString()).putString(WAITING_KEY, held.toString()).apply()
    }

    private fun readWaiting(): List<Waiting> = runCatching {
        val array = JSONArray(preferences.getString(WAITING_KEY, null) ?: return emptyList())
        (0 until array.length()).map { array.getJSONObject(it).let { o -> Waiting(o.getString("streamID"), o.getString("file")) } } // i18n: champs enregistrés
    }.getOrDefault(emptyList())

    private fun read(): List<Pending> = runCatching {
        val array = JSONArray(preferences.getString(KEY, null) ?: return emptyList())
        (0 until array.length()).map { array.getJSONObject(it).let { o -> Pending(o.getString("streamID"), o.getString("uploadID")) } } // i18n: champs enregistrés
    }.getOrDefault(emptyList())

    private companion object {
        const val KEY = "app.diniz.live.replays" // i18n: clé enregistrée
        const val WAITING_KEY = "app.diniz.live.replays.waiting" // i18n: clé enregistrée
    }
}

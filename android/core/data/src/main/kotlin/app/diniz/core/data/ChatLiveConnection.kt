package app.diniz.core.data

import app.diniz.core.domain.ChatEvent
import app.diniz.core.domain.ChatLive
import app.diniz.core.network.AccessTokenProvider
import app.diniz.core.network.BuildConfig
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

/**
 * La connexion temps réel de l'app (`/v1/live`) : ouverte avec le jeton tant que quelqu'un écoute, reprise d'elle-même
 * si elle tombe (réseau perdu, app en arrière-plan), gardée ouverte par un ping régulier. Elle n'annonce que
 * l'essentiel (« un message est arrivé ») : le contenu se redemande ensuite au serveur. Les appels audio y passent aussi
 * (sonnerie, décroché, signaux chiffrés).
 */
@Singleton
class ChatLiveConnection @Inject constructor(
    client: OkHttpClient,
    private val tokens: AccessTokenProvider,
) : ChatLive {
    // Le client de l'app (langue, jeton) avec un ping toutes les 25 s pour garder la connexion ouverte.
    private val socketClient = client.newBuilder().pingInterval(25, TimeUnit.SECONDS).build()
    private val url = BuildConfig.API_BASE_URL.trimEnd('/').replaceFirst("http", "ws") + "/v1/live"
    private val json = Json { ignoreUnknownKeys = true }
    @Volatile private var socket: WebSocket? = null

    private val shared = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Une seule connexion pour toute l'app : la messagerie et les appels audio (`call_*`) en lisent chacun leur part.
     * Elle s'ouvre au premier qui écoute et se ferme quand plus personne n'écoute.
     */
    private val frames: SharedFlow<JsonObject> = callbackFlow {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val job = scope.launch {
            var pause = 1_000L
            while (true) {
                val token = tokens.token()
                if (token == null) {
                    // Pas encore connecté : regarder chaque seconde, pour s'ouvrir dès la connexion au compte.
                    delay(1_000L)
                    continue
                }
                val closed = CompletableDeferred<Unit>()
                var received = false
                val request = Request.Builder().url(url).build()
                socket = socketClient.newWebSocket(request, object : WebSocketListener() {
                    override fun onMessage(webSocket: WebSocket, text: String) {
                        received = true
                        frame(text)?.let { trySend(it) }
                    }

                    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                        closed.complete(Unit)
                    }

                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                        closed.complete(Unit)
                    }
                })
                // Attendre la coupure, puis recommencer en espaçant les essais (1 s, 2 s… jusqu'à 30 s). La connexion
                // restant ouverte pour les appels, une déconnexion (ou un autre compte) la referme aussitôt.
                while (withTimeoutOrNull(2_000L) { closed.await() } == null) {
                    if (tokens.token() != token) {
                        socket?.close(1000, null)
                        closed.complete(Unit)
                        pause = 0L
                    }
                }
                socket = null
                if (received && pause > 0L) pause = 1_000L
                delay(pause)
                pause = (pause * 2).coerceIn(1_000L, 30_000L)
            }
        }
        awaitClose {
            job.cancel()
            socket?.close(1001, null)
            socket = null
        }
    }.shareIn(shared, SharingStarted.WhileSubscribed(), replay = 0)

    override fun events(): Flow<ChatEvent> = frames.mapNotNull(::event)

    /** Les évènements des appels audio (`call_incoming`, `call_accepted`, `call_ended`, `call_signal`), tels quels ; lus par `:core:calls` (debug seulement). */
    fun voiceEvents(): Flow<JsonObject> =
        frames.filter { it["type"]?.jsonPrimitive?.content?.startsWith("call_") == true }

    override fun typing(conversationId: String) {
        socket?.send("""{"type":"typing","conversation_id":"$conversationId"}""") // i18n: message technique
    }

    private fun frame(text: String): JsonObject? = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()

    private fun event(obj: JsonObject): ChatEvent? = runCatching {
        val type = obj["type"]?.jsonPrimitive?.content ?: return null
        val conversation = obj["conversation_id"]?.jsonPrimitive?.content.orEmpty()
        val message = obj["message_id"]?.jsonPrimitive?.content.orEmpty()
        when (type) {
            "message" -> ChatEvent.Message(conversation, message)
            "message_updated" -> ChatEvent.MessageUpdated(conversation, message)
            "message_deleted" -> ChatEvent.MessageDeleted(conversation, message)
            "read" -> ChatEvent.Read(conversation)
            "typing" -> ChatEvent.Typing(conversation, obj["handle"]?.jsonPrimitive?.content.orEmpty())
            // Une demande pour écrire arrive au créateur du groupe : son en-tête (le nombre de demandes) se relit.
            "conversation", "write_request" -> ChatEvent.Conversation(conversation)
            "conversation_deleted" -> ChatEvent.ConversationDeleted(conversation)
            else -> null
        }
    }.getOrNull()
}

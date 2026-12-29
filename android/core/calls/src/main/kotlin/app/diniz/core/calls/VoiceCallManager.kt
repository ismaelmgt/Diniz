package app.diniz.core.calls

import android.content.Context
import android.os.SystemClock
import app.diniz.core.data.ChatLiveConnection
import app.diniz.core.domain.DinizFailure
import app.diniz.core.domain.VoiceCall
import app.diniz.core.domain.VoiceCalls
import app.diniz.core.domain.VoiceEnd
import app.diniz.core.domain.VoicePerson
import app.diniz.core.domain.VoicePhase
import app.diniz.core.domain.tr
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Base64
import java.util.concurrent.Executors
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.webrtc.IceCandidate

/**
 * Les appels audio à deux, selon le protocole commun : un seul appel à la fois, la sonnerie et les signaux par le temps
 * réel (`/v1/live`), la clé convenue par X25519 + ML-KEM-768, les SDP et les candidats chiffrés en AES-256-GCM.
 *
 * Tout se passe sur un seul fil (celui de l'appel) : l'état de l'appel n'est jamais touché par deux à la fois.
 * Raccrocher, de quelque façon que ce soit, passe par [finish], qui libère tout (WebRTC, son du téléphone).
 */
@Singleton
class VoiceCallManager @Inject internal constructor(
    @ApplicationContext private val context: Context,
    private val remote: VoiceRemote,
    live: ChatLiveConnection,
) : VoiceCalls {
    private val scope = CoroutineScope(SupervisorJob() + Executors.newSingleThreadExecutor().asCoroutineDispatcher())
    private val state = MutableStateFlow<VoiceCall?>(null)
    override val current: StateFlow<VoiceCall?> = state.asStateFlow()

    private val audio = VoiceAudio(context)
    private val json = Json { ignoreUnknownKeys = true }
    private val decoder = Base64.getDecoder()
    private var session: Session? = null

    /** Les appels finis : un évènement en retard (doublon, signal) ne les rouvre pas. */
    private val finished = ArrayDeque<String>()

    /** L'appel en cours, côté machine : ses clés, sa PeerConnection, ses minuteries. */
    private class Session(val incoming: Boolean, var id: String?) {
        var callerKeys: VoiceCrypto.CallerKeys? = null
        var callerX25519: ByteArray? = null
        var callerMlkem: ByteArray? = null
        var secret: VoiceSecret? = null
        var peer: VoicePeer? = null
        var ice: List<VoiceIceServer> = emptyList()
        var muted = false
        var connected = false

        /** Les évènements arrivés avant que l'appel ait son id (appelant) ou sa PeerConnection (appelé). */
        val early = mutableListOf<JsonObject>()
        val outbox = Channel<JsonObject>(Channel.UNLIMITED)
        val jobs = mutableListOf<Job>()
        var lostTimer: Job? = null
    }

    init {
        scope.launch { live.voiceEvents().collect { runCatching { onEvent(it) } } }
    }

    override fun call(peer: VoicePerson) {
        scope.launch {
            if (session != null) return@launch
            val s = Session(incoming = false, id = null)
            session = s
            state.value = VoiceCall(id = null, peer = peer, incoming = false, phase = VoicePhase.CALLING)
            audio.begin()
            audio.startRingback()
            try {
                val ice = async { runCatching { remote.iceServers() }.getOrDefault(emptyList()) }
                val keys = withContext(Dispatchers.Default) { VoiceCrypto.callerKeys() }
                s.callerKeys = keys
                val created = remote.create(peer.handle, keys.x25519Public, keys.mlkemPublic)
                // Les serveurs ICE avant l'id : un décroché très rapide (gardé dans `early`) les trouve prêts.
                s.ice = ice.await()
                if (session !== s) {
                    // Raccroché pendant la création : l'appel ne doit pas sonner chez l'autre.
                    withContext(NonCancellable) { runCatching { remote.end(created.id) } }
                    return@launch
                }
                s.id = created.id
                state.update { it?.copy(id = created.id) }
                when (created.state) {
                    "busy" -> return@launch finish(VoiceEnd.BUSY)
                    "declined" -> return@launch finish(VoiceEnd.DECLINED)
                    "missed" -> return@launch finish(VoiceEnd.MISSED)
                }
                startSender(s)
                watch(s)
                // Personne ne décroche : le serveur dit « manqué » au bout de 45 s ; au cas où ce mot se perdrait.
                s.jobs += scope.launch {
                    delay(60_000)
                    if (session === s && state.value?.phase == VoicePhase.CALLING) finish(VoiceEnd.MISSED, tellServer = true)
                }
                val early = s.early.toList()
                s.early.clear()
                early.filter { it.callId() == created.id }.forEach { onEvent(it) }
            } catch (failure: DinizFailure.Rejected) {
                if (session === s) finish(VoiceEnd.FAILED, failure.reason)
            } catch (failure: Exception) {
                if (session === s) finish(VoiceEnd.FAILED, tr("Appel impossible pour l'instant."))
            }
        }
    }

    override fun answer() {
        scope.launch {
            val s = session ?: return@launch
            val id = s.id ?: return@launch
            if (!s.incoming || state.value?.phase != VoicePhase.RINGING) return@launch
            state.update { it?.copy(phase = VoicePhase.CONNECTING) }
            try {
                val ice = runCatching { remote.iceServers() }.getOrDefault(emptyList())
                if (session !== s) return@launch
                val callerX = checkNotNull(s.callerX25519)
                val callerKem = checkNotNull(s.callerMlkem)
                val accepted = withContext(Dispatchers.Default) { VoiceCrypto.accept(callerX, callerKem, id) }
                if (session !== s) return@launch
                s.secret = accepted.secret
                state.update { it?.copy(securityCode = accepted.secret.code) }
                audio.begin()
                s.peer = newPeer(s, ice)
                startSender(s)
                connectTimeout(s)
                remote.accept(id, accepted.x25519Public, accepted.kemCiphertext)
                // Une offre arrivée pendant ce temps : la traiter maintenant, dans l'ordre.
                val early = s.early.toList()
                s.early.clear()
                early.forEach { onEvent(it) }
            } catch (failure: DinizFailure.Rejected) {
                if (session === s) finish(VoiceEnd.FAILED, failure.reason, tellServer = true)
            } catch (failure: Exception) {
                if (session === s) finish(VoiceEnd.FAILED, tr("Appel impossible pour l'instant."), tellServer = true)
            }
        }
    }

    override fun decline() {
        scope.launch {
            val s = session ?: return@launch
            if (s.incoming && state.value?.phase == VoicePhase.RINGING) finish(VoiceEnd.DECLINED, tellServer = true)
        }
    }

    override fun hangUp() {
        scope.launch {
            if (session == null) return@launch
            when (state.value?.phase) {
                VoicePhase.RINGING -> finish(VoiceEnd.DECLINED, tellServer = true)
                VoicePhase.CALLING -> finish(VoiceEnd.CANCELED, tellServer = true)
                else -> finish(VoiceEnd.ENDED, tellServer = true)
            }
        }
    }

    override fun setMuted(muted: Boolean) {
        scope.launch {
            val s = session ?: return@launch
            s.muted = muted
            s.peer?.setMuted(muted)
            state.update { it?.copy(muted = muted) }
        }
    }

    override fun setSpeaker(on: Boolean) {
        scope.launch {
            if (session == null) return@launch
            audio.setSpeaker(on)
            state.update { it?.copy(speaker = on) }
        }
    }

    private suspend fun onEvent(event: JsonObject) {
        val type = event["type"]?.jsonPrimitive?.contentOrNull ?: return
        val callId = event.callId() ?: return
        if (type == "call_incoming") return incoming(callId, event)
        if (callId in finished) return
        val s = session ?: return
        if (s.id == null) {
            // Appelant : la réponse de POST /v1/voice/calls n'est pas encore là ; l'évènement attend son id.
            s.early += event
            return
        }
        if (s.id != callId) return
        when (type) {
            "call_accepted" -> accepted(s, event)
            "call_signal" -> signal(s, event)
            "call_ended" -> finish(endReason(event["reason"]?.jsonPrimitive?.contentOrNull))
        }
    }

    private fun incoming(callId: String, event: JsonObject) {
        if (callId in finished || session?.id == callId) return
        // Déjà en appel : le serveur répond « occupé » à l'appelant ; un croisement éventuel est ignoré.
        if (session != null) return
        val caller = event["caller"]?.jsonObject?.toVoicePerson() ?: return
        val x25519 = event["x25519"]?.jsonPrimitive?.contentOrNull?.let(decoder::decode) ?: return
        val mlkem = event["mlkem"]?.jsonPrimitive?.contentOrNull?.let(decoder::decode) ?: return
        if (x25519.size != VoiceCrypto.X25519_SIZE || mlkem.size != VoiceCrypto.MLKEM_PUBLIC_SIZE) return
        val s = Session(incoming = true, id = callId).apply {
            callerX25519 = x25519
            callerMlkem = mlkem
        }
        session = s
        state.value = VoiceCall(id = callId, peer = caller, incoming = true, phase = VoicePhase.RINGING)
        watch(s)
    }

    /** L'appelant : l'appelé a décroché ; la clé, puis l'offre. */
    private suspend fun accepted(s: Session, event: JsonObject) {
        if (s.incoming || s.secret != null) return
        val keys = s.callerKeys ?: return
        val id = s.id ?: return
        val x25519 = event["x25519"]?.jsonPrimitive?.contentOrNull?.let(decoder::decode) ?: return
        val kemCt = event["kem_ct"]?.jsonPrimitive?.contentOrNull?.let(decoder::decode) ?: return
        try {
            val secret = withContext(Dispatchers.Default) { keys.finish(x25519, kemCt, id) }
            if (session !== s) return
            s.secret = secret
            audio.stopRingback()
            state.update { it?.copy(phase = VoicePhase.CONNECTING, securityCode = secret.code) }
            val peer = newPeer(s, s.ice)
            s.peer = peer
            connectTimeout(s)
            val offer = peer.createOffer()
            if (session === s) send(s, buildJsonObject { put("kind", "offer"); put("sdp", offer) })
        } catch (failure: Exception) {
            if (session === s) finish(VoiceEnd.FAILED, tr("Appel impossible pour l'instant."), tellServer = true)
        }
    }

    private suspend fun signal(s: Session, event: JsonObject) {
        val key = s.secret?.key ?: return
        val peer = s.peer
        if (peer == null) {
            s.early += event
            return
        }
        val payload = event["payload"]?.jsonPrimitive?.contentOrNull ?: return
        // Une charge qu'on ne sait pas ouvrir (altérée, autre clé) est ignorée.
        val message = runCatching { json.parseToJsonElement(String(VoiceCrypto.open(key, decoder.decode(payload)), Charsets.UTF_8)).jsonObject }
            .getOrNull() ?: return
        try {
            when (message["kind"]?.jsonPrimitive?.contentOrNull) {
                "offer" -> if (s.incoming) {
                    val sdp = message["sdp"]?.jsonPrimitive?.contentOrNull ?: return
                    val answer = peer.answer(sdp)
                    if (session === s) send(s, buildJsonObject { put("kind", "answer"); put("sdp", answer) })
                }
                "answer" -> if (!s.incoming) peer.acceptAnswer(message["sdp"]?.jsonPrimitive?.contentOrNull ?: return)
                "candidate" -> {
                    val candidate = message["candidate"]?.jsonPrimitive?.contentOrNull ?: return
                    val mid = message["sdpMid"]?.jsonPrimitive?.contentOrNull
                    val index = message["sdpMLineIndex"]?.jsonPrimitive?.int ?: 0
                    peer.addCandidate(candidate, mid, index)
                }
            }
        } catch (failure: Exception) {
            if (session === s) finish(VoiceEnd.LOST, tellServer = true)
        }
    }

    private fun newPeer(s: Session, ice: List<VoiceIceServer>) = VoicePeer(context, ice, object : VoicePeer.Listener {
        override fun onCandidate(candidate: IceCandidate) {
            scope.launch {
                if (session !== s) return@launch
                send(s, buildJsonObject {
                    put("kind", "candidate")
                    put("candidate", candidate.sdp)
                    put("sdpMid", candidate.sdpMid)
                    put("sdpMLineIndex", candidate.sdpMLineIndex)
                })
            }
        }

        override fun onConnected() {
            scope.launch {
                if (session !== s) return@launch
                s.lostTimer?.cancel()
                if (s.connected) return@launch
                s.connected = true
                state.update { it?.copy(phase = VoicePhase.ACTIVE, connectedAt = SystemClock.elapsedRealtime()) }
            }
        }

        override fun onDisconnected() {
            scope.launch {
                if (session !== s) return@launch
                // Une coupure brève (changement de réseau) se rattrape souvent d'elle-même.
                s.lostTimer?.cancel()
                s.lostTimer = scope.launch {
                    delay(15_000)
                    if (session === s) finish(VoiceEnd.LOST, tellServer = true)
                }
            }
        }

        override fun onFailed() {
            scope.launch { if (session === s) finish(VoiceEnd.LOST, tellServer = true) }
        }
    }).also { it.setMuted(s.muted) }

    /** Les signaux partent un par un, dans l'ordre (l'offre avant ses candidats). */
    private fun startSender(s: Session) {
        val id = s.id ?: return
        s.jobs += scope.launch {
            for (message in s.outbox) {
                val key = s.secret?.key ?: continue
                val payload = VoiceCrypto.seal(key, message.toString().toByteArray(Charsets.UTF_8))
                runCatching { remote.signal(id, payload) }
            }
        }
    }

    private fun send(s: Session, message: JsonObject) {
        s.outbox.trySend(message)
    }

    /** Décroché sans jamais se joindre (réseaux qui ne se voient pas, pas de relais) : on arrête. */
    private fun connectTimeout(s: Session) {
        s.jobs += scope.launch {
            delay(30_000)
            if (session === s && !s.connected) finish(VoiceEnd.LOST, tellServer = true)
        }
    }

    /** L'état côté serveur, de temps en temps : un « fini » perdu pendant une coupure du temps réel se rattrape. */
    private fun watch(s: Session) {
        val id = s.id ?: return
        s.jobs += scope.launch {
            while (session === s) {
                delay(10_000)
                val info = runCatching { remote.state(id) }.getOrNull() ?: continue
                if (session !== s) break
                when (info.state) {
                    "ended" -> finish(VoiceEnd.ENDED)
                    "declined" -> finish(VoiceEnd.DECLINED)
                    "missed" -> finish(VoiceEnd.MISSED)
                    "busy" -> finish(VoiceEnd.BUSY)
                    "canceled" -> finish(VoiceEnd.CANCELED)
                }
            }
        }
    }

    /**
     * La fin de l'appel, quelle qu'en soit la raison : tout est libéré (minuteries, PeerConnection, micro, son du
     * téléphone rendu comme avant). [tellServer] : c'est moi qui arrête (refuser, annuler, raccrocher).
     */
    private fun finish(end: VoiceEnd, failure: String? = null, tellServer: Boolean = false) {
        val s = session ?: return
        session = null
        val phase = state.value?.phase
        s.id?.let {
            finished.addLast(it)
            if (finished.size > 20) finished.removeFirst()
        }
        s.jobs.forEach { it.cancel() }
        s.lostTimer?.cancel()
        s.outbox.close()
        s.peer?.close()
        s.peer = null
        audio.release()
        val id = s.id
        if (tellServer && id != null) {
            scope.launch(NonCancellable) {
                runCatching { if (s.incoming && phase == VoicePhase.RINGING) remote.decline(id) else remote.end(id) }
            }
        }
        state.update { it?.copy(phase = VoicePhase.ENDED, end = end, failure = failure) }
        // L'écran dit un instant comment l'appel s'est terminé, puis se ferme.
        scope.launch {
            delay(if (failure != null) 2_500 else 1_200)
            if (session == null && state.value?.phase == VoicePhase.ENDED) state.value = null
        }
    }

    private fun JsonObject.callId(): String? = this["call_id"]?.jsonPrimitive?.contentOrNull

    private fun endReason(reason: String?) = when (reason) {
        "declined" -> VoiceEnd.DECLINED
        "missed" -> VoiceEnd.MISSED
        "busy" -> VoiceEnd.BUSY
        "canceled" -> VoiceEnd.CANCELED
        else -> VoiceEnd.ENDED
    }
}

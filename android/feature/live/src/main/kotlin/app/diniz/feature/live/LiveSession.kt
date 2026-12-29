package app.diniz.feature.live

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.diniz.core.domain.LiveAccess
import app.diniz.core.domain.LiveStream
import app.diniz.core.domain.StreamRepository
import io.livekit.android.LiveKit
import io.livekit.android.e2ee.BaseKeyProvider
import io.livekit.android.e2ee.E2EEOptions
import io.livekit.android.events.RoomEvent
import io.livekit.android.events.collect
import io.livekit.android.renderer.TextureViewRenderer
import io.livekit.android.room.Room
import io.livekit.android.room.participant.Participant
import io.livekit.android.room.track.CameraPosition
import io.livekit.android.room.track.DataPublishReliability
import io.livekit.android.room.track.LocalAudioTrack
import io.livekit.android.room.track.LocalVideoTrack
import io.livekit.android.room.track.LocalVideoTrackOptions
import io.livekit.android.room.track.Track
import io.livekit.android.room.track.VideoTrack
import java.io.File
import java.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Une salle de direct LiveKit, vue de l'app : l'appareil de l'artiste, l'image reçue par ceux qui regardent, combien de
 * personnes regardent. Tout le monde voit le même nombre : ceux qui regardent, sans compter l'artiste.
 *
 * Gardée par le ViewModel de l'écran (elle survit à une rotation) ; son état se lit depuis l'interface.
 */
internal class LiveSession(context: Context, private val scope: CoroutineScope) {
    private val appContext = context.applicationContext
    private var room: Room? = null

    /** L'appareil de l'artiste : allumé dès la préparation, publié au lancement. */
    var camera by mutableStateOf<LocalVideoTrack?>(null)
        private set
    var isFrontCamera by mutableStateOf(false)
        private set
    /** L'image du direct, chez ceux qui regardent. */
    var picture by mutableStateOf<VideoTrack?>(null)
        private set
    var viewers by mutableIntStateOf(0)
        private set
    /** Le plus de personnes en même temps, pour le bilan de l'artiste. */
    var peakViewers by mutableIntStateOf(0)
        private set
    var isMicOn by mutableStateOf(true)
        private set
    /** L'app est passée en arrière-plan pendant le direct : ni son ni image ne partent jusqu'au retour. */
    var isPaused by mutableStateOf(false)
        private set
    /** L'artiste est parti (chez ceux qui regardent) : le direct est terminé. */
    var hostLeft by mutableStateOf(false)
        private set
    /** Chez ceux qui regardent un direct chiffré : la clé du direct est arrivée, l'image se lit. */
    var hasKey by mutableStateOf(false)
        private set
    var isEncrypted by mutableStateOf(false)
        private set

    /** Ce qu'on voit : tout de suite si le direct n'est pas chiffré, sinon une fois sa clé reçue. */
    val canSee: Boolean get() = !isEncrypted || hasKey

    private var sawHost = false
    private var poll: Job? = null
    private var events: Job? = null
    private var askingForKey: Job? = null
    private var snapshots: Job? = null
    /** L'enregistrement du direct sur ce téléphone (chez l'artiste seulement), pour « Le revoir en story ». */
    private var recorder: LiveRecorder? = null
    private var microphone: LocalAudioTrack? = null
    /** Le chiffrement de bout en bout : la clé du direct, donnée à LiveKit (voir [LiveCrypto]). */
    private var keyProvider: BaseKeyProvider? = null
    private var hostKeys: LiveCrypto.Host? = null
    private var viewerKeys: LiveCrypto.Viewer? = null
    /**
     * La dernière réponse faite à chacun (sa demande et l'heure, en ms) : une même demande n'est refaite qu'au bout de
     * [REPEATED_ANSWER_DELAY_MS], une nouvelle (il est revenu, avec d'autres clés) pas avant [ANSWER_DELAY_MS].
     */
    private val answered = mutableMapOf<String, Pair<ByteArray, Long>>()

    /** La salle, avec la clé du direct quand il est chiffré. Les mêmes réglages que l'iPhone (fenêtre de cliquet 0). */
    private fun makeRoom(roomKey: ByteArray?): Room {
        room?.let { return it }
        val made = LiveKit.create(appContext)
        if (roomKey != null || viewerKeys != null) {
            val provider = BaseKeyProvider(ratchetWindowSize = 0, enableSharedKey = true)
            // La clé brute (32 octets), sans passer par du texte : `setSharedKey(String)` la changerait.
            if (roomKey != null) provider.rtcKeyProvider.setSharedKey(0, roomKey)
            keyProvider = provider
            made.e2eeOptions = E2EEOptions(provider)
        }
        room = made
        return made
    }

    /** Prépare une vue pour l'image de cette salle (son contexte de rendu). */
    fun initRenderer(renderer: TextureViewRenderer) {
        (room ?: makeRoom(hostKeys?.roomKey)).initVideoRenderer(renderer)
    }

    // ─── L'artiste ───

    /**
     * Prépare le chiffrement de mon direct (la clé du direct et ma clé de signature), puis allume l'appareil (de dos).
     * Rend `false` si l'appareil n'a pas pu s'allumer.
     */
    fun prepareCamera(): Boolean {
        if (camera != null) return true
        if (room == null) {
            hostKeys = runCatching { LiveCrypto.host() }.getOrNull()
            isEncrypted = hostKeys != null
        }
        val made = makeRoom(hostKeys?.roomKey)
        return runCatching {
            val track = made.localParticipant.createVideoTrack(options = LocalVideoTrackOptions(position = CameraPosition.BACK))
            track.startCapture()
            camera = track
            isFrontCamera = false
        }.isSuccess
    }

    /** Ma clé publique ML-DSA-65 (vide : le direct part sans chiffrement). */
    val signingKey: String get() = hostKeys?.signingKey.orEmpty()

    suspend fun publish(access: LiveAccess) {
        val room = makeRoom(hostKeys?.roomKey)
        listen(room, access.stream)
        room.connect(access.url, access.token)
        try {
            camera?.let { room.localParticipant.publishVideoTrack(it) }
        } catch (error: Exception) {
            // Pas d'image : la salle ne reste pas ouverte, le direct n'a pas démarré.
            runCatching { room.disconnect() }
            throw error
        }
        // Micro refusé : le direct part muet.
        runCatching { room.localParticipant.setMicrophoneEnabled(isMicOn) }
        startCounting(isHost = true)
        val recorder = LiveRecorder(File(appContext.cacheDir, "directs").apply { mkdirs() })
        camera?.addRenderer(recorder)
        microphone = room.localParticipant.getTrackPublication(Track.Source.MICROPHONE)?.track as? LocalAudioTrack
        microphone?.addSink(recorder)
        this.recorder = recorder
    }

    /** La vignette du direct : une petite image envoyée toutes les dix secondes (la première au bout de deux). */
    fun sendSnapshots(streamId: String, repository: StreamRepository) {
        snapshots?.cancel()
        snapshots = scope.launch {
            delay(2_000)
            while (isActive) {
                recorder?.snapshot()?.let { jpeg -> runCatching { repository.sendSnapshot(streamId, jpeg) } }
                delay(10_000)
            }
        }
    }

    /** Arrête l'enregistrement ; rend le fichier du direct (`null` : rien d'enregistré). */
    suspend fun stopRecording(): File? {
        snapshots?.cancel()
        snapshots = null
        val recorder = recorder ?: return null
        this.recorder = null
        camera?.removeRenderer(recorder)
        microphone?.removeSink(recorder)
        return withContext(Dispatchers.IO) { recorder.finish() }
    }

    fun flip() {
        val track = camera ?: return
        runCatching {
            track.switchCamera(position = if (isFrontCamera) CameraPosition.BACK else CameraPosition.FRONT)
            isFrontCamera = !isFrontCamera
        }
    }

    suspend fun toggleMicrophone() {
        isMicOn = !isMicOn
        if (isPaused) return
        runCatching { room?.localParticipant?.setMicrophoneEnabled(isMicOn) }
    }

    /**
     * L'app passe en arrière-plan : le micro et l'appareil se coupent. Le direct reste ouvert ; ceux qui regardent
     * attendent le retour de l'artiste.
     */
    suspend fun pause() {
        if (isPaused) return
        isPaused = true
        runCatching { room?.localParticipant?.setMicrophoneEnabled(false) }
        cameraPublication()?.let { runCatching { it.muted = true } }
        camera?.let { runCatching { it.stopCapture() } }
    }

    /** De retour dans l'app : l'appareil se rallume, le micro reprend comme l'artiste l'avait laissé. */
    suspend fun resume() {
        if (!isPaused) return
        isPaused = false
        camera?.let { runCatching { it.startCapture() } }
        cameraPublication()?.let { runCatching { it.muted = false } }
        runCatching { room?.localParticipant?.setMicrophoneEnabled(isMicOn) }
    }

    /** La publication de mon appareil dans la salle (pour la dire coupée à ceux qui regardent). */
    private fun cameraPublication(): io.livekit.android.room.track.LocalTrackPublication? {
        val track = camera ?: return null
        return room?.localParticipant?.trackPublications?.values?.firstOrNull { it.track === track } as? io.livekit.android.room.track.LocalTrackPublication
    }

    // ─── Ceux qui regardent ───

    suspend fun watch(access: LiveAccess) {
        if (access.stream.signingKey.isNotEmpty()) {
            viewerKeys = LiveCrypto.viewer()
            isEncrypted = true
        }
        val room = makeRoom(roomKey = null)
        listen(room, access.stream)
        room.connect(access.url, access.token)
        startCounting(isHost = false)
        if (isEncrypted) askForKey()
    }

    // ─── La clé du direct ───

    private fun listen(room: Room, stream: LiveStream) {
        events?.cancel()
        events = scope.launch {
            room.events.collect { event ->
                if (event is RoomEvent.DataReceived) received(room, event.data, event.topic, event.participant, stream)
            }
        }
    }

    /** Demande la clé du direct toutes les deux secondes jusqu'à la recevoir (l'artiste peut être encore en route). */
    private fun askForKey() {
        val keys = viewerKeys ?: return
        val request = LiveMessages.request(keys.x25519Public, keys.mlkemPublic)
        askingForKey?.cancel()
        askingForKey = scope.launch {
            while (isActive && !hasKey) {
                room?.localParticipant?.publishData(request, DataPublishReliability.RELIABLE, LiveCrypto.REQUEST_TOPIC)
                delay(2_000)
            }
        }
    }

    private suspend fun received(room: Room, data: ByteArray, topic: String?, sender: Participant?, stream: LiveStream) {
        val hostKeys = hostKeys
        val viewerKeys = viewerKeys
        if (topic == LiveCrypto.REQUEST_TOPIC && hostKeys != null && sender != null) {
            // Une demande : la clé du direct, pour cette personne seulement. Le calcul (ML-KEM, ML-DSA) se fait hors du fil
            // principal, sans retenir les autres messages, et pas plus d'une fois par délai pour une même personne.
            val identity = sender.identity ?: return
            val now = android.os.SystemClock.elapsedRealtime()
            answered[identity.value]?.let { (request, at) ->
                val wait = if (request.contentEquals(data)) REPEATED_ANSWER_DELAY_MS else ANSWER_DELAY_MS
                if (now - at < wait) return
            }
            answered[identity.value] = data to now
            val asked = LiveMessages.readRequest(data) ?: return
            scope.launch {
                val answer = withContext(Dispatchers.Default) {
                    runCatching { hostKeys.answer(asked.first, asked.second, stream.id, identity.value) }.getOrNull()
                } ?: return@launch
                runCatching {
                    room.localParticipant.publishData(LiveMessages.answer(answer), DataPublishReliability.RELIABLE, LiveCrypto.KEY_TOPIC, listOf(identity))
                }
            }
        } else if (topic == LiveCrypto.KEY_TOPIC && !hasKey && viewerKeys != null) {
            val me = room.localParticipant.identity?.value ?: return
            val answer = LiveMessages.readAnswer(data) ?: return
            val key = withContext(Dispatchers.Default) {
                runCatching { viewerKeys.open(answer, stream.id, me, stream.signingKey) }.getOrNull()
            } ?: return
            keyProvider?.rtcKeyProvider?.setSharedKey(0, key)
            hasKey = true
            askingForKey?.cancel()
        }
    }

    // ─── Partir ───

    suspend fun leave() {
        askingForKey?.cancel()
        // Un enregistrement que personne n'a repris (le direct coupé) ne reste pas sur le téléphone.
        if (recorder != null) stopRecording()?.delete()
        poll?.cancel()
        poll = null
        isPaused = false
        events?.cancel()
        events = null
        camera?.let { runCatching { it.stopCapture() } }
        camera = null
        picture = null
        room?.let { runCatching { it.disconnect() }; runCatching { it.release() } }
        room = null
    }

    /**
     * Le compte de ceux qui regardent et l'image reçue, relus deux fois par seconde : simple et sûr, quoi que fasse la
     * salle entre-temps.
     */
    private fun startCounting(isHost: Boolean) {
        poll?.cancel()
        poll = scope.launch {
            while (isActive) {
                refresh(isHost)
                delay(500)
            }
        }
    }

    private fun refresh(isHost: Boolean) {
        val room = room ?: return
        val others = room.remoteParticipants.values.toList()
        if (isHost) {
            viewers = others.size
        } else {
            // L'artiste est celui qui publie l'image ; les autres regardent, et moi aussi.
            val host = others.firstOrNull { it.videoTrackPublications.isNotEmpty() }
            picture = host?.videoTrackPublications?.firstOrNull()?.second as? VideoTrack
            if (host != null) sawHost = true
            viewers = others.size - (if (host == null) 0 else 1) + 1
            if (sawHost && host == null) hostLeft = true
            if (room.state == Room.State.DISCONNECTED && sawHost) hostLeft = true
        }
        peakViewers = maxOf(peakViewers, viewers)
    }
}

/** Le délai entre deux réponses à une même personne : une nouvelle demande, puis la même redemandée. */
private const val ANSWER_DELAY_MS = 1_000L
private const val REPEATED_ANSWER_DELAY_MS = 5_000L

/** Les messages de la clé du direct, en JSON (champs en base64), lus et écrits comme sur l'iPhone. */
internal object LiveMessages {
    private val encoder = Base64.getEncoder()
    private val decoder = Base64.getDecoder()

    /** Ma demande : mes deux clés publiques d'un instant. */
    fun request(x25519: ByteArray, mlkem: ByteArray): ByteArray =
        JSONObject().put("x25519", encoder.encodeToString(x25519)).put("mlkem", encoder.encodeToString(mlkem)) // i18n: champs du protocole
            .toString().toByteArray(Charsets.UTF_8)

    fun readRequest(data: ByteArray): Pair<ByteArray, ByteArray>? = runCatching {
        val json = JSONObject(String(data, Charsets.UTF_8))
        decoder.decode(json.getString("x25519")) to decoder.decode(json.getString("mlkem")) // i18n: champs du protocole
    }.getOrNull()

    fun answer(answer: LiveCrypto.Answer): ByteArray = JSONObject()
        .put("x25519", encoder.encodeToString(answer.x25519)) // i18n: champ du protocole
        .put("ciphertext", encoder.encodeToString(answer.ciphertext)) // i18n: champ du protocole
        .put("sealed", encoder.encodeToString(answer.sealed)) // i18n: champ du protocole
        .put("signature", encoder.encodeToString(answer.signature)) // i18n: champ du protocole
        .toString().toByteArray(Charsets.UTF_8)

    fun readAnswer(data: ByteArray): LiveCrypto.Answer? = runCatching {
        val json = JSONObject(String(data, Charsets.UTF_8))
        LiveCrypto.Answer(
            decoder.decode(json.getString("x25519")), // i18n: champ du protocole
            decoder.decode(json.getString("ciphertext")), // i18n: champ du protocole
            decoder.decode(json.getString("sealed")), // i18n: champ du protocole
            decoder.decode(json.getString("signature")), // i18n: champ du protocole
        )
    }.getOrNull()
}

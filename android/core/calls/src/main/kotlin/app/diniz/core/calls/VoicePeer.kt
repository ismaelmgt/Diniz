package app.diniz.core.calls

import android.content.Context
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.audio.JavaAudioDeviceModule

/**
 * Le son de téléphone à téléphone (WebRTC, audio seul, Opus) : une PeerConnection, une piste micro, avec
 * annulation d'écho et réduction de bruit. Le direct d'abord, le relais TURN de la machine du serveur en secours.
 *
 * Les candidats ICE arrivés avant la description distante sont gardés jusqu'à elle ([addCandidate]).
 * [close] libère tout : piste, source, PeerConnection, module audio (le micro s'éteint).
 * À n'appeler que depuis un seul fil (celui de l'appel) ; les rappels de [Listener] arrivent sur celui de WebRTC.
 */
internal class VoicePeer(context: Context, iceServers: List<VoiceIceServer>, private val listener: Listener) {
    interface Listener {
        fun onCandidate(candidate: IceCandidate)
        fun onConnected()
        fun onDisconnected()
        fun onFailed()
    }

    private val audioModule: JavaAudioDeviceModule
    private val factory: PeerConnectionFactory
    private val source: AudioSource
    private val track: AudioTrack
    private val connection: PeerConnection
    private val pending = mutableListOf<IceCandidate>()
    private var hasRemote = false
    private var closed = false

    init {
        initialize(context)
        audioModule = JavaAudioDeviceModule.builder(context)
            .setUseHardwareAcousticEchoCanceler(JavaAudioDeviceModule.isBuiltInAcousticEchoCancelerSupported())
            .setUseHardwareNoiseSuppressor(JavaAudioDeviceModule.isBuiltInNoiseSuppressorSupported())
            .createAudioDeviceModule()
        factory = PeerConnectionFactory.builder().setAudioDeviceModule(audioModule).createPeerConnectionFactory()
        // Le traitement du son de WebRTC, en plus de celui du téléphone quand il existe.
        val constraints = MediaConstraints().apply {
            listOf("googEchoCancellation", "googNoiseSuppression", "googAutoGainControl", "googHighpassFilter")
                .forEach { mandatory.add(MediaConstraints.KeyValuePair(it, "true")) }
        }
        source = factory.createAudioSource(constraints)
        track = factory.createAudioTrack("diniz-micro", source)
        val servers = iceServers.filter { it.urls.isNotEmpty() }.map { server ->
            PeerConnection.IceServer.builder(server.urls).setUsername(server.username).setPassword(server.credential).createIceServer()
        }
        val configuration = PeerConnection.RTCConfiguration(servers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            iceTransportsType = PeerConnection.IceTransportsType.ALL
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }
        connection = checkNotNull(factory.createPeerConnection(configuration, observer())) { "PeerConnection" } // i18n: message technique
        connection.addTrack(track, listOf("diniz"))
    }

    /** L'appelant : l'offre, posée comme description locale. */
    suspend fun createOffer(): String {
        val offer = create { connection.createOffer(it, audioOnly()) }
        setLocal(offer)
        return offer.description
    }

    /** L'appelé : l'offre reçue, puis la réponse, posée comme description locale. */
    suspend fun answer(offerSdp: String): String {
        setRemote(SessionDescription(SessionDescription.Type.OFFER, offerSdp))
        val answer = create { connection.createAnswer(it, audioOnly()) }
        setLocal(answer)
        return answer.description
    }

    /** L'appelant : la réponse de l'appelé. */
    suspend fun acceptAnswer(answerSdp: String) {
        setRemote(SessionDescription(SessionDescription.Type.ANSWER, answerSdp))
    }

    fun addCandidate(candidate: String, sdpMid: String?, sdpMLineIndex: Int) {
        val ice = IceCandidate(sdpMid, sdpMLineIndex, candidate)
        if (hasRemote) connection.addIceCandidate(ice) else pending.add(ice)
    }

    /** Micro coupé : la piste se tait (le micro du téléphone n'est pas touché pour les autres apps). */
    fun setMuted(muted: Boolean) {
        if (!closed) track.setEnabled(!muted)
    }

    fun close() {
        if (closed) return
        closed = true
        pending.clear()
        connection.dispose()
        track.dispose()
        source.dispose()
        factory.dispose()
        audioModule.release()
    }

    private suspend fun setRemote(description: SessionDescription) {
        set { connection.setRemoteDescription(it, description) }
        hasRemote = true
        pending.forEach { connection.addIceCandidate(it) }
        pending.clear()
    }

    private suspend fun setLocal(description: SessionDescription) = set { connection.setLocalDescription(it, description) }

    private fun audioOnly() = MediaConstraints().apply {
        mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
        mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "false"))
    }

    private suspend fun create(start: (SdpObserver) -> Unit): SessionDescription = suspendCancellableCoroutine { cont ->
        start(object : SdpAdapter() {
            override fun onCreateSuccess(description: SessionDescription) = cont.resume(description)
            override fun onCreateFailure(error: String?) = cont.resumeWithException(IllegalStateException(error))
        })
    }

    private suspend fun set(start: (SdpObserver) -> Unit): Unit = suspendCancellableCoroutine { cont ->
        start(object : SdpAdapter() {
            override fun onSetSuccess() = cont.resume(Unit)
            override fun onSetFailure(error: String?) = cont.resumeWithException(IllegalStateException(error))
        })
    }

    private fun observer() = object : PeerConnection.Observer {
        override fun onIceCandidate(candidate: IceCandidate) = listener.onCandidate(candidate)
        override fun onConnectionChange(state: PeerConnection.PeerConnectionState) {
            when (state) {
                PeerConnection.PeerConnectionState.CONNECTED -> listener.onConnected()
                PeerConnection.PeerConnectionState.DISCONNECTED -> listener.onDisconnected()
                PeerConnection.PeerConnectionState.FAILED -> listener.onFailed()
                else -> Unit
            }
        }
        override fun onSignalingChange(state: PeerConnection.SignalingState) = Unit
        override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) = Unit
        override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
        override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) = Unit
        override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) = Unit
        override fun onAddStream(stream: MediaStream) = Unit
        override fun onRemoveStream(stream: MediaStream) = Unit
        override fun onDataChannel(channel: DataChannel) = Unit
        override fun onRenegotiationNeeded() = Unit
    }

    private open class SdpAdapter : SdpObserver {
        override fun onCreateSuccess(description: SessionDescription) = Unit
        override fun onSetSuccess() = Unit
        override fun onCreateFailure(error: String?) = Unit
        override fun onSetFailure(error: String?) = Unit
    }

    private companion object {
        @Volatile var initialized = false

        /** Une fois par lancement de l'app : la bibliothèque native de WebRTC. */
        @Synchronized
        fun initialize(context: Context) {
            if (initialized) return
            PeerConnectionFactory.initialize(
                PeerConnectionFactory.InitializationOptions.builder(context.applicationContext).createInitializationOptions(),
            )
            initialized = true
        }
    }
}

package app.diniz.core.calls

import app.diniz.core.data.errorMessage
import app.diniz.core.data.mapFailures
import app.diniz.core.data.mediaUrl
import app.diniz.core.domain.DinizFailure
import app.diniz.core.domain.VoicePerson
import app.diniz.core.domain.tr
import app.diniz.core.network.generated.api.AppelsApi
import app.diniz.core.network.generated.model.VoiceAcceptIn
import app.diniz.core.network.generated.model.VoiceCallIn
import app.diniz.core.network.generated.model.VoiceCallOut
import app.diniz.core.network.generated.model.VoiceSignalIn
import java.util.Base64
import javax.inject.Inject
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import retrofit2.Response

/** Un serveur ICE : STUN, ou TURN de la machine du serveur avec ses identifiants d'une heure. */
internal data class VoiceIceServer(val urls: List<String>, val username: String, val credential: String)

/** Un appel vu par le serveur : son id et son état (`ringing`, `active`, `ended`, `declined`, `missed`, `busy`, `canceled`). */
internal data class VoiceCallInfo(val id: String, val state: String)

/** Les routes `voice` du serveur (client généré du contrat) ; les clés et la charge des signaux en base64 standard. */
internal class VoiceRemote @Inject constructor(private val api: AppelsApi) {
    private val base64 = Base64.getEncoder()

    suspend fun iceServers(): List<VoiceIceServer> = mapFailures {
        api.voiceIceServers().value().iceServers.map { VoiceIceServer(it.urls, it.username, it.credential) }
    }

    suspend fun create(callee: String, x25519: ByteArray, mlkem: ByteArray): VoiceCallInfo = mapFailures {
        val body = VoiceCallIn(callee = callee, x25519 = base64.encodeToString(x25519), mlkem = base64.encodeToString(mlkem))
        api.startVoiceCall(body).value().toInfo()
    }

    suspend fun accept(id: String, x25519: ByteArray, kemCiphertext: ByteArray) = mapFailures {
        api.acceptVoiceCall(id, VoiceAcceptIn(x25519 = base64.encodeToString(x25519), kemCt = base64.encodeToString(kemCiphertext))).value()
        Unit
    }

    suspend fun decline(id: String) = mapFailures { api.declineVoiceCall(id).value().let { } }

    suspend fun end(id: String) = mapFailures { api.endVoiceCall(id).value().let { } }

    suspend fun signal(id: String, payload: ByteArray) = mapFailures {
        val response = api.signalVoiceCall(id, VoiceSignalIn(base64.encodeToString(payload)))
        if (response.code() !in 200..299) throw response.failure()
    }

    suspend fun state(id: String): VoiceCallInfo = mapFailures { api.getVoiceCall(id).value().toInfo() }

    private fun VoiceCallOut.toInfo() = VoiceCallInfo(id = id, state = state.value)

    private fun <T> Response<T>.value(): T = if (code() == 200) body() ?: throw DinizFailure.Unavailable else throw failure()

    private fun Response<*>.failure(): DinizFailure = when (code()) {
        401 -> DinizFailure.NotSignedIn
        403, 404, 409, 422 -> DinizFailure.Rejected(errorMessage() ?: tr("Appel impossible pour l'instant."))
        else -> DinizFailure.Unavailable
    }
}

/** `Person` des évènements temps réel (`{handle, display_name, avatar_url}`). */
internal fun JsonObject.toVoicePerson() = VoicePerson(
    handle = this["handle"]?.jsonPrimitive?.contentOrNull.orEmpty(),
    displayName = this["display_name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
    avatarUrl = mediaUrl(this["avatar_url"]?.jsonPrimitive?.contentOrNull),
)

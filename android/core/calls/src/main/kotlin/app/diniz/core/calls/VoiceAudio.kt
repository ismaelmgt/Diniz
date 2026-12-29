package app.diniz.core.calls

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build

/**
 * Le son du téléphone pendant un appel : mode communication, focus audio, haut-parleur ou écouteur, tonalité
 * « Sonnerie… » chez l'appelant. [release] rend le téléphone tel qu'il était avant l'appel (mode, haut-parleur).
 */
internal class VoiceAudio(context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private var active = false
    private var previousMode = AudioManager.MODE_NORMAL
    private var previousSpeaker = false
    private var ringback: ToneGenerator? = null

    private val focus: AudioFocusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build(),
        )
        .setOnAudioFocusChangeListener { }
        .build()

    /** Le début de l'appel (je décroche, ou j'appelle) : la musique s'arrête, le son passe en mode communication. */
    @Suppress("DEPRECATION") // i18n: annotation du compilateur
    fun begin() {
        if (active) return
        active = true
        previousMode = audio.mode
        previousSpeaker = audio.isSpeakerphoneOn
        // Refusé (un autre appel du téléphone en cours) : l'appel DINIZ continue quand même, comme sur l'iPhone.
        audio.requestAudioFocus(focus)
        audio.mode = AudioManager.MODE_IN_COMMUNICATION
        setSpeaker(false)
    }

    /** Le son par le haut-parleur, ou à l'oreille (écouteur, ou le casque branché). */
    fun setSpeaker(on: Boolean) {
        if (Build.VERSION.SDK_INT >= 31) {
            if (on) {
                audio.availableCommunicationDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                    ?.let { audio.setCommunicationDevice(it) }
            } else {
                audio.clearCommunicationDevice()
            }
        } else {
            @Suppress("DEPRECATION") // i18n: annotation du compilateur
            audio.isSpeakerphoneOn = on
        }
    }

    /** La tonalité de retour d'appel, tant que ça sonne chez l'autre. */
    fun startRingback() {
        if (ringback != null) return
        ringback = runCatching { ToneGenerator(AudioManager.STREAM_VOICE_CALL, 60) }.getOrNull()
            ?.also { it.startTone(ToneGenerator.TONE_SUP_RINGTONE) }
    }

    fun stopRingback() {
        ringback?.let {
            it.stopTone()
            it.release()
        }
        ringback = null
    }

    /** La fin de l'appel : tout revient comme avant (mode, haut-parleur, focus). */
    @Suppress("DEPRECATION") // i18n: annotation du compilateur
    fun release() {
        stopRingback()
        if (!active) return
        active = false
        if (Build.VERSION.SDK_INT >= 31) audio.clearCommunicationDevice() else audio.isSpeakerphoneOn = previousSpeaker
        audio.mode = previousMode
        audio.abandonAudioFocusRequest(focus)
    }
}

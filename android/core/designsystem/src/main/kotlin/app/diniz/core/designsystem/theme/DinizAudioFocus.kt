package app.diniz.core.designsystem.theme

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager

/**
 * Le son des œuvres face à la musique du téléphone, comme sur Instagram :
 * muet, l'app laisse jouer ce qui tourne ; le son activé, elle prend la main et la musique s'arrête.
 * Si une autre app reprend le son ensuite, les œuvres repassent en muet.
 */
object DinizAudioFocus {
    private var audio: AudioManager? = null
    private var holding = false

    private val request: AudioFocusRequest by lazy {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build(),
            )
            .setOnAudioFocusChangeListener { change ->
                if (change == AudioManager.AUDIOFOCUS_LOSS) {
                    holding = false
                    DinizPreferences.updateMuted(true)
                }
            }
            .build()
    }

    /** À appeler une fois au lancement, après [DinizPreferences.init] : musique en cours, les œuvres démarrent muettes. */
    fun init(context: Context) {
        val manager = context.getSystemService(AudioManager::class.java).also { audio = it }
        if (manager?.isMusicActive == true) DinizPreferences.updateMuted(true)
    }

    /** Son activé : interrompre la musique du téléphone. Muet : la laisser jouer. */
    fun apply(soundOn: Boolean) {
        val manager = audio ?: return
        if (soundOn && !holding) {
            holding = manager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } else if (!soundOn && holding) {
            manager.abandonAudioFocusRequest(request)
            holding = false
        }
    }
}

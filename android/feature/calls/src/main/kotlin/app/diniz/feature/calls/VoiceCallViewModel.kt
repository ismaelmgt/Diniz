package app.diniz.feature.calls

import androidx.lifecycle.ViewModel
import app.diniz.core.domain.VoiceCall
import app.diniz.core.domain.VoiceCalls
import app.diniz.core.domain.VoicePerson
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow

/** L'appel audio en cours, pour l'écran d'appel et le bouton téléphone d'une conversation. */
@HiltViewModel
class VoiceCallViewModel @Inject constructor(private val calls: VoiceCalls) : ViewModel() {
    val call: StateFlow<VoiceCall?> = calls.current

    fun call(peer: VoicePerson) = calls.call(peer)
    fun answer() = calls.answer()
    fun decline() = calls.decline()
    fun hangUp() = calls.hangUp()
    fun setMuted(muted: Boolean) = calls.setMuted(muted)
    fun setSpeaker(on: Boolean) = calls.setSpeaker(on)
}

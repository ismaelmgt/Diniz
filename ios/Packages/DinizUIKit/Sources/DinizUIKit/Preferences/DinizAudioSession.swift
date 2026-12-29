import AVFoundation

/// Le son des œuvres face à la musique du téléphone, comme sur Instagram :
/// muet, l'app se mêle à ce qui joue ; le son activé, elle prend la main et la musique s'arrête.
public enum DinizAudioSession {
    /// Un appel audio tient la session (CallKit) : les œuvres n'y touchent pas tant qu'il dure.
    @MainActor public static var isCallActive = false

    /// Muet : se mêler à la musique en cours. Son activé : l'interrompre.
    /// Dans les deux cas, le son des œuvres s'entend même téléphone en mode silencieux (comme une app vidéo).
    @MainActor
    public static func apply(soundOn: Bool) {
        guard !isCallActive else { return }
        let session = AVAudioSession.sharedInstance()
        try? session.setCategory(.playback, mode: .moviePlayback, options: soundOn ? [] : [.mixWithOthers])
        try? session.setActive(true)
    }

    /// L'appel est fini : les œuvres retrouvent leur son, muet ou non selon le réglage.
    @MainActor
    public static func callEnded() {
        guard isCallActive else { return }
        isCallActive = false
        apply(soundOn: !UserDefaults.standard.bool(forKey: DinizPreferences.mutedKey))
    }

    /// Une autre app joue du son (musique, podcast) : les œuvres démarrent muettes pour ne pas la couper.
    public static var isOtherAudioPlaying: Bool {
        AVAudioSession.sharedInstance().secondaryAudioShouldBeSilencedHint
    }
}

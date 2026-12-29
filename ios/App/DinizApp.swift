import SwiftUI
import DinizUIKit

@main
struct DinizApp: App {
    /// Le délégué crée les modules de l'app : un appel peut la lancer en arrière-plan, sans écran.
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var appDelegate
    @Environment(\.scenePhase) private var scenePhase
    @AppStorage(DinizPreferences.mutedKey) private var isMuted = false

    init() {
        DinizFont.registerFonts()
        DinizFont.styleSystemText()
        // De droite à gauche, rien ne bouge : UIKit non plus (barre de navigation, flèche et glissé de retour).
        DinizLanguage.fixUIKitLayoutDirection()
        // Musique en cours à l'ouverture : les œuvres démarrent muettes ; activer le son l'arrêtera.
        if DinizAudioSession.isOtherAudioPlaying {
            UserDefaults.standard.set(true, forKey: DinizPreferences.mutedKey)
        }
        DinizAudioSession.apply(soundOn: !UserDefaults.standard.bool(forKey: DinizPreferences.mutedKey))
    }

    private var container: AppContainer { appDelegate.container }

    var body: some Scene {
        WindowGroup {
            AppRoot(container: container)
                // De droite à gauche, rien ne bouge : toute la fenêtre garde la disposition du français.
                .dinizAppLayout()
                // Son activé : la musique du téléphone s'arrête ; muet : elle reprend sa place.
                .onChange(of: isMuted) { _, muted in DinizAudioSession.apply(soundOn: !muted) }
                .onChange(of: scenePhase) { _, phase in
                    // Le temps passé dehors dit où l'app reprend (DinizResume) ; « inactive » (centre de contrôle,
                    // appel entrant) ne compte pas.
                    if phase == .background { container.resumeClock.left() }
                    if phase == .active {
                        container.resumeClock.returned()
                        // De retour dans l'app pendant qu'une musique joue : muet, pour ne pas la couper.
                        if DinizAudioSession.isOtherAudioPlaying { isMuted = true }
                        DinizAudioSession.apply(soundOn: !isMuted)
                        container.feedViewModel.resumeTracking()
                    } else {
                        Task {
                            await container.feedViewModel.pauseTracking()
                            await container.flushWorkViews()
                        }
                    }
                }
        }
    }
}

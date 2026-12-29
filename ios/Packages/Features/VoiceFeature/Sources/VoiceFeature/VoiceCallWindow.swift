import SwiftUI
import UIKit
import DinizUIKit

/// L'écran d'appel dans sa propre fenêtre, au-dessus de tout (feuilles ouvertes comprises) : il s'ouvre d'où que
/// parte l'appel, et même quand l'app revient au premier plan pendant un appel décroché sur l'écran verrouillé.
@available(iOS 26, *)
@MainActor
final class VoiceCallWindow {
    private unowned let center: VoiceCallCenter
    private var window: UIWindow?
    private var wanted = false
    private var activation: NSObjectProtocol?

    init(center: VoiceCallCenter) {
        self.center = center
        // Décroché app fermée : la fenêtre attend que l'app ait une scène au premier plan.
        activation = NotificationCenter.default.addObserver(
            forName: UIScene.didActivateNotification, object: nil, queue: .main
        ) { [weak self] _ in
            MainActor.assumeIsolated { self?.attachIfNeeded() }
        }
    }

    func show() {
        wanted = true
        attachIfNeeded()
    }

    func hide() {
        wanted = false
        window?.isHidden = true
        window = nil
    }

    private func attachIfNeeded() {
        guard wanted, window == nil else { return }
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        guard let scene = scenes.first(where: { $0.activationState == .foregroundActive }) ?? scenes.first else { return }
        let window = UIWindow(windowScene: scene)
        window.windowLevel = .alert + 1
        // Le thème choisi dans DINIZ, comme les autres fenêtres de l'app.
        window.overrideUserInterfaceStyle = scene.windows.first?.overrideUserInterfaceStyle ?? .unspecified
        let host = UIHostingController(rootView: VoiceCallRoot(center: center))
        host.view.backgroundColor = .clear
        window.rootViewController = host
        window.makeKeyAndVisible()
        self.window = window
    }
}

/// Les réglages communs à toute l'app (taille de texte, police), repris dans la fenêtre de l'appel.
@available(iOS 26, *)
private struct VoiceCallRoot: View {
    let center: VoiceCallCenter

    var body: some View {
        Group {
            if let session = center.session {
                VoiceCallScreen(center: center, session: session)
            }
        }
        .dynamicTypeSize(.large)
        .font(DinizFont.interface(DinizFontSize.bodyLarge))
    }
}

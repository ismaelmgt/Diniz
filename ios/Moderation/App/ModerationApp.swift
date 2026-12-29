import SwiftUI
import UIKit
import DinizUIKit

/// DINIZ Modération : l'app de l'équipe. Les signalements et les recours, ce que l'examen automatique a décidé, et
/// l'état des services dont DINIZ dépend. Séparée de l'app DINIZ : elle n'est installée que par l'équipe.
@main
struct ModerationApp: App {
    @State private var store = ModerationStore(baseURL: ModerationConfiguration.apiBaseURL)

    init() {
        DinizFont.registerFonts()
        DinizFont.styleSystemText()
    }

    var body: some Scene {
        WindowGroup {
            Group {
                switch store.phase {
                case .ready: RootView(store: store)
                case .signedOut, .signingIn: SignInView(store: store)
                }
            }
            .preferredColorScheme(.dark)
            .tint(DinizPalette.textPrimary)
        }
    }
}

/// L'adresse du serveur : la variable DINIZ_API_URL (schéma Xcode), sinon la clé DinizAPIURL de l'Info.plist (réglage
/// du build), sinon le serveur local.
enum ModerationConfiguration {
    static var apiBaseURL: URL {
        if let value = ProcessInfo.processInfo.environment["DINIZ_API_URL"], let url = URL(string: value) { return url }
        if let value = Bundle.main.object(forInfoDictionaryKey: "DinizAPIURL") as? String,
           !value.isEmpty, !value.hasPrefix("$("), let url = URL(string: value) {
            return url
        }
        return URL(string: "http://localhost:8000")!
    }
}

/// Le glissé depuis le bord gauche ramène en arrière, même quand le retour du système est remplacé par le chevron
/// de DINIZ (sans bulle), qui le désactive sinon.
extension UINavigationController: @retroactive UIGestureRecognizerDelegate {
    override open func viewDidLoad() {
        super.viewDidLoad()
        interactivePopGestureRecognizer?.delegate = self
    }

    public func gestureRecognizerShouldBegin(_ gestureRecognizer: UIGestureRecognizer) -> Bool {
        viewControllers.count > 1
    }
}

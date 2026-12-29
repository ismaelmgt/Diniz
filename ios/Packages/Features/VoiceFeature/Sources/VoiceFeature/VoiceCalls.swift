import Foundation
import DinizDomain

/// Ce que l'app voit des appels audio, quelle que soit la version d'iOS. Les appels demandent iOS 26 (ML-KEM-768 de
/// CryptoKit) : avant, il n'y en a pas (`make` rend `nil`), et le bouton d'appel n'apparaît pas.
@MainActor
public protocol VoiceCalls: AnyObject {
    /// Un appel est en cours, sonnerie comprise.
    var isInCall: Bool { get }
    /// Compte connecté : écouter les appels qui arrivent par le temps réel.
    func start()
    /// Déconnexion : raccrocher, ne plus écouter.
    func stop()
    /// Appeler quelqu'un (conversation à deux).
    func call(_ person: Person)
    /// Au lancement de l'app (`didFinishLaunching`), à chaque fois : les push VoIP qui font sonner l'iPhone app fermée.
    /// - Parameter onToken: le jeton VoIP (hexadécimal), `nil` quand iOS l'a retiré.
    func registerForVoIPPushes(onToken: @escaping @MainActor (String?) -> Void)
}

public enum DinizVoiceCalls {
    /// Les appels de l'app, ou `nil` avant iOS 26.
    @MainActor
    public static func make(manage: ManageVoiceCalls) -> (any VoiceCalls)? {
        if #available(iOS 26, *) {
            return VoiceCallCenter(manage: manage)
        }
        return nil
    }
}

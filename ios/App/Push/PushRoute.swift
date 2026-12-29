import Foundation
import Observation

/// Ce qu'une notification touchée demande d'ouvrir (`open` dans sa charge, posé par le serveur) : le duel,
/// les demandes d'abonnement, le profil de qui a accepté ma demande, ou l'activité. Les messages gardent leur propre
/// chemin (`conversation_id`).
enum PushRoute: Equatable, Sendable {
    case battle(String)
    case followRequests
    /// Un compte, par son identifiant (il a accepté ma demande d'abonnement).
    case profile(String)
    case activity

    init?(userInfo: [AnyHashable: Any]) {
        guard let open = userInfo["open"] as? [String: Any], let screen = open["screen"] as? String else { return nil }
        let id = open["id"] as? String ?? ""
        switch screen {
        case "battle" where !id.isEmpty: self = .battle(id)
        case "follow_requests": self = .followRequests
        case "profile" where !id.isEmpty: self = .profile(id)
        case "activity": self = .activity
        default: return nil
        }
    }
}

/// La dernière notification touchée, en attente que les onglets l'ouvrent (même au lancement de l'app par elle).
@MainActor
@Observable
final class PushRouter {
    var requested: PushRoute?
}

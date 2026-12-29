import Foundation
import Observation
import DinizDomain
import DinizUIKit

/// L'onglet Infinite : la galerie des piles, en trois fils comme Général ; une pile ouvre les mères en plein écran, de bas en haut comme dans le fil.
/// Chacune garde sa propre chaîne (on peut entrer dans une réponse, changer de mère, puis revenir où l'on en était).
@MainActor
@Observable
public final class EchoViewModel {
    public private(set) var state = EchoState()
    /// La chaîne parcourue dans chaque mère, gardée d'un rechargement à l'autre.
    public private(set) var chains: [String: EchoChainModel] = [:]
    public let center: DinizEchoCenter

    public init(center: DinizEchoCenter) {
        self.center = center
        // Le fil choisi la dernière fois : on le retrouve en revenant dans l'app.
        if let saved = UserDefaults.standard.string(forKey: DinizPreferences.echoModeKey).flatMap(FeedMode.init(rawValue:)) {
            state.mode = saved
        }
    }

    public func send(_ intent: EchoIntent) {
        switch intent {
        case .load:
            Task { await load() }
        case .selectMode(let mode):
            state.mode = mode
            UserDefaults.standard.set(mode.rawValue, forKey: DinizPreferences.echoModeKey)
        case .open(let workID):
            state.openedID = workID
            state.currentID = workID
            state.isOpen = true
        case .close:
            state.isOpen = false
        case .show(let workID):
            if let workID { state.currentID = workID }
        }
    }

    private func load() async {
        guard state.loadState != .loading else { return }
        state.loadState = .loading
        if center.myHandle == nil { await center.load() }
        state.myHandle = center.myHandle
        do {
            async let piles = center.gallery()
            let mothers = try await center.mothers()
            state.gallery = (try? await piles) ?? state.gallery
            for mother in mothers where chains[mother.id] == nil {
                chains[mother.id] = EchoChainModel(start: mother, center: center)
            }
            state.mothers = mothers
            if state.currentID == nil || !mothers.contains(where: { $0.id == state.currentID }) {
                state.currentID = mothers.first?.id
            }
            state.loadState = .loaded
        } catch {
            state.loadState = .failed
        }
    }
}

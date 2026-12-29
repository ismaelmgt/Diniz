import DinizDomain
import Observation
import SwiftUI

/// Mes relais : l'état « relayée » de chaque œuvre. Fourni une fois par l'app ; le bouton Relais de chaque page
/// d'œuvre s'en sert. Relayer agit au premier toucher, et se reprend de même.
@MainActor
@Observable
public final class DinizRelayCenter {
    public private(set) var relayedIDs: Set<String> = []
    public private(set) var message: String?
    private let repository: RelayRepository

    public init(repository: RelayRepository) {
        self.repository = repository
    }

    public func load() async {
        if let ids = try? await repository.relayedIDs() { relayedIDs = Set(ids) }
    }

    public func isRelayed(_ workID: String) -> Bool { relayedIDs.contains(workID) }

    /// Relayer, ou ne plus relayer : l'état change tout de suite et revient si le serveur refuse.
    public func toggle(_ workID: String) async {
        let wasRelayed = relayedIDs.contains(workID)
        if wasRelayed { relayedIDs.remove(workID) } else { relayedIDs.insert(workID) }
        do {
            if wasRelayed { try await repository.unrelay(workID: workID) } else { try await repository.relay(workID: workID) }
            message = nil
        } catch {
            if wasRelayed { relayedIDs.insert(workID) } else { relayedIDs.remove(workID) }
            if case DinizFailure.rejected(let reason) = error { message = reason } else {
                message = String(localized: "Ça n'a pas abouti. Réessaie dans un instant.")
            }
        }
    }

    public func clearMessage() { message = nil }
}

public extension EnvironmentValues {
    @Entry var dinizRelays: DinizRelayCenter? = nil
}

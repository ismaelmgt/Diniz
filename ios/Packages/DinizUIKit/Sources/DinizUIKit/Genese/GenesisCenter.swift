import SwiftUI
import Observation
import DinizDomain

/// La Genèse (les stories de DINIZ), partagée par l'app : la rangée en haut de Messages, mes Genèses, le lecteur et
/// l'ajout d'un fragment. Posée une fois à la racine (`\.dinizGenesis`).
@MainActor
@Observable
public final class GenesisCenter {
    @ObservationIgnored private let repository: any GenesisRepository

    /// La rangée : les artistes que je suis (et moi) qui ont posé des fragments ces dernières 24 h.
    public private(set) var rail: [GenesisRailEntry] = []
    /// Mes Genèses (en cours d'abord).
    public private(set) var mine: [GenesisSummary] = []
    public private(set) var isSending = false
    /// Ce qui n'a pas abouti, à dire dans l'écran qui l'a demandé.
    public var message: String?

    public init(repository: any GenesisRepository) {
        self.repository = repository
    }

    public var openGeneses: [GenesisSummary] { mine.filter(\.isOpen) }

    public func loadRail() async {
        if let entries = try? await repository.rail() { rail = entries }
    }

    public func loadMine() async {
        if let all = try? await repository.mine() { mine = all.sorted { $0.isOpen && !$1.isOpen } }
    }

    public func fragments(of handle: String) async -> [GenesisFragment] {
        (try? await repository.fragments(of: handle)) ?? []
    }

    public func workGenesis(_ workID: String) async -> WorkGenesis? {
        try? await repository.ofWork(workID: workID)
    }

    /// Pose une story : dans une œuvre en cours (existante, ou nouvelle si `newTitle` est donné), ou simple (ni l'une
    /// ni l'autre : elle ne raconte aucune œuvre). `true` une fois posée.
    public func add(
        _ file: GenesisMediaFile, to genesisID: String?, newTitle: String?, note: String, sound: StorySoundChoice? = nil
    ) async -> Bool {
        guard !isSending else { return false }
        isSending = true
        message = nil
        defer { isSending = false }
        do {
            var target = genesisID
            if let newTitle {
                target = try await repository.create(title: newTitle).id
            }
            if let target {
                _ = try await repository.addFragment(genesisID: target, file: file, note: note, sound: sound)
            } else {
                _ = try await repository.addSimple(file: file, note: note, sound: sound)
            }
            await loadMine()
            await loadRail()
            return true
        } catch DinizFailure.rejected(let reason) {
            message = reason
        } catch {
            message = String(localized: "La story n'est pas partie. Vérifie ta connexion et réessaie.")
        }
        return false
    }

    public func markSeen(_ fragment: GenesisFragment) {
        guard !fragment.seen else { return }
        Task {
            try? await repository.markSeen(fragmentID: fragment.id)
            await loadRail()
        }
    }

    public func deleteFragment(_ fragment: GenesisFragment) async -> Bool {
        do {
            try await repository.deleteFragment(id: fragment.id)
            await loadRail()
            await loadMine()
            return true
        } catch DinizFailure.rejected(let reason) {
            message = reason
        } catch {
            message = String(localized: "Le serveur ne répond pas. Réessaie dans un instant.")
        }
        return false
    }

    /// L'œuvre publiée née de cette Genèse : elle s'y attache pour toujours.
    public func attach(_ genesisID: String, to workID: String) async -> Bool {
        message = nil
        do {
            try await repository.attach(genesisID: genesisID, workID: workID)
            await loadMine()
            await loadRail()
            return true
        } catch DinizFailure.rejected(let reason) {
            message = reason
        } catch {
            message = String(localized: "Le serveur ne répond pas. Réessaie dans un instant.")
        }
        return false
    }
}

public extension EnvironmentValues {
    /// La Genèse de l'app ; `nil` hors connexion (pas de rangée, pas de lien vers la naissance).
    @Entry var dinizGenesis: GenesisCenter?
}

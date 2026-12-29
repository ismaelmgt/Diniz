import Foundation
import Observation
import DinizDomain

/// Import des publications Instagram : archive, sélection, domaine et titre, publication.
@MainActor
@Observable
public final class ImportViewModel {
    public enum Step: Equatable, Sendable {
        case intro, sending, review
        case done(published: Int)
    }

    public private(set) var step: Step = .intro
    public private(set) var items: [ImportItem] = []
    public private(set) var selected: Set<String> = []
    /// Domaine appliqué à la sélection ; une publication peut avoir le sien (crayon).
    public private(set) var domain: ArtDomain?
    public private(set) var domains: [ArtDomain] = []
    public private(set) var overrides: [String: (title: String, domain: ArtDomain?)] = [:]
    /// Bilan du dernier envoi (ignorées, déjà importées).
    public private(set) var note: String?
    public private(set) var message: String?
    public private(set) var isPublishing = false
    /// Appelé après une publication : l'atelier se recharge.
    public var onPublished: @MainActor () -> Void = {}

    private let importArchive: ImportInstagramArchive
    private let loadItems: LoadImportItems
    private let publishItems: PublishImportItems
    private let discardItem: DiscardImportItem
    private let loadOpenDomains: LoadOpenDomains

    public init(
        importArchive: ImportInstagramArchive, loadItems: LoadImportItems, publishItems: PublishImportItems,
        discardItem: DiscardImportItem, loadOpenDomains: LoadOpenDomains
    ) {
        self.importArchive = importArchive
        self.loadItems = loadItems
        self.publishItems = publishItems
        self.discardItem = discardItem
        self.loadOpenDomains = loadOpenDomains
    }

    public func title(of item: ImportItem) -> String { overrides[item.id]?.title ?? item.suggestedTitle }
    /// Domaine de la publication ; `nil` : publication libre (par défaut).
    public func domain(of item: ImportItem) -> ArtDomain? {
        if let override = overrides[item.id] { return override.domain }
        return domain
    }

    /// À l'ouverture : une liste d'import en cours reprend où on l'avait laissée.
    public func start() async {
        message = nil
        domains = (try? await loadOpenDomains()) ?? []
        if let pending = try? await loadItems(), !pending.isEmpty {
            show(pending)
        } else if case .review = step {
            step = .intro
        }
    }

    public func send(archive: URL) async {
        step = .sending
        message = nil
        do {
            let summary = try await importArchive(archive: archive)
            var parts: [String] = []
            if summary.unsupported > 0 { parts.append(String(localized: "\(summary.unsupported) ignorées (format non accepté)")) }
            if summary.alreadyImported > 0 { parts.append(String(localized: "\(summary.alreadyImported) déjà importées")) }
            if summary.postponed > 0 { parts.append(String(localized: "\(summary.postponed) à reprendre plus tard")) }
            note = parts.isEmpty ? nil : parts.joined(separator: " · ")
            if summary.items.isEmpty {
                step = .intro
                if summary.postponed > 0, let reason = summary.postponedReason {
                    message = reason + " " + String(localized: "Renvoie la même archive plus tard : la suite s'ajoutera.")
                } else {
                    message = String(localized: "Aucune nouvelle publication dans cette archive.")
                }
            } else {
                show(summary.items)
            }
        } catch DinizFailure.rejected(let reason) {
            step = .intro
            message = reason
        } catch {
            step = .intro
            message = String(localized: "L'envoi n'a pas abouti. Vérifie ta connexion et réessaie.")
        }
    }

    public func toggle(_ id: String) {
        if selected.contains(id) { selected.remove(id) } else { selected.insert(id) }
    }

    public func toggleAll() {
        selected = selected.count == items.count ? [] : Set(items.map(\.id))
    }

    public func select(domain: ArtDomain?) { self.domain = domain }

    public func edit(_ id: String, title: String, domain: ArtDomain?) {
        overrides[id] = (title.trimmingCharacters(in: .whitespacesAndNewlines), domain)
    }

    public func publish() async {
        let chosen = items.filter { selected.contains($0.id) }
        let choices = chosen.compactMap { item -> ImportChoice? in
            guard !title(of: item).isEmpty else { return nil }
            return ImportChoice(itemID: item.id, domain: self.domain(of: item), title: String(title(of: item).prefix(2200)))
        }
        guard !choices.isEmpty, choices.count == chosen.count, !isPublishing else {
            message = String(localized: "Donne un titre à chaque publication cochée.")
            return
        }
        isPublishing = true
        message = nil
        defer { isPublishing = false }
        do {
            let count = try await publishItems(choices)
            let published = Set(choices.map(\.itemID))
            items.removeAll { published.contains($0.id) }
            selected.subtract(published)
            step = .done(published: count)
            onPublished()
        } catch DinizFailure.rejected(let reason) {
            message = reason
        } catch {
            message = String(localized: "La publication n'a pas abouti. Réessaie dans un instant.")
        }
    }

    /// Écarte les publications non cochées : elles ne reviendront pas à un prochain import.
    public func discardUnselected() async {
        for item in items where !selected.contains(item.id) {
            if (try? await discardItem(itemID: item.id)) != nil { items.removeAll { $0.id == item.id } }
        }
        if items.isEmpty { step = .intro }
    }

    public func continueImport() {
        step = items.isEmpty ? .intro : .review
    }

    private func show(_ list: [ImportItem]) {
        items = list
        selected = Set(list.map(\.id))
        step = .review
    }
}

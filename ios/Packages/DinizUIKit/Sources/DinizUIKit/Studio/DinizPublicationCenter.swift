import DinizDomain
import Foundation
import Observation
import SwiftUI
import UIKit

/// Une publication qui part : la barre en haut de l'app la suit d'un onglet à l'autre.
public struct TrackedPublication: Identifiable, Equatable {
    public let id: String
    public var title: String
    public var thumbnail: UIImage?
    public var state: DraftState
    public var progress: Double
    public var failure: String
    public var contentID: String
    public var finishedAt: Date?
    /// Une réponse de l'écho : l'œuvre à laquelle elle répond ; vide sinon.
    public var replyTo: String = ""
    /// Où elle paraît, et les personnes créditées (prévenues de leur crédit) : l'écran « En ligne ».
    public var salon: ArtDomain?
    public var credits: [String] = []
}

/// Le chemin des publications pour toute l'app : catalogue des filtres, brouillons, envoi des originaux,
/// publications en cours (la barre), publication sûre et programmation.
@MainActor
@Observable
public final class DinizPublicationCenter {
    public let repository: PublicationRepository
    public let uploads: StudioUploads
    public private(set) var filters: [FilterPreset] = []
    public private(set) var drafts: [PublicationDraft] = []
    public private(set) var tracked: [TrackedPublication] = []
    /// Ce qui n'a pas pu partir, par brouillon : le refus du serveur (ou l'absence de réseau) à un « Réessayer » ou à un
    /// « Publier tout de suite ». La barre et la ligne du brouillon le montrent, jusqu'au prochain essai.
    public private(set) var refusals: [String: String] = [:]
    /// Une publication vient d'aboutir : le profil et les fils se rechargent.
    public var onPublished: (() -> Void)?
    /// Une réponse de l'écho vient d'aboutir (l'œuvre visée) : l'écho et mon don sur cette œuvre se rechargent.
    public var onReplied: ((String) -> Void)?
    /// Mes duels en création dont l'œuvre n'est pas encore envoyée (« Ça t'attend », dans Créer), fournis par l'app.
    public var loadWaitingDuels: (@Sendable () async -> [Battle])?
    private var polling: Task<Void, Never>?

    public init(repository: PublicationRepository) {
        self.repository = repository
        uploads = StudioUploads(repository: repository)
    }

    /// Au lancement (une fois connecté) : la file d'envoi reprend, et les publications parties avant aussi.
    public func start() {
        uploads.resume()
        Task {
            await loadFilters()
            await refreshDrafts()
            for draft in drafts where draft.state == .enPublication { track(draft, thumbnail: nil) }
        }
    }

    public func loadFilters() async {
        guard filters.isEmpty else { return }
        filters = (try? await repository.filters()) ?? []
    }

    public func refreshDrafts() async {
        if let list = try? await repository.drafts() { drafts = list }
    }

    /// Remixer l'œuvre d'un autre : un brouillon à moi, garni de ses médias, qui portera son crédit.
    public func startRemix(of contentID: String) async throws -> PublicationDraft {
        let draft = try await repository.startRemix(contentID: contentID)
        await refreshDrafts()
        return draft
    }

    // MARK: - Publier

    /// Publie (la même clé ne publie jamais deux fois) et suit la publication dans la barre ; l'écran se ferme tout de suite.
    public func publish(_ draft: PublicationDraft, key: String, thumbnail: UIImage?) async throws {
        let sent = try await repository.publish(draftID: draft.id, key: key)
        track(sent, thumbnail: thumbnail)
        await refreshDrafts()
    }

    public func schedule(_ draft: PublicationDraft, at date: Date) async throws {
        _ = try await repository.schedule(draftID: draft.id, at: date)
        await refreshDrafts()
    }

    public func unschedule(_ draftID: String) async {
        _ = try? await repository.unschedule(draftID: draftID)
        await refreshDrafts()
    }

    public func retry(_ draftID: String) async {
        refusals[draftID] = nil
        let draft: PublicationDraft
        do {
            draft = try await repository.retry(draftID: draftID)
        } catch {
            refuse(draftID, error)
            return
        }
        let thumbnail = tracked.first { $0.id == draftID }?.thumbnail
        track(draft, thumbnail: thumbnail)
        await refreshDrafts()
    }

    /// « Publier tout de suite » une programmée, depuis la liste des brouillons : un refus s'affiche sur sa ligne.
    public func publishNow(_ draft: PublicationDraft) async {
        refusals[draft.id] = nil
        do {
            try await publish(draft, key: UUID().uuidString, thumbnail: nil)
        } catch {
            refuse(draft.id, error)
        }
    }

    private func refuse(_ draftID: String, _ error: Error) {
        if case DinizFailure.rejected(let reason) = error {
            refusals[draftID] = reason
        } else {
            refusals[draftID] = String(localized: "La publication n'a pas abouti. Réessaie dans un instant.")
        }
    }

    public func delete(_ draftID: String) async {
        try? await repository.delete(draftID: draftID)
        tracked.removeAll { $0.id == draftID }
        refusals[draftID] = nil
        await refreshDrafts()
    }

    public func dismissTracked(_ draftID: String) {
        tracked.removeAll { $0.id == draftID }
    }

    // MARK: - Suivre

    private func track(_ draft: PublicationDraft, thumbnail: UIImage?) {
        let entry = TrackedPublication(
            id: draft.id, title: draft.text.components(separatedBy: "\n").first ?? "", thumbnail: thumbnail,
            state: draft.state, progress: progress(of: draft), failure: draft.failure, contentID: draft.contentID,
            finishedAt: draft.state == .publie ? .now : nil, replyTo: draft.replyTo,
            salon: draft.salon, credits: draft.credits.map(\.handle).filter { !$0.isEmpty }
        )
        if let index = tracked.firstIndex(where: { $0.id == draft.id }) {
            tracked[index] = entry
        } else {
            tracked.insert(entry, at: 0)
        }
        if draft.state == .publie { finished(entry) }
        startPolling()
    }

    /// L'avancée : l'envoi des originaux compte pour l'essentiel, la préparation par le serveur pour la fin.
    private func progress(of draft: PublicationDraft) -> Double {
        switch draft.state {
        case .publie: return 1
        case .enPublication:
            var ids = draft.media.map(\.uploadID)
            if !draft.soundUploadID.isEmpty { ids.append(draft.soundUploadID) }
            return min(uploads.overallProgress(ids) * 0.85, 0.85) + (draft.media.allSatisfy(\.ready) ? 0.1 : 0)
        default: return 0
        }
    }

    private func finished(_ entry: TrackedPublication) {
        if entry.replyTo.isEmpty {
            onPublished?()
        } else {
            onReplied?(entry.replyTo)
            // La suite est en ligne : l'écran qui l'a lancée peut ouvrir son Infinite.
            NotificationCenter.default.post(
                name: .dinizEchoReplyPublished, object: entry.replyTo, userInfo: ["content": entry.contentID]
            )
        }
    }

    private func startPolling() {
        guard polling == nil else { return }
        polling = Task { [weak self] in
            while let self, !Task.isCancelled {
                let active = tracked.filter { $0.state == .enPublication }
                // « En ligne » reste quelques secondes (le temps de toucher « Voir »), puis la barre s'efface.
                tracked.removeAll { $0.state == .publie && ($0.finishedAt ?? .now).timeIntervalSinceNow < -8 }
                if active.isEmpty && tracked.allSatisfy({ $0.state != .publie }) { break }
                for entry in active {
                    guard let draft = try? await repository.draft(id: entry.id) else { continue }
                    var updated = entry
                    updated.state = draft.state
                    updated.progress = max(entry.progress, progress(of: draft))
                    updated.failure = draft.failure
                    updated.contentID = draft.contentID
                    if draft.state == .publie {
                        updated.finishedAt = .now
                        finished(updated)
                    }
                    if let index = tracked.firstIndex(where: { $0.id == entry.id }) { tracked[index] = updated }
                }
                try? await Task.sleep(for: .seconds(1.2))
            }
            self?.polling = nil
        }
    }
}

private struct PublicationCenterKey: EnvironmentKey {
    static let defaultValue: DinizPublicationCenter? = nil
}

public extension EnvironmentValues {
    /// Le chemin des publications, posé à la racine de l'app.
    var publicationCenter: DinizPublicationCenter? {
        get { self[PublicationCenterKey.self] }
        set { self[PublicationCenterKey.self] = newValue }
    }
}

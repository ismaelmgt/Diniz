import SwiftUI
import DinizDomain

/// L'écho, partagé par toute l'app : répondre à une œuvre (depuis sa page ou le portefeuille), l'ouvrir dans l'écho,
/// et mes échos enregistrés, rangés à part des œuvres (catégorie Échos de l'onglet Enregistrés).
@MainActor
@Observable
public final class DinizEchoCenter {
    public private(set) var isSending = false
    public private(set) var message: String?
    /// Arts proposés pour une réponse.
    public private(set) var domains: [ArtDomain] = []
    /// Mon identifiant : dans un portefeuille, mes réponses montrent tout de suite le sens de mon don en cours.
    public private(set) var myHandle: String?

    /// Mon identifiant, chargé s'il ne l'est pas encore.
    public func currentHandle() async -> String? {
        if myHandle == nil { myHandle = await loadMyHandle() }
        return myHandle
    }
    /// Don d'aura sur les œuvres ouvertes dans l'écho ; mon don de départ quand je réponds.
    public let gifts: AuraGiftSession
    /// Aura mise à jour après un don dans l'écho (l'œuvre affichée la montre sans attendre un rechargement).
    private var auras: [String: WorkAura] = [:]
    private let repository: EchoRepository
    private let loadDomains: @Sendable () async -> [ArtDomain]
    private let loadMyHandle: @Sendable () async -> String?

    public init(
        repository: EchoRepository, gifts: AuraGiftSession, loadDomains: @escaping @Sendable () async -> [ArtDomain],
        loadMyHandle: @escaping @Sendable () async -> String?
    ) {
        self.repository = repository
        self.gifts = gifts
        self.loadDomains = loadDomains
        self.loadMyHandle = loadMyHandle
        // Don accepté : l'aura affichée suit, et l'écho se recharge (le sens de mes réponses a pu changer).
        gifts.onGiven = { [weak self] id, aura in
            self?.auras[id] = aura
            NotificationCenter.default.post(name: .dinizEchoChanged, object: id)
        }
    }

    /// L'œuvre telle qu'à l'écran : avec son aura à jour si je viens de lui en donner.
    public func shown(_ work: Work) -> Work {
        guard let aura = auras[work.id] else { return work }
        var updated = work
        updated.aura = aura
        return updated
    }

    public func load() async {
        if domains.isEmpty { domains = await loadDomains() }
        if myHandle == nil { myHandle = await loadMyHandle() }
    }

    public func mothers() async throws -> [EchoWork] {
        try await repository.mothers()
    }

    public func gallery() async throws -> [EchoGalleryItem] {
        try await repository.gallery()
    }

    public func work(_ id: String) async throws -> EchoWork {
        try await repository.work(id: id)
    }

    /// Le plan du fil auquel appartient cette œuvre.
    public func thread(of id: String) async throws -> EchoThread {
        try await repository.thread(of: id)
    }

    /// La section Échos d'un profil : ses fils (vide si elle est réservée à ses abonnés).
    public func echoes(of handle: String) async -> [EchoGalleryItem] {
        (try? await repository.echoes(of: handle)) ?? []
    }

    public func clearMessage() { message = nil }

    private func fail(_ error: Error) {
        if case DinizFailure.rejected(let reason) = error { message = reason } else {
            message = String(localized: "Ça n'a pas abouti. Réessaie dans un instant.")
        }
    }
}

public extension Notification.Name {
    /// Une réponse vient d'être publiée, ou un don a changé le sens d'une réponse (objet : l'œuvre concernée).
    static let dinizEchoChanged = Notification.Name("diniz.echo.changed")
    /// Une suite vient d'être publiée : `object` est l'œuvre continuée, `userInfo["content"]` la nouvelle suite.
    static let dinizEchoReplyPublished = Notification.Name("diniz.echo.replyPublished")
}

public extension EnvironmentValues {
    /// L'écho de l'app ; `nil` hors de l'app connectée (le bouton Écho des pages d'œuvre disparaît).
    @Entry var dinizEcho: DinizEchoCenter? = nil
}

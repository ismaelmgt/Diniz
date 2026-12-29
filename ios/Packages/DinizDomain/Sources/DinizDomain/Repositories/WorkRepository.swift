import Foundation

/// Une personne et ce qu'elle a donné à une œuvre (les dons sont publics).
public struct WorkDonor: Identifiable, Equatable, Sendable {
    public let handle: String
    public let displayName: String
    public let points: Double
    /// Photo de profil ; `nil` : les initiales.
    public let avatarURL: URL?
    public var id: String { handle }

    public init(handle: String, displayName: String, points: Double, avatarURL: URL? = nil) {
        self.handle = handle
        self.displayName = displayName
        self.points = points
        self.avatarURL = avatarURL
    }
}

/// Qui a donné et qui a retiré de l'aura à une œuvre, et mon propre don.
public struct WorkDonors: Equatable, Sendable {
    public let gave: [WorkDonor]
    public let took: [WorkDonor]
    public let myPoints: Double

    public init(gave: [WorkDonor], took: [WorkDonor], myPoints: Double) {
        self.gave = gave
        self.took = took
        self.myPoints = myPoints
    }
}

/// Crédit à enregistrer : identifiant DINIZ et rôle.
public struct CreditDraft: Equatable, Sendable {
    public var handle: String
    public var role: String

    public init(handle: String, role: String) {
        self.handle = handle
        self.role = role
    }
}

public protocol WorkRepository: Sendable {
    /// Envoie les médias (1 à 10, un carrousel) puis publie l'œuvre ; `domain` nil : publication libre.
    func publish(domain: ArtDomain?, title: String, media: [MediaUpload], credits: [CreditDraft]) async throws
    /// Propose l'œuvre au Créatif (un salon) ou l'en retire (`nil`).
    func setSalon(workID: String, domain: ArtDomain?) async throws
    /// Le texte, les crédits et, si `altText` n'est pas `nil`, la description de l'image.
    func update(workID: String, text: String, altText: String?, credits: [CreditDraft]) async throws -> [WorkCredit]
    /// Refusé pendant une battle ou un appel en cours.
    func delete(workID: String) async throws
    func donors(workID: String) async throws -> WorkDonors
    /// « Remixée par » : les remix de cette œuvre, les plus récents d'abord.
    func remixes(workID: String) async throws -> [RemixLine]
    /// Ouvrir ou fermer mon œuvre au remix.
    func setRemixOpen(workID: String, open: Bool) async throws
}

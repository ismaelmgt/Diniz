import Foundation

/// Un direct en cours : un artiste filme son atelier pour ses abonnés.
public struct LiveStream: Identifiable, Equatable, Sendable {
    public let id: String
    public let creator: Person
    /// L'œuvre en cours dont il parle ; vide : aucune.
    public let title: String
    public let startedAt: Date
    public let isMine: Bool
    /// Une image du direct, renouvelée toutes les dix secondes par l'artiste (la vignette la montre) ; `nil` : aucune.
    public let snapshotURL: URL?
    /// Chiffré de bout en bout : la clé publique ML-DSA-65 de l'artiste (base64) ; vide : non chiffré.
    public let signingKey: String

    public init(
        id: String, creator: Person, title: String, startedAt: Date, isMine: Bool, snapshotURL: URL? = nil,
        signingKey: String = ""
    ) {
        self.id = id
        self.creator = creator
        self.title = title
        self.startedAt = startedAt
        self.isMine = isMine
        self.snapshotURL = snapshotURL
        self.signingKey = signingKey
    }
}

/// De quoi entrer dans la salle d'un direct : l'adresse du serveur vidéo et mon jeton (publier ou regarder).
public struct LiveAccess: Sendable {
    public let stream: LiveStream
    public let url: String
    public let token: String

    public init(stream: LiveStream, url: String, token: String) {
        self.stream = stream
        self.url = url
        self.token = token
    }
}

public protocol StreamRepository: Sendable {
    /// Les directs en cours de ceux que je suis (et le mien).
    func live() async throws -> [LiveStream]
    /// Lancer un direct, qui parle peut-être d'une œuvre en cours (existante, ou nouvelle à ce nom).
    func start(genesisID: String?, newTitle: String?, signingKey: String) async throws -> LiveAccess
    func join(streamID: String) async throws -> LiveAccess
    func end(streamID: String) async throws
    /// Le revoir en story : l'enregistrement du direct (déjà envoyé) devient une story.
    func replay(streamID: String, mediaID: String) async throws
    /// Une image de mon direct en cours (JPEG), pour sa vignette.
    func sendSnapshot(streamID: String, jpeg: Data) async throws
}

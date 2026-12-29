import Foundation

/// Import des publications Instagram : envoyer l'archive, lister, publier ou écarter.
public struct ImportInstagramArchive: Sendable {
    private let repository: any ImportRepository
    public init(repository: any ImportRepository) { self.repository = repository }
    public func callAsFunction(archive: URL) async throws -> ImportSummary { try await repository.importInstagram(archive: archive) }
}

public struct LoadImportItems: Sendable {
    private let repository: any ImportRepository
    public init(repository: any ImportRepository) { self.repository = repository }
    public func callAsFunction() async throws -> [ImportItem] { try await repository.pending() }
}

public struct PublishImportItems: Sendable {
    private let repository: any ImportRepository
    public init(repository: any ImportRepository) { self.repository = repository }
    public func callAsFunction(_ choices: [ImportChoice]) async throws -> Int { try await repository.publish(choices) }
}

public struct DiscardImportItem: Sendable {
    private let repository: any ImportRepository
    public init(repository: any ImportRepository) { self.repository = repository }
    public func callAsFunction(itemID: String) async throws { try await repository.discard(itemID: itemID) }
}

/// Charge les salons ouverts, dans l'ordre décidé par le serveur.
public struct LoadOpenDomains: Sendable {
    private let repository: any CatalogRepository

    public init(repository: any CatalogRepository) {
        self.repository = repository
    }

    public func callAsFunction() async throws -> [ArtDomain] {
        try await repository.openDomains()
    }
}

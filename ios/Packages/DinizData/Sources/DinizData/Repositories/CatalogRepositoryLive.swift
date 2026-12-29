import DinizDomain
import DinizNetwork

/// Salons ouverts, lus sur le serveur (GET /v1/domains).
public struct CatalogRepositoryLive: CatalogRepository {
    private let client: Client

    public init(client: Client) {
        self.client = client
    }

    public func openDomains() async throws -> [ArtDomain] {
        switch try await client.listDomains() {
        case .ok(let response):
            return try response.body.json.compactMap { ArtDomain(rawValue: $0.id.rawValue) }
        case .undocumented(let status, _):
            throw RepositoryError.unexpectedStatus(status)
        }
    }
}

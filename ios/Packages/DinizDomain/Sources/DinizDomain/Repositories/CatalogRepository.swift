/// Accès aux salons ouverts. Implémenté par DinizData, injecté par l'App.
public protocol CatalogRepository: Sendable {
    func openDomains() async throws -> [ArtDomain]
}

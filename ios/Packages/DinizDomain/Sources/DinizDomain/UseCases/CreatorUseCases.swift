public struct LoadCreatorProfile: Sendable {
    private let repository: any CreatorRepository
    public init(repository: any CreatorRepository) { self.repository = repository }
    public func callAsFunction(handle: String) async throws -> CreatorProfile { try await repository.profile(handle: handle) }
}

/// Suggestions de comptes pendant la saisie d'un nom ou d'un @identifiant ; rien si le serveur ne répond pas.
public struct SearchCreators: Sendable {
    private let repository: any CreatorRepository
    public init(repository: any CreatorRepository) { self.repository = repository }
    public func callAsFunction(query: String) async -> [Person] { (try? await repository.search(query: query)) ?? [] }
}

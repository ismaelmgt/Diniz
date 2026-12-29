public protocol CreatorRepository: Sendable {
    func profile(handle: String) async throws -> CreatorProfile
    /// Les comptes qui correspondent à ce qu'on tape (un nom, un @identifiant).
    func search(query: String) async throws -> [Person]
}

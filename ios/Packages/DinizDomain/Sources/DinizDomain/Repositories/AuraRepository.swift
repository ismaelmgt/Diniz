public protocol AuraRepository: Sendable {
    func mine(workID: String) async throws -> MyWorkAura
    /// Règle mon don sur une œuvre à `points` (−5 à +5 ; 0 le reprend).
    func setMine(workID: String, points: Int, watchedRatio: Double) async throws -> AuraGiftResult
    func creatorAura(accountID: String) async throws -> [DomainAura]
}

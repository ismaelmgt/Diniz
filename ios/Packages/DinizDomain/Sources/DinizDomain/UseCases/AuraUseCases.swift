/// Charge un fil du Général : Pour toi, Abonnements ou Récent (le même pour tous).
public struct LoadFeedWorks: Sendable {
    private let repository: any FeedRepository
    public init(repository: any FeedRepository) { self.repository = repository }
    public func callAsFunction(_ mode: FeedMode, limit: Int = 30) async throws -> [Work] {
        switch mode {
        case .pourToi: try await repository.forYouWorks(limit: limit)
        case .abonnements: try await repository.followingWorks(limit: limit)
        case .recent: try await repository.recentWorks(limit: limit)
        }
    }
}

/// « Pas pour moi » : écarter une œuvre de mes fils, ou l'y remettre.
public struct HideFromFeed: Sendable {
    private let repository: any FeedRepository
    public init(repository: any FeedRepository) { self.repository = repository }
    public func callAsFunction(workID: String) async throws { try await repository.hide(workID: workID) }
    public func undo(workID: String) async throws { try await repository.unhide(workID: workID) }
}

/// Mon don sur une œuvre (au plus 5 points, dans un seul sens).
public struct LoadMyWorkAura: Sendable {
    private let repository: any AuraRepository
    public init(repository: any AuraRepository) { self.repository = repository }
    public func callAsFunction(workID: String) async throws -> MyWorkAura { try await repository.mine(workID: workID) }
}

/// Règle mon don sur une œuvre : −5 à +5, 0 le reprend. Les règles (plafond, pondération) sont appliquées par le serveur.
public struct GiveAura: Sendable {
    private let repository: any AuraRepository
    public init(repository: any AuraRepository) { self.repository = repository }
    public func callAsFunction(workID: String, points: Int, watchedRatio: Double) async throws -> AuraGiftResult {
        try await repository.setMine(workID: workID, points: points, watchedRatio: watchedRatio)
    }
}

/// Aura d'un créateur, domaine par domaine.
public struct LoadCreatorAura: Sendable {
    private let repository: any AuraRepository
    public init(repository: any AuraRepository) { self.repository = repository }
    public func callAsFunction(accountID: String) async throws -> [DomainAura] {
        try await repository.creatorAura(accountID: accountID)
    }
}

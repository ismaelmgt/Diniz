/// Battles : lecture, défi, réponse et participation. Les règles (anonymat, proches, clôture) sont côté serveur.
public struct LoadBattles: Sendable {
    private let repository: any BattleRepository
    public init(repository: any BattleRepository) { self.repository = repository }
    public func callAsFunction(scope: BattleScope, domain: ArtDomain? = nil, limit: Int? = nil) async throws -> [Battle] {
        try await repository.battles(scope: scope, domain: domain, limit: limit)
    }

    /// Combien il y en a (« Toutes les battles · N »), sans les charger.
    public func count(scope: BattleScope, domain: ArtDomain? = nil) async throws -> Int {
        try await repository.battleCount(scope: scope, domain: domain)
    }
}

public struct LoadBattle: Sendable {
    private let repository: any BattleRepository
    public init(repository: any BattleRepository) { self.repository = repository }
    public func callAsFunction(id: String) async throws -> Battle { try await repository.battle(id: id) }
}

public struct RespondToBattle: Sendable {
    private let repository: any BattleRepository
    public init(repository: any BattleRepository) { self.repository = repository }
    public func callAsFunction(battleID: String, accept: Bool) async throws -> Battle {
        try await repository.respond(battleID: battleID, accept: accept)
    }
}

public struct SubmitBattleEntry: Sendable {
    private let repository: any BattleRepository
    public init(repository: any BattleRepository) { self.repository = repository }
    public func callAsFunction(battleID: String, title: String, media: MediaUpload) async throws -> Battle {
        try await repository.submitEntry(battleID: battleID, title: title, media: media)
    }
}

/// Version D des battles : l'onglet, jouer, défier, la revanche, la saison et le thème de demain.
public struct ManageDuels: Sendable {
    private let repository: any BattleRepository
    public init(repository: any BattleRepository) { self.repository = repository }

    public func home(domain: ArtDomain) async throws -> DuelsHome { try await repository.home(domain: domain) }
    public func play(domain: ArtDomain) async throws -> Battle { try await repository.play(domain: domain) }
    /// - Parameter theme: le thème choisi par qui défie ; vide, le thème du jour du salon.
    public func duel(domain: ArtDomain, handle: String, theme: String = "") async throws -> Battle {
        try await repository.duel(domain: domain, handle: handle, theme: theme)
    }
    public func rematch(battleID: String) async throws -> Battle { try await repository.rematch(battleID: battleID) }
    public func withdraw(battleID: String) async throws -> Battle { try await repository.withdraw(battleID: battleID) }
    public func season(domain: ArtDomain) async throws -> DuelSeason { try await repository.season(domain: domain) }
    public func themes(domain: ArtDomain) async throws -> DuelThemes { try await repository.themes(domain: domain) }
    public func voteTheme(domain: ArtDomain, key: String) async throws -> DuelThemes {
        try await repository.voteTheme(domain: domain, key: key)
    }
    public func proposeTheme(domain: ArtDomain, theme: String) async throws -> DuelThemes {
        try await repository.proposeTheme(domain: domain, theme: theme)
    }
    /// L'arène : les duels au vote d'un salon (`nil` : tous).
    public func arena(domain: ArtDomain?) async throws -> [Battle] { try await repository.arena(domain: domain) }
    public func judged() async throws -> DuelJudgments { try await repository.judged() }
}

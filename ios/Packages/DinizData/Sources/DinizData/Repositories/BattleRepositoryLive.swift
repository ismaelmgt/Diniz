import Foundation
import DinizDomain
import DinizNetwork

public struct BattleRepositoryLive: BattleRepository {
    private let client: Client
    private let baseURL: URL

    public init(client: Client, baseURL: URL) {
        self.client = client
        self.baseURL = baseURL
    }

    public func battles(scope: BattleScope, domain: ArtDomain?, limit: Int?) async throws -> [Battle] {
        try await mapUnavailable {
            let schemaScope = Components.Schemas.BattleScope(rawValue: scope.rawValue) ?? .active
            switch try await client.listBattles(
                query: .init(
                    scope: schemaScope,
                    domain: domain.flatMap { Components.Schemas.ArtDomain(rawValue: $0.rawValue) },
                    limit: limit
                )
            ) {
            case .ok(let response): return try response.body.json.map(map)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func battleCount(scope: BattleScope, domain: ArtDomain?) async throws -> Int {
        try await mapUnavailable {
            let schemaScope = Components.Schemas.BattleScope(rawValue: scope.rawValue) ?? .active
            switch try await client.countBattles(
                query: .init(scope: schemaScope, domain: domain.flatMap { Components.Schemas.ArtDomain(rawValue: $0.rawValue) })
            ) {
            case .ok(let response): return try response.body.json.count
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func battle(id: String) async throws -> Battle {
        try await mapUnavailable {
            switch try await client.getBattle(path: .init(battleId: id)) {
            case .ok(let response): return map(try response.body.json)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func respond(battleID: String, accept: Bool) async throws -> Battle {
        try await mapUnavailable {
            switch try await client.respondToBattle(path: .init(battleId: battleID), body: .json(.init(accept: accept))) {
            case .ok(let response): return map(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .conflict(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func submitEntry(battleID: String, title: String, media: MediaUpload) async throws -> Battle {
        try await mapUnavailable {
            let mediaID = try await uploadMedia(media, with: client)
            let output = try await client.submitBattleEntry(
                path: .init(battleId: battleID), body: .json(.init(mediaId: mediaID, title: title))
            )
            switch output {
            case .ok(let response): return map(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .conflict(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    // MARK: - Version D

    public func home(domain: ArtDomain) async throws -> DuelsHome {
        try await mapUnavailable {
            switch try await client.battlesHome(query: .init(domain: schema(domain))) {
            case .ok(let response):
                let h = try response.body.json
                return DuelsHome(
                    theme: theme(h.theme),
                    featured: h.featured?.first.map(map),
                    mine: h.mine.map(map),
                    toVote: h.toVote,
                    season: h.season?.first.map(row),
                    seasonName: h.seasonName
                )
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func play(domain: ArtDomain) async throws -> Battle {
        try await mapUnavailable {
            switch try await client.playDuel(body: .json(.init(domain: schema(domain)))) {
            case .ok(let response): return map(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func duel(domain: ArtDomain, handle: String, theme: String) async throws -> Battle {
        try await mapUnavailable {
            switch try await client.challengeDuel(body: .json(.init(domain: schema(domain), opponent: handle, theme: theme))) {
            case .created(let response): return map(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func rematch(battleID: String) async throws -> Battle {
        try await mapUnavailable {
            switch try await client.rematchDuel(path: .init(battleId: battleID)) {
            case .created(let response): return map(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func withdraw(battleID: String) async throws -> Battle {
        try await mapUnavailable {
            switch try await client.withdrawFromDuel(path: .init(battleId: battleID)) {
            case .ok(let response): return map(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .conflict(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func season(domain: ArtDomain) async throws -> DuelSeason {
        try await mapUnavailable {
            switch try await client.battleSeason(query: .init(domain: schema(domain))) {
            case .ok(let response):
                let s = try response.body.json
                return DuelSeason(
                    domain: ArtDomain(rawValue: s.domain.rawValue) ?? domain,
                    name: s.name,
                    endsAt: s.endsAt,
                    finalists: s.finalists,
                    ranking: s.ranking.map(row),
                    me: s.me?.first.map(row),
                    flair: s.flair ?? 0,
                    final: (s.final ?? []).map(map)
                )
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func themes(domain: ArtDomain) async throws -> DuelThemes {
        try await mapUnavailable {
            switch try await client.battleThemes(query: .init(domain: schema(domain))) {
            case .ok(let response): return themes(try response.body.json)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func voteTheme(domain: ArtDomain, key: String) async throws -> DuelThemes {
        try await mapUnavailable {
            switch try await client.voteBattleTheme(body: .json(.init(domain: schema(domain), theme: key))) {
            case .ok(let response): return themes(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func proposeTheme(domain: ArtDomain, theme: String) async throws -> DuelThemes {
        try await mapUnavailable {
            switch try await client.proposeBattleTheme(body: .json(.init(domain: schema(domain), theme: theme))) {
            case .ok(let response): return themes(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    // MARK: - Correspondances

    /// L'arène par pages : redemander au bout donne la suite (ce que j'ai jugé passe après ce que je n'ai pas jugé).
    private static let arenaPage = 10

    public func arena(domain: ArtDomain?) async throws -> [Battle] {
        try await mapUnavailable {
            switch try await client.battleArena(query: .init(domain: domain.map(schema), limit: Self.arenaPage)) {
            case .ok(let response): return try response.body.json.map(map)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func judged() async throws -> DuelJudgments {
        try await mapUnavailable {
            switch try await client.battlesJudged() {
            case .ok(let response):
                let j = try response.body.json
                return DuelJudgments(
                    right: j.right, streak: j.streak ?? 0, total: j.total, results: j.results.map(map), ongoing: j.ongoing.map(map)
                )
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    private func schema(_ domain: ArtDomain) -> Components.Schemas.ArtDomain {
        Components.Schemas.ArtDomain(rawValue: domain.rawValue) ?? .cinema
    }

    private func person(_ p: Components.Schemas.PersonOut) -> BattlePerson {
        BattlePerson(name: p.displayName, handle: p.handle, avatarURL: mediaURL(p.avatarUrl, baseURL: baseURL))
    }

    private func row(_ r: Components.Schemas.SeasonRowOut) -> SeasonRow {
        SeasonRow(rank: r.rank, person: person(r.person), wins: r.wins, losses: r.losses)
    }

    private func theme(_ t: Components.Schemas.ThemeOut) -> DuelTheme {
        DuelTheme(
            domain: ArtDomain(rawValue: t.domain.rawValue) ?? .cinema, theme: t.theme, isFree: t.free ?? false, endsAt: t.endsAt
        )
    }

    private func themes(_ t: Components.Schemas.ThemesOut) -> DuelThemes {
        DuelThemes(
            today: theme(t.today), candidates: t.candidates, keys: t.keys, myVote: t.myVote ?? "", myProposal: t.myProposal ?? ""
        )
    }

    private func map(_ b: Components.Schemas.BattleOut) -> Battle {
        Battle(
            id: b.id,
            domain: ArtDomain(rawValue: b.domain.rawValue) ?? .cinema,
            theme: b.theme,
            status: BattleStatus(rawValue: b.status) ?? .pending,
            endsAt: b.endsAt,
            challengerName: b.challenger.displayName,
            participantsCount: b.participantsCount,
            entriesCount: b.entriesCount,
            myRole: BattleRole(rawValue: b.myRole) ?? .none,
            myEntrySent: b.myEntrySent,
            entries: b.entries.map { e in
                let tag = BattleTag(battleID: b.id, theme: b.theme, entriesCount: b.entriesCount, endsAt: b.endsAt)
                return BattleEntry(
                    work: Work(e.content, creator: e.author.displayName, handle: e.author.handle, aura: e.aura, baseURL: baseURL, battle: tag),
                    position: e.position,
                    revealed: e.revealed,
                    authorName: e.author.displayName,
                    sharePercent: e.sharePercent,
                    rank: e.rank,
                    stake: e.stake,
                    points: e.points ?? 0,
                    mine: e.mine ?? false,
                    livePercent: e.livePercent ?? 0
                )
            },
            kind: b.kind ?? "",
            phase: b.phase.flatMap { DuelPhase(rawValue: $0) },
            voteStartsAt: b.voteStartsAt,
            round: b.round ?? 0,
            score: b.score ?? [],
            opponent: b.opponent?.first.map(person),
            rematch: b.rematch.flatMap { DuelRematch(rawValue: $0) },
            myFlair: b.myFlair ?? false,
            featured: b.featured ?? false,
            withdrawnBy: b.withdrawnBy ?? ""
        )
    }
}

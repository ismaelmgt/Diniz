import Foundation
import DinizDomain
import DinizNetwork
import OpenAPIRuntime

public struct StatsRepositoryLive: StatsRepository {
    private let client: Client
    private let baseURL: URL

    public init(client: Client, baseURL: URL) {
        self.client = client
        self.baseURL = baseURL
    }

    public func overview(period: StatsPeriod) async throws -> MyStats {
        try await mapUnavailable {
            switch try await client.getMyStats(query: .init(period: Self.period(period))) {
            case .ok(let response):
                let s = try response.body.json
                return MyStats(
                    followersCount: s.followersCount, auraReceived: s.auraReceived, auraNegative: s.auraNegative,
                    trendPercent: s.hasTrend ? s.trendPct : nil, donorsCount: s.donorsCount, views: s.views,
                    completionRate: s.completionRate, auraGiven: s.auraGiven, creatorsSupported: s.creatorsSupported
                )
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func donors(period: StatsPeriod) async throws -> [Donor] {
        try await mapUnavailable {
            switch try await client.listMyDonors(query: .init(period: Self.period(period))) {
            case .ok(let response):
                return try response.body.json.map {
                    Donor(
                        handle: $0.giver.handle, displayName: $0.giver.displayName, aura: $0.aura,
                        giftsCount: $0.giftsCount, isClose: $0.isClose, lastGivenAt: $0.lastGivenAt,
                        avatarURL: mediaURL($0.giver.avatarUrl, baseURL: baseURL)
                    )
                }
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func works(period: StatsPeriod) async throws -> [WorkStats] {
        try await mapUnavailable {
            switch try await client.listMyWorkStats(query: .init(period: Self.period(period))) {
            case .ok(let response): return try response.body.json.map(workStats)
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func work(id: String, period: StatsPeriod) async throws -> WorkStats {
        try await mapUnavailable {
            switch try await client.getMyWorkStats(path: .init(contentId: id), query: .init(period: Self.period(period))) {
            case .ok(let response): return workStats(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func exportCSV(period: StatsPeriod) async throws -> URL {
        try await mapUnavailable {
            switch try await client.exportMyStats(query: .init(period: Self.period(period))) {
            case .ok(let response):
                let data = try await Data(collecting: try response.body.csv, upTo: 20 * 1024 * 1024)
                let url = FileManager.default.temporaryDirectory.appendingPathComponent("diniz-statistiques.csv")
                try data.write(to: url, options: .atomic)
                return url
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    private func workStats(_ w: Components.Schemas.WorkStatsOut) -> WorkStats {
        let media = w.content.media
        return WorkStats(
            id: w.content.id,
            title: w.content.title,
            domain: ArtDomain(rawValue: w.content.domain),
            media: WorkMedia(
                kind: media.kind == .video ? .video : .image,
                url: URL(string: media.url, relativeTo: baseURL)?.absoluteURL ?? baseURL,
                dominantColorHex: media.dominantColor
            ),
            publishedAt: w.content.createdAt,
            auraPositive: w.auraPositive,
            auraNegative: w.auraNegative,
            trendTodayPercent: w.hasTrend ? w.trendTodayPct : nil,
            donorsCount: w.donorsCount,
            views: w.views,
            completionRate: w.completionRate,
            fromFeed: w.sources.feed,
            fromSalon: w.sources.salon,
            fromProfile: w.sources.profile
        )
    }

    private static func period(_ period: StatsPeriod) -> Components.Schemas.Period? {
        Components.Schemas.Period(rawValue: period.rawValue)
    }
}

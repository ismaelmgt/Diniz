import Foundation
import DinizDomain
import DinizNetwork

public struct FeedRepositoryLive: FeedRepository {
    private let client: Client
    private let baseURL: URL

    public init(client: Client, baseURL: URL) {
        self.client = client
        self.baseURL = baseURL
    }

    public func recentWorks(limit: Int) async throws -> [Work] {
        try await mapUnavailable {
            switch try await client.getRecentFeed(query: .init(limit: limit)) {
            case .ok(let response): return try response.body.json.map { Work($0, baseURL: baseURL) }
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func forYouWorks(limit: Int) async throws -> [Work] {
        try await mapUnavailable {
            switch try await client.getForYouFeed(query: .init(limit: limit)) {
            case .ok(let response): return try response.body.json.map { Work($0, baseURL: baseURL) }
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func followingWorks(limit: Int) async throws -> [Work] {
        try await mapUnavailable {
            switch try await client.getFollowingFeed(query: .init(limit: limit)) {
            case .ok(let response): return try response.body.json.map { Work($0, baseURL: baseURL) }
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func hide(workID: String) async throws {
        try await mapUnavailable {
            switch try await client.hideFromFeed(path: .init(contentId: workID)) {
            case .noContent: return
            case .unauthorized: throw DinizFailure.notSignedIn
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func unhide(workID: String) async throws {
        try await mapUnavailable {
            switch try await client.unhideFromFeed(path: .init(contentId: workID)) {
            case .noContent: return
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }
}

extension FeedRepositoryLive: RelayRepository {
    public func relayedIDs() async throws -> [String] {
        try await mapUnavailable {
            switch try await client.listMyRelays() {
            case .ok(let response): return try response.body.json
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func relay(workID: String) async throws {
        try await mapUnavailable {
            switch try await client.relayWork(path: .init(contentId: workID)) {
            case .noContent: return
            case .unauthorized: throw DinizFailure.notSignedIn
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .tooManyRequests: throw DinizFailure.rejected(String(localized: "Doucement : réessaie dans quelques minutes."))
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func unrelay(workID: String) async throws {
        try await mapUnavailable {
            switch try await client.unrelayWork(path: .init(contentId: workID)) {
            case .noContent: return
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }
}

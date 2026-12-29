import Foundation
import DinizDomain
import DinizNetwork

public struct FollowRepositoryLive: FollowRepository {
    private let client: Client
    private let baseURL: URL

    public init(client: Client, baseURL: URL) {
        self.client = client
        self.baseURL = baseURL
    }

    public func follow(handle: String) async throws -> FollowStatus {
        try await mapUnavailable {
            switch try await client.followCreator(path: .init(handle: handle)) {
            case .ok(let response): return Self.status(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .tooManyRequests(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func unfollow(handle: String) async throws -> FollowStatus {
        try await mapUnavailable {
            switch try await client.unfollowCreator(path: .init(handle: handle)) {
            case .ok(let response): return Self.status(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func followRequests() async throws -> [FollowRequest] {
        try await mapUnavailable {
            switch try await client.listFollowRequests() {
            case .ok(let response):
                return try response.body.json.map {
                    FollowRequest(
                        handle: $0.requester.handle, displayName: $0.requester.displayName, requestedAt: $0.requestedAt,
                        avatarURL: mediaURL($0.requester.avatarUrl, baseURL: baseURL)
                    )
                }
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func answerRequest(handle: String, accept: Bool) async throws {
        try await mapUnavailable {
            if accept {
                switch try await client.acceptFollowRequest(path: .init(handle: handle)) {
                case .noContent: return
                case .unauthorized: throw DinizFailure.notSignedIn
                case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
                default: throw DinizFailure.unavailable
                }
            }
            switch try await client.declineFollowRequest(path: .init(handle: handle)) {
            case .noContent: return
            case .unauthorized: throw DinizFailure.notSignedIn
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func setPrivate(_ isPrivate: Bool) async throws {
        try await mapUnavailable {
            switch try await client.setPrivacy(body: .json(.init(isPrivate: isPrivate))) {
            case .noContent: return
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func block(handle: String) async throws {
        try await mapUnavailable {
            switch try await client.blockCreator(path: .init(handle: handle)) {
            case .noContent: return
            case .unauthorized: throw DinizFailure.notSignedIn
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func unblock(handle: String) async throws {
        try await mapUnavailable {
            switch try await client.unblockCreator(path: .init(handle: handle)) {
            case .noContent: return
            case .unauthorized: throw DinizFailure.notSignedIn
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func mute(handle: String) async throws {
        try await mapUnavailable {
            switch try await client.muteCreator(path: .init(handle: handle)) {
            case .noContent: return
            case .unauthorized: throw DinizFailure.notSignedIn
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func unmute(handle: String) async throws {
        try await mapUnavailable {
            switch try await client.unmuteCreator(path: .init(handle: handle)) {
            case .noContent: return
            case .unauthorized: throw DinizFailure.notSignedIn
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func blocked() async throws -> [BlockedAccount] {
        try await mapUnavailable {
            switch try await client.listBlocked() {
            case .ok(let response):
                return try response.body.json.map {
                    BlockedAccount(handle: $0.account.handle, displayName: $0.account.displayName, blockedAt: $0.blockedAt)
                }
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func muted() async throws -> [MutedAccount] {
        try await mapUnavailable {
            switch try await client.listMuted() {
            case .ok(let response):
                return try response.body.json.map {
                    MutedAccount(handle: $0.account.handle, displayName: $0.account.displayName, mutedAt: $0.mutedAt)
                }
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func following() async throws -> [FollowedAccount] {
        try await mapUnavailable {
            switch try await client.listFollowing() {
            case .ok(let response):
                return try response.body.json.map {
                    FollowedAccount(
                        handle: $0.account.handle, displayName: $0.account.displayName,
                        avatarURL: mediaURL($0.account.avatarUrl, baseURL: baseURL), since: $0.since
                    )
                }
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func followers() async throws -> [Follower] {
        try await mapUnavailable {
            switch try await client.listFollowers() {
            case .ok(let response):
                return try response.body.json.map {
                    Follower(
                        handle: $0.account.handle, displayName: $0.account.displayName,
                        avatarURL: mediaURL($0.account.avatarUrl, baseURL: baseURL), since: $0.since
                    )
                }
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func removeFollower(handle: String) async throws {
        try await mapUnavailable {
            switch try await client.removeFollower(path: .init(handle: handle)) {
            case .noContent: return
            case .unauthorized: throw DinizFailure.notSignedIn
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    private static func status(_ out: Components.Schemas.FollowOut) -> FollowStatus {
        out.following ? .following : (out.requested ? .requested : .none)
    }
}

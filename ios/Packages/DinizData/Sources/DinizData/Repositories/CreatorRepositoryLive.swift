import Foundation
import DinizDomain
import DinizNetwork

public struct CreatorRepositoryLive: CreatorRepository {
    private let client: Client
    private let baseURL: URL

    public init(client: Client, baseURL: URL) {
        self.client = client
        self.baseURL = baseURL
    }

    public func profile(handle: String) async throws -> CreatorProfile {
        try await mapUnavailable {
            switch try await client.getCreatorProfile(path: .init(handle: handle)) {
            case .ok(let response):
                let p = try response.body.json
                var profile = CreatorProfile(
                    handle: p.creator.handle,
                    displayName: p.creator.displayName,
                    isFollowing: p.isFollowing,
                    isMe: p.isMe,
                    isPrivate: p.isPrivate,
                    isLocked: p.isLocked,
                    isRequested: p.isRequested,
                    isBlocked: p.isBlocked,
                    auras: p.auras.map(DomainAura.init),
                    works: p.works.map { Work($0, baseURL: baseURL) },
                    palmares: p.palmares.map {
                        PalmaresItem(
                            kind: $0.kind == .battle ? .battle : .call,
                            eventID: $0.eventId,
                            theme: $0.theme,
                            domain: ArtDomain(rawValue: $0.domain.rawValue) ?? .cinema,
                            rank: $0.rank,
                            entriesCount: $0.entriesCount,
                            endedAt: $0.endedAt
                        )
                    }
                )
                profile.avatarURL = mediaURL(p.creator.avatarUrl, baseURL: baseURL)
                profile.bio = p.bio ?? ""
                profile.pronouns = p.pronouns ?? ""
                profile.links = p.links ?? []
                profile.pinned = p.pinned ?? []
                profile.pinnedThreads = p.pinnedThreads ?? []
                return profile
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func search(query: String) async throws -> [Person] {
        try await mapUnavailable {
            switch try await client.searchCreators(query: .init(q: query)) {
            case .ok(let response):
                return try response.body.json.map {
                    Person(handle: $0.handle, displayName: $0.displayName, avatarURL: mediaURL($0.avatarUrl ?? "", baseURL: baseURL))
                }
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }
}

/// Abonnements. Suivre un créateur fait de l'abonné un « proche » (son vote de battle pèse ×0,1, côté serveur).
public struct FollowCreator: Sendable {
    private let repository: any FollowRepository
    public init(repository: any FollowRepository) { self.repository = repository }
    public func callAsFunction(handle: String) async throws -> FollowStatus { try await repository.follow(handle: handle) }
}

public struct UnfollowCreator: Sendable {
    private let repository: any FollowRepository
    public init(repository: any FollowRepository) { self.repository = repository }
    public func callAsFunction(handle: String) async throws -> FollowStatus { try await repository.unfollow(handle: handle) }
}

public struct LoadFollowRequests: Sendable {
    private let repository: any FollowRepository
    public init(repository: any FollowRepository) { self.repository = repository }
    public func callAsFunction() async throws -> [FollowRequest] { try await repository.followRequests() }
}

public struct AnswerFollowRequest: Sendable {
    private let repository: any FollowRepository
    public init(repository: any FollowRepository) { self.repository = repository }
    public func callAsFunction(handle: String, accept: Bool) async throws {
        try await repository.answerRequest(handle: handle, accept: accept)
    }
}

public struct SetProfilePrivacy: Sendable {
    private let repository: any FollowRepository
    public init(repository: any FollowRepository) { self.repository = repository }
    public func callAsFunction(isPrivate: Bool) async throws { try await repository.setPrivate(isPrivate) }
}


public struct BlockCreator: Sendable {
    private let repository: any FollowRepository
    public init(repository: any FollowRepository) { self.repository = repository }
    public func callAsFunction(handle: String) async throws { try await repository.block(handle: handle) }
    public func unblock(handle: String) async throws { try await repository.unblock(handle: handle) }
}

public struct LoadBlocked: Sendable {
    private let repository: any FollowRepository
    public init(repository: any FollowRepository) { self.repository = repository }
    public func callAsFunction() async throws -> [BlockedAccount] { try await repository.blocked() }
}

/// Masquer un artiste de mes fils, ou le revoir.
public struct MuteCreator: Sendable {
    private let repository: any FollowRepository
    public init(repository: any FollowRepository) { self.repository = repository }
    public func callAsFunction(handle: String) async throws { try await repository.mute(handle: handle) }
    public func unmute(handle: String) async throws { try await repository.unmute(handle: handle) }
    /// Les artistes que j'ai masqués, le plus récent d'abord.
    public func muted() async throws -> [MutedAccount] { try await repository.muted() }
}

/// Les artistes que je suis (mon profil) : les lister, se désabonner, se raviser.
public struct ManageFollowing: Sendable {
    private let repository: any FollowRepository
    public init(repository: any FollowRepository) { self.repository = repository }
    public func callAsFunction() async throws -> [FollowedAccount] { try await repository.following() }
    public func follow(handle: String) async throws -> FollowStatus { try await repository.follow(handle: handle) }
    public func unfollow(handle: String) async throws -> FollowStatus { try await repository.unfollow(handle: handle) }
}

/// Mes abonnés (mon profil) : les lister, en retirer un quand je veux.
public struct ManageFollowers: Sendable {
    private let repository: any FollowRepository
    public init(repository: any FollowRepository) { self.repository = repository }
    public func callAsFunction() async throws -> [Follower] { try await repository.followers() }
    public func remove(handle: String) async throws { try await repository.removeFollower(handle: handle) }
}

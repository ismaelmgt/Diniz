import Foundation

/// Où j'en suis avec un créateur : rien, demande en attente (profil privé) ou abonné.
public enum FollowStatus: Equatable, Sendable {
    case none, requested, following
}

/// Une demande d'abonnement reçue sur mon profil privé.
public struct FollowRequest: Identifiable, Equatable, Sendable {
    public let handle: String
    public let displayName: String
    public let requestedAt: Date
    /// Photo de profil ; `nil` : les initiales.
    public let avatarURL: URL?
    public var id: String { handle }

    public init(handle: String, displayName: String, requestedAt: Date, avatarURL: URL? = nil) {
        self.handle = handle
        self.displayName = displayName
        self.requestedAt = requestedAt
        self.avatarURL = avatarURL
    }
}

/// Un compte que j'ai bloqué.
public struct BlockedAccount: Identifiable, Equatable, Sendable {
    public let handle: String
    public let displayName: String
    public let blockedAt: Date
    public var id: String { handle }

    public init(handle: String, displayName: String, blockedAt: Date) {
        self.handle = handle
        self.displayName = displayName
        self.blockedAt = blockedAt
    }
}

/// Un artiste que j'ai masqué de mes fils (Paramètres → Artistes masqués).
/// Un artiste que je suis (mon profil, visible par moi seul).
public struct FollowedAccount: Identifiable, Equatable, Sendable {
    public let handle: String
    public let displayName: String
    /// Photo de profil ; `nil` : les initiales.
    public let avatarURL: URL?
    public let since: Date
    /// Désabonné depuis la liste : il y reste le temps de se raviser.
    public var isFollowing = true
    /// Réabonné à un profil privé : la demande attend.
    public var isRequested = false
    public var id: String { handle }

    public init(handle: String, displayName: String, avatarURL: URL?, since: Date) {
        self.handle = handle
        self.displayName = displayName
        self.avatarURL = avatarURL
        self.since = since
    }
}

/// Un compte abonné à moi (mon profil, visible par moi seul).
public struct Follower: Identifiable, Equatable, Sendable {
    public let handle: String
    public let displayName: String
    /// Photo de profil ; `nil` : les initiales.
    public let avatarURL: URL?
    public let since: Date
    public var id: String { handle }

    public init(handle: String, displayName: String, avatarURL: URL?, since: Date) {
        self.handle = handle
        self.displayName = displayName
        self.avatarURL = avatarURL
        self.since = since
    }
}

public struct MutedAccount: Identifiable, Equatable, Sendable {
    public let handle: String
    public let displayName: String
    public let mutedAt: Date
    public var id: String { handle }

    public init(handle: String, displayName: String, mutedAt: Date) {
        self.handle = handle
        self.displayName = displayName
        self.mutedAt = mutedAt
    }
}

public protocol FollowRepository: Sendable {
    /// S'abonner à un créateur ; sur un profil privé, c'est une demande.
    func follow(handle: String) async throws -> FollowStatus
    /// Se désabonner, ou retirer sa demande.
    func unfollow(handle: String) async throws -> FollowStatus
    func followRequests() async throws -> [FollowRequest]
    func answerRequest(handle: String, accept: Bool) async throws
    /// Repasser en public accepte les demandes en attente (côté serveur).
    func setPrivate(_ isPrivate: Bool) async throws
    /// Bloquer défait aussi les abonnements dans les deux sens.
    func block(handle: String) async throws
    func unblock(handle: String) async throws
    func blocked() async throws -> [BlockedAccount]
    /// Masquer un artiste de mes fils : ses œuvres n'y paraissent plus ; il n'en sait rien, son profil reste ouvert.
    func mute(handle: String) async throws
    func unmute(handle: String) async throws
    func muted() async throws -> [MutedAccount]
    /// Les artistes que je suis, le plus récent d'abord.
    func following() async throws -> [FollowedAccount]
    /// Mes abonnés, le plus récent d'abord.
    func followers() async throws -> [Follower]
    /// Retirer un abonné : il ne me suit plus et n'en est pas prévenu.
    func removeFollower(handle: String) async throws
}

import Foundation

/// Une ligne du palmarès : podium d'un appel à œuvres ou résultat de battle.
public struct PalmaresItem: Identifiable, Equatable, Sendable {
    public enum Kind: String, Sendable {
        case call, battle
    }

    public let kind: Kind
    public let eventID: String
    public let theme: String
    public let domain: ArtDomain
    public let rank: Int
    public let entriesCount: Int
    public let endedAt: Date
    public var id: String { "\(kind.rawValue):\(eventID)" }

    public init(kind: Kind, eventID: String, theme: String, domain: ArtDomain, rank: Int, entriesCount: Int, endedAt: Date) {
        self.kind = kind
        self.eventID = eventID
        self.theme = theme
        self.domain = domain
        self.rank = rank
        self.entriesCount = entriesCount
        self.endedAt = endedAt
    }
}

/// Profil public, vitrine d'un créateur : aura par salon, œuvres, palmarès.
public struct CreatorProfile: Equatable, Sendable {
    public var followStatus: FollowStatus { isFollowing ? .following : (isRequested ? .requested : .none) }

    public let handle: String
    public let displayName: String
    public var isFollowing: Bool
    public let isMe: Bool
    public let isPrivate: Bool
    /// Vitrine masquée : profil privé, et je n'en suis pas un abonné accepté.
    public var isLocked: Bool
    /// Ma demande d'abonnement attend la réponse du créateur.
    public var isRequested: Bool
    /// J'ai bloqué ce compte : vitrine masquée, « Débloquer » proposé.
    public var isBlocked: Bool
    public let auras: [DomainAura]
    public var works: [Work]
    public let palmares: [PalmaresItem]
    /// Photo de profil ; `nil` : les initiales.
    public var avatarURL: URL?
    public var bio = ""
    public var pronouns = ""
    public var links: [String] = []
    /// Œuvres épinglées (elles ouvrent l'atelier).
    public var pinned: [String] = []
    /// Fils épinglés en tête de l'onglet Infinite.
    public var pinnedThreads: [String] = []

    public init(
        handle: String, displayName: String, isFollowing: Bool = false, isMe: Bool = false,
        isPrivate: Bool = false, isLocked: Bool = false, isRequested: Bool = false, isBlocked: Bool = false,
        auras: [DomainAura], works: [Work], palmares: [PalmaresItem]
    ) {
        self.handle = handle
        self.displayName = displayName
        self.isFollowing = isFollowing
        self.isMe = isMe
        self.isPrivate = isPrivate
        self.isLocked = isLocked
        self.isRequested = isRequested
        self.isBlocked = isBlocked
        self.auras = auras
        self.works = works
        self.palmares = palmares
    }
}

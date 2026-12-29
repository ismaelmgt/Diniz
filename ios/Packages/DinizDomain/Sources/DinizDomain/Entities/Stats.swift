import Foundation

/// Période des statistiques.
public enum StatsPeriod: String, CaseIterable, Sendable {
    case week = "7d", month = "30d", all

    public var label: String {
        switch self {
        case .week: String(localized: "7 j")
        case .month: String(localized: "30 j")
        case .all: String(localized: "Tout")
        }
    }
}

/// Mes statistiques, visibles par moi seul. L'aura compte les points pondérés, comme sur les œuvres.
public struct MyStats: Equatable, Sendable {
    public let followersCount: Int
    public let auraReceived: Double
    public let auraNegative: Double
    /// `nil` pour « Tout » : pas de période précédente à comparer.
    public let trendPercent: Double?
    public let donorsCount: Int
    public let views: Int
    public let completionRate: Double
    public let auraGiven: Double
    public let creatorsSupported: Int

    public init(
        followersCount: Int, auraReceived: Double, auraNegative: Double, trendPercent: Double?, donorsCount: Int,
        views: Int, completionRate: Double, auraGiven: Double, creatorsSupported: Int
    ) {
        self.followersCount = followersCount
        self.auraReceived = auraReceived
        self.auraNegative = auraNegative
        self.trendPercent = trendPercent
        self.donorsCount = donorsCount
        self.views = views
        self.completionRate = completionRate
        self.auraGiven = auraGiven
        self.creatorsSupported = creatorsSupported
    }
}

/// Ce qu'une personne m'a donné sur la période (les dons sont publics).
public struct Donor: Identifiable, Equatable, Sendable {
    public let handle: String
    public let displayName: String
    public let aura: Double
    public let giftsCount: Int
    public let isClose: Bool
    public let lastGivenAt: Date
    /// Photo de profil ; `nil` : les initiales.
    public let avatarURL: URL?
    public var id: String { handle }

    public init(
        handle: String, displayName: String, aura: Double, giftsCount: Int, isClose: Bool, lastGivenAt: Date,
        avatarURL: URL? = nil
    ) {
        self.avatarURL = avatarURL
        self.handle = handle
        self.displayName = displayName
        self.aura = aura
        self.giftsCount = giftsCount
        self.isClose = isClose
        self.lastGivenAt = lastGivenAt
    }
}

/// Métriques d'une de mes œuvres, visibles par moi seul.
public struct WorkStats: Identifiable, Equatable, Sendable {
    public let id: String
    public let title: String
    public let domain: ArtDomain?
    public let media: WorkMedia
    public let publishedAt: Date
    public let auraPositive: Double
    public let auraNegative: Double
    /// `nil` s'il n'y avait aucune aura avant aujourd'hui.
    public let trendTodayPercent: Double?
    public let donorsCount: Int
    public let views: Int
    public let completionRate: Double
    /// Parts des vues venues du fil, des salons (battles et appels compris) et des profils, de 0 à 1.
    public let fromFeed: Double
    public let fromSalon: Double
    public let fromProfile: Double

    public init(
        id: String, title: String, domain: ArtDomain?, media: WorkMedia, publishedAt: Date, auraPositive: Double,
        auraNegative: Double, trendTodayPercent: Double?, donorsCount: Int, views: Int, completionRate: Double,
        fromFeed: Double, fromSalon: Double, fromProfile: Double
    ) {
        self.id = id
        self.title = title
        self.domain = domain
        self.media = media
        self.publishedAt = publishedAt
        self.auraPositive = auraPositive
        self.auraNegative = auraNegative
        self.trendTodayPercent = trendTodayPercent
        self.donorsCount = donorsCount
        self.views = views
        self.completionRate = completionRate
        self.fromFeed = fromFeed
        self.fromSalon = fromSalon
        self.fromProfile = fromProfile
    }
}

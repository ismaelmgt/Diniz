import Foundation

/// Où une œuvre a été vue (journal des visionnages, futur entraînement de la recommandation).
public enum ViewSurface: String, Sendable {
    case feedRecent = "feed_recent"
    case feedForYou = "feed_for_you"
    case feedFollowing = "feed_following"
    case salonLibrary = "salon_library"
    case battle
    case call
    case profile
}

/// Une œuvre affichée : surface, rang, temps passé, part regardée.
public struct WorkView: Equatable, Sendable {
    public let workID: String
    public let surface: ViewSurface
    public let position: Int
    public let dwellMilliseconds: Int
    public let watchedRatio: Double
    public let seenAt: Date

    public init(workID: String, surface: ViewSurface, position: Int, dwellMilliseconds: Int, watchedRatio: Double, seenAt: Date) {
        self.workID = workID
        self.surface = surface
        self.position = position
        self.dwellMilliseconds = dwellMilliseconds
        self.watchedRatio = watchedRatio
        self.seenAt = seenAt
    }
}

/// Mesure le temps passé sur l'œuvre à l'écran. À chaque changement d'œuvre, rend le visionnage terminé.
public struct WorkViewTracker: Sendable {
    private let surface: ViewSurface
    private var current: (id: String, position: Int, since: Date)?

    public init(surface: ViewSurface) {
        self.surface = surface
    }

    /// - Parameters:
    ///   - id: œuvre maintenant à l'écran (`nil` quand on quitte la liste).
    ///   - watched: part regardée de l'œuvre qui s'en va.
    public mutating func show(_ id: String?, position: Int, at now: Date = .now, watched: (String) -> Double) -> WorkView? {
        guard id != current?.id else { return nil }
        let finished = current.map {
            WorkView(
                workID: $0.id,
                surface: surface,
                position: $0.position,
                dwellMilliseconds: max(0, Int(now.timeIntervalSince($0.since) * 1000)),
                watchedRatio: min(max(watched($0.id), 0), 1),
                seenAt: $0.since
            )
        }
        current = id.map { ($0, position, now) }
        return finished
    }
}

import DinizDomain

public struct CreatorProfileState: Equatable, Sendable {
    public var profile: CreatorProfile?
    public var loadState: LoadState = .idle
    /// Le serveur ne connaît pas ce compte pour moi (supprimé, ou il m'a bloqué) : réessayer n'y changerait rien.
    public var isGone = false
    /// Œuvre ouverte en plein écran depuis la grille.
    public var viewerWorkID: String?
    public var watched: [String: Double] = [:]

    public init() {}
}

public enum CreatorProfileIntent: Sendable {
    case load
    case view(workID: String)
    case shown(workID: String?)
    case closeViewer
    case progress(workID: String, ratio: Double)
    case toggleFollow
    case block
    case unblock
}

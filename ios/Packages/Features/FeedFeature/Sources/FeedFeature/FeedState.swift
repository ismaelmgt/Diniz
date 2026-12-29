import DinizDomain

public struct FeedState: Equatable, Sendable {
    /// « Pour toi » par défaut : les œuvres auxquelles je donnerais de l'aura.
    public var mode: FeedMode = .pourToi
    public var works: [Work] = []
    public var loadState: LoadState = .idle
    /// Œuvre affichée à l'écran, et part vue de chaque œuvre (0 à 1), envoyée avec le don.
    public var currentWorkID: String?
    public var watched: [String: Double] = [:]
    /// Mon identifiant : masque le bouton « Suivre » sur mes propres œuvres.
    public var myHandle: String?

    public init() {}
}

public enum FeedIntent: Sendable {
    case selectMode(FeedMode)
    case load
    /// En haut du fil, rechargé : au retour le lendemain, ou l'onglet Général touché à nouveau.
    case backToTop
    case show(workID: String?)
    /// L'onglet n'est plus à l'écran.
    case leave
    case progress(workID: String, ratio: Double)
    case toggleFollow(workID: String)
}

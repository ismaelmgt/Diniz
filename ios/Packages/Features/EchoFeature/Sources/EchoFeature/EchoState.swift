import Foundation
import DinizDomain

public struct EchoState: Equatable, Sendable {
    /// Les œuvres qui ont reçu des réponses, celle qui en a reçu une le plus récemment d'abord.
    public var mothers: [EchoWork] = []
    /// La galerie : une pile par mère, dans le même ordre.
    public var gallery: [EchoGalleryItem] = []
    /// Le fil choisi en tête, comme dans Général.
    public var mode: FeedMode = .pourToi
    /// La mère affichée en plein écran (elle suit le défilement) ; `nil` : la galerie.
    public var currentID: String?
    /// La pile touchée : le plein écran s'ouvre sur elle, quoi que dise le défilement à son apparition.
    public var openedID: String?
    public var isOpen = false
    public var loadState: LoadState = .idle
    /// Mon identifiant : mes fils passent après ceux des autres dans « Pour toi ».
    public var myHandle: String?

    public init() {}

    /// Les piles du fil choisi :
    /// - Pour toi : les fils des artistes que je suis d'abord, puis ceux des autres, les miens en dernier ;
    /// - Abonnements : les fils des artistes que je suis ;
    /// - Récent : tous les fils, le dernier continué d'abord.
    /// Chaque groupe garde l'ordre de la galerie, le plus récemment continué d'abord.
    public var visible: [EchoGalleryItem] {
        switch mode {
        case .pourToi:
            let mine = gallery.filter { $0.card.creatorHandle == myHandle }
            let others = gallery.filter { $0.card.creatorHandle != myHandle }
            return others.filter(\.following) + others.filter { !$0.following } + mine
        case .abonnements:
            return gallery.filter(\.following)
        case .recent:
            return gallery
        }
    }

    /// Les mères du plein écran : celles des piles affichées, dans leur ordre.
    public var visibleMothers: [EchoWork] {
        let byID = Dictionary(mothers.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
        return visible.compactMap { byID[$0.id] }
    }
}

public enum EchoIntent: Sendable {
    case load
    /// Change de fil en tête : Pour toi, Abonnements ou Récent.
    case selectMode(FeedMode)
    /// Ouvre une pile de la galerie : ses mères en plein écran, à partir de celle-ci.
    case open(workID: String)
    /// Revient à la galerie.
    case close
    case show(workID: String?)
}

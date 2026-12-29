import Foundation

/// Une publication tirée de l'archive Instagram, en attente : rien n'est publié sans le créateur.
public struct ImportItem: Identifiable, Equatable, Sendable {
    public let id: String
    public let media: WorkMedia
    public let caption: String
    /// Première ligne de la légende sans hashtags ; à défaut, la date d'origine.
    public let suggestedTitle: String
    public let takenAt: Date

    public init(id: String, media: WorkMedia, caption: String, suggestedTitle: String, takenAt: Date) {
        self.id = id
        self.media = media
        self.caption = caption
        self.suggestedTitle = suggestedTitle
        self.takenAt = takenAt
    }
}

/// Bilan de l'envoi d'une archive.
public struct ImportSummary: Equatable, Sendable {
    /// La plus grosse archive que le serveur accepte (20 Go, comme l'espace d'un compte).
    public static let maxArchiveBytes: Int64 = 20_000_000_000

    public let added: Int
    public let alreadyImported: Int
    public let unsupported: Int
    /// Pas encore importées : l'espace du compte ou celui des 24 h est atteint. Renvoyer l'archive plus tard les ajoute.
    public let postponed: Int
    /// Pourquoi, tel que le serveur le dit.
    public let postponedReason: String?
    public let items: [ImportItem]

    public init(
        added: Int, alreadyImported: Int, unsupported: Int, postponed: Int = 0, postponedReason: String? = nil,
        items: [ImportItem]
    ) {
        self.added = added
        self.alreadyImported = alreadyImported
        self.unsupported = unsupported
        self.postponed = postponed
        self.postponedReason = postponedReason
        self.items = items
    }
}

/// Ce que le créateur publie : une publication, son salon et son titre.
public struct ImportChoice: Equatable, Sendable {
    public let itemID: String
    /// `nil` : publication libre.
    public let domain: ArtDomain?
    public let title: String

    public init(itemID: String, domain: ArtDomain?, title: String) {
        self.itemID = itemID
        self.domain = domain
        self.title = title
    }
}

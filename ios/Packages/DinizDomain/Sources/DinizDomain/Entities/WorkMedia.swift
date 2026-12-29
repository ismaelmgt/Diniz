import Foundation

public enum MediaKind: String, Sendable {
    case image
    case video
}

/// Média d'une œuvre : son adresse et la couleur dominante extraite par le serveur (images).
public struct WorkMedia: Equatable, Sendable {
    public let kind: MediaKind
    public let url: URL
    /// « #RRGGBB », vide si inconnue (vidéos).
    public let dominantColorHex: String
    /// Dimensions en pixels, 0 si inconnues (vidéos) : une image paysage s'affiche entière, sans recadrage.
    public let width: Int
    public let height: Int
    /// Couverture d'une vidéo (l'instant choisi à la publication) ; `nil` : sa première image.
    public let posterURL: URL?
    /// Photo : les textes qui n'apparaissent qu'un temps, que l'app dessine par-dessus pendant qu'on la regarde.
    public let texts: [TextLayer]
    /// Versions plus légères, faites par le serveur après la publication (`nil` tant qu'elles ne sont pas prêtes) :
    /// économie (photo de 720 px, vidéo de 640 px de grand côté) et standard (photo de 1 080 px, vidéo de 854 px).
    public let ecoURL: URL?
    public let standardURL: URL?
    /// Vidéo : le flux adaptatif (HLS), dont le lecteur choisit le palier selon le débit.
    public let streamURL: URL?

    public var isLandscape: Bool { width > 0 && height > 0 && width > height }

    /// Verticale (4:5, 3:4, 9:16…) : elle remplit l'écran. Carrée ou paysage : elle s'affiche entière.
    public var fillsScreen: Bool { width > 0 && height > 0 && Double(height) / Double(width) >= 1.2 }

    public init(
        kind: MediaKind, url: URL, dominantColorHex: String, width: Int = 0, height: Int = 0, posterURL: URL? = nil,
        texts: [TextLayer] = [], ecoURL: URL? = nil, standardURL: URL? = nil, streamURL: URL? = nil
    ) {
        self.texts = texts
        self.ecoURL = ecoURL
        self.standardURL = standardURL
        self.streamURL = streamURL
        self.posterURL = posterURL
        self.kind = kind
        self.url = url
        self.dominantColorHex = dominantColorHex
        self.width = width
        self.height = height
    }
}

/// Fichier choisi dans la galerie, prêt à être envoyé.
public struct MediaUpload: Sendable {
    public let data: Data
    public let filename: String
    /// Son posé sur toute la publication (photos, carrousel), et non un média du carrousel.
    public let isSound: Bool
    /// Description de l'image pour les lecteurs d'écran (portée par le premier média de la publication).
    public var altText: String

    public init(data: Data, filename: String, isSound: Bool = false, altText: String = "") {
        self.data = data
        self.filename = filename
        self.isSound = isSound
        self.altText = altText
    }
}

import Foundation

/// La forme « Un texte » : un poème, une page, mis en forme. Il reste un vrai texte (lisible par tous, cherchable,
/// traduisible) ; le serveur n'en fait qu'une couverture pour les vignettes.
public struct TextPage: Equatable, Hashable, Sendable {
    public enum Layout: String, CaseIterable, Identifiable, Sendable {
        case page, titre, citation, manuscrit
        public var id: String { rawValue }
    }

    /// Les six papiers de DINIZ : ivoire, encre, nuit, bordeaux, olive, kraft.
    public static let papers: [UInt32] = [0xF2EEE6, 0x0A0A0B, 0x1E2A44, 0x6B2E2E, 0x2F3B2A, 0xE8D9C0]
    public static let bodyLimit = 3000
    public static let headingLimit = 120

    public var layout: Layout
    /// La couleur du papier, #RRGGBB.
    public var paper: UInt32
    public var heading: String
    public var body: String

    public init(layout: Layout = .page, paper: UInt32 = TextPage.papers[0], heading: String = "", body: String = "") {
        self.layout = layout
        self.paper = paper
        self.heading = heading
        self.body = body
    }

    public var isWritten: Bool {
        !heading.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            || !body.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    /// Un papier clair : l'encre est sombre ; sinon, elle est claire.
    public var isLightPaper: Bool {
        let r = Double((paper >> 16) & 0xFF), g = Double((paper >> 8) & 0xFF), b = Double(paper & 0xFF)
        return 0.299 * r + 0.587 * g + 0.114 * b > 150
    }

    public var paperHex: String { String(format: "#%06X", paper) }

    public static func paper(hex: String) -> UInt32 {
        UInt32(hex.trimmingCharacters(in: CharacterSet(charactersIn: "#")), radix: 16) ?? papers[0]
    }
}

/// Paramètres › Protection des œuvres : chaque publication inscrite dans KHIS Rights dès qu'elle paraît.
public struct WorkProtection: Equatable, Sendable {
    /// Le registre KHIS Rights est réglé sur le serveur.
    public let isAvailable: Bool
    public let isEnabled: Bool
    public let registered: Int
    public let pending: Int
    /// Mes œuvres déjà en ligne, jamais inscrites.
    public let unprotected: Int

    public init(isAvailable: Bool, isEnabled: Bool, registered: Int, pending: Int, unprotected: Int) {
        self.isAvailable = isAvailable
        self.isEnabled = isEnabled
        self.registered = registered
        self.pending = pending
        self.unprotected = unprotected
    }
}

/// Une de mes œuvres et sa protection : l'empreinte de chacun de ses fichiers, la date de l'inscription.
public struct ProtectedWork: Equatable, Identifiable, Sendable {
    public enum State: String, Sendable { case registered, pending, off }

    public let contentID: String
    public let title: String
    public let state: State
    public let registeredAt: Date?
    public let fingerprints: [String]
    public var id: String { contentID }

    public init(contentID: String, title: String, state: State, registeredAt: Date?, fingerprints: [String]) {
        self.contentID = contentID
        self.title = title
        self.state = state
        self.registeredAt = registeredAt
        self.fingerprints = fingerprints
    }
}

/// « Vérifier un fichier » : à qui il appartient, et depuis quand il est inscrit.
public struct FileCheck: Equatable, Sendable {
    public let sha256: String
    public let isRegistered: Bool
    public let registeredAt: Date?
    public let isMine: Bool
    /// L'œuvre, si elle est visible ; vide sinon.
    public let contentID: String
    public let title: String
    public let creatorHandle: String
    public let creatorName: String

    public init(
        sha256: String, isRegistered: Bool, registeredAt: Date?, isMine: Bool, contentID: String, title: String,
        creatorHandle: String, creatorName: String
    ) {
        self.sha256 = sha256
        self.isRegistered = isRegistered
        self.registeredAt = registeredAt
        self.isMine = isMine
        self.contentID = contentID
        self.title = title
        self.creatorHandle = creatorHandle
        self.creatorName = creatorName
    }
}

/// Les textes légaux de DINIZ, ouverts depuis Paramètres › DINIZ.
public enum LegalPage: String, CaseIterable, Identifiable, Sendable {
    case mentions, conditions, confidentialite, vente
    public var id: String { rawValue }

    public var title: String {
        switch self {
        case .mentions: String(localized: "Mentions légales")
        case .conditions: String(localized: "Conditions d'utilisation")
        case .confidentialite: String(localized: "Politique de confidentialité")
        case .vente: String(localized: "Conditions de vente")
        }
    }
}

/// Un texte légal : son titre et son texte en Markdown (titres, listes, gras).
public struct LegalText: Equatable, Sendable {
    public let page: LegalPage
    public let title: String
    public let markdown: String

    public init(page: LegalPage, title: String, markdown: String) {
        self.page = page
        self.title = title
        self.markdown = markdown
    }
}

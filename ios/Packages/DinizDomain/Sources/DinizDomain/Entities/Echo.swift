import Foundation

/// Une œuvre en vignette dans l'écho : dans le portefeuille, une pile ou les échos enregistrés.
public struct EchoCard: Identifiable, Equatable, Sendable {
    public let id: String
    public let media: WorkMedia
    /// Son art (salon) ; `nil` : non précisé.
    public let domain: ArtDomain?
    public let creatorHandle: String
    public let creatorName: String
    public let creatorAvatarURL: URL?

    public init(
        id: String, media: WorkMedia, domain: ArtDomain?, creatorHandle: String, creatorName: String, creatorAvatarURL: URL?
    ) {
        self.id = id
        self.media = media
        self.domain = domain
        self.creatorHandle = creatorHandle
        self.creatorName = creatorName
        self.creatorAvatarURL = creatorAvatarURL
    }
}

/// Une œuvre dans l'infini, en grand, avec son portefeuille : celle qu'elle continue (s'il y en a une), puis ses suites
/// — les chemins que l'artiste a ouverts depuis elle, comme des histoires alternatives.
public struct EchoWork: Identifiable, Equatable, Sendable {
    public var work: Work
    public let mother: EchoCard?
    /// Ses suites, la plus récente d'abord.
    public let replies: [EchoCard]
    public var isSaved: Bool
    /// Le fil d'Ariane : du départ jusqu'à elle (vide hors d'un fil).
    public let path: [EchoStep]
    /// À son auteur : pourquoi elle ne peut plus être continuée (plafond du fil : 10 suites, 50 de profondeur, 200
    /// œuvres) ; vide sinon.
    public let continueBlock: String
    public var id: String { work.id }

    public init(
        work: Work, mother: EchoCard?, replies: [EchoCard], isSaved: Bool, path: [EchoStep] = [], continueBlock: String = ""
    ) {
        self.continueBlock = continueBlock
        self.work = work
        self.mother = mother
        self.replies = replies
        self.isSaved = isSaved
        self.path = path
    }
}

/// Une étape du fil d'Ariane : une œuvre du fil et son nom (« Départ », « Suite 2 », « Suite 1 · B »).
public struct EchoStep: Identifiable, Equatable, Sendable {
    public let id: String
    public let label: String

    public init(id: String, label: String) {
        self.id = id
        self.label = label
    }
}

/// Le plan d'un fil : son départ, puis chaque chemin jusqu'au bout, dans l'ordre de lecture.
public struct EchoThread: Equatable, Sendable {
    public let rootID: String
    public let nodes: [EchoThreadNode]

    public init(rootID: String, nodes: [EchoThreadNode]) {
        self.rootID = rootID
        self.nodes = nodes
    }

    /// Le nombre de chemins : une variante de plus à chaque œuvre continuée plusieurs fois.
    public var paths: Int { max(1, nodes.filter { node in !nodes.contains { $0.parentID == node.id } }.count) }
    /// Le nombre de niveaux de suites.
    public var levels: Int { nodes.map(\.depth).max() ?? 0 }
}

/// Une œuvre dans le plan d'un fil.
public struct EchoThreadNode: Identifiable, Equatable, Sendable {
    public let card: EchoCard
    /// L'œuvre qu'elle continue ; vide pour le départ.
    public let parentID: String
    public let depth: Int
    public let label: String
    public var id: String { card.id }

    public init(card: EchoCard, parentID: String, depth: Int, label: String) {
        self.card = card
        self.parentID = parentID
        self.depth = depth
        self.label = label
    }
}

/// Une pile de l'infini (la galerie, ou les fils d'un profil) : l'œuvre de départ dessus, ses suites derrière.
public struct EchoGalleryItem: Identifiable, Equatable, Sendable {
    public let card: EchoCard
    /// La première ligne de son texte ; vide si elle n'en a pas.
    public let title: String
    /// Le nombre d'œuvres qui lui répondent, de près ou de loin.
    public let echoes: Int
    /// Le chemin des arts, de la mère à la réponse la plus récente de chaque niveau (`nil` : non précisé).
    public let arts: [ArtDomain?]
    /// Jusqu'à trois de ses réponses, sous la pile.
    public let under: [WorkMedia]
    public let aura: WorkAura
    /// Variantes : une de plus chaque fois qu'une œuvre du fil a été continuée plusieurs fois.
    public let branches: Int
    /// Le nombre de niveaux de suites.
    public let depth: Int
    /// La suite la plus récente ; `nil` sans suite.
    public let lastAt: Date?
    /// Je suis abonné à l'auteur du fil.
    public let following: Bool
    public var id: String { card.id }
    /// Le nombre de chemins de bout en bout.
    public var paths: Int { branches + 1 }

    public init(
        card: EchoCard, title: String, echoes: Int, arts: [ArtDomain?], under: [WorkMedia], aura: WorkAura,
        branches: Int = 0, depth: Int = 0, lastAt: Date? = nil, following: Bool = false
    ) {
        self.card = card
        self.title = title
        self.echoes = echoes
        self.arts = arts
        self.under = under
        self.aura = aura
        self.branches = branches
        self.depth = depth
        self.lastAt = lastAt
        self.following = following
    }
}

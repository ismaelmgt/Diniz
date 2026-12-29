import Foundation

/// La Genèse : les stories de DINIZ. Un artiste montre son œuvre en train de naître, fragment par fragment ; ceux qui
/// le suivent les voient 24 h en haut de Messages ; le jour où l'œuvre est publiée, la Genèse s'y attache pour toujours.

/// Une de mes Genèses : pour y ranger un fragment, et pour l'attacher à l'œuvre qui en est née.
public struct GenesisSummary: Identifiable, Equatable, Sendable {
    public let id: String
    public let title: String
    public let fragments: Int
    /// L'œuvre publiée à laquelle elle est attachée ; `nil` tant qu'elle est en cours.
    public let workID: String?
    public let lastFragmentAt: Date?

    public init(id: String, title: String, fragments: Int, workID: String?, lastFragmentAt: Date?) {
        self.id = id
        self.title = title
        self.fragments = fragments
        self.workID = workID
        self.lastFragmentAt = lastFragmentAt
    }

    public var isOpen: Bool { workID == nil }
}

/// Un fragment : une photo ou une courte vidéo, un mot, une date ; scellé sur KHIS Rights quand le registre a répondu.
public struct GenesisFragment: Identifiable, Equatable, Sendable {
    public let id: String
    public let genesisID: String
    public let genesisTitle: String
    public let media: WorkMedia
    public let note: String
    public let createdAt: Date
    /// Jour de la Genèse (1 : le jour du premier fragment).
    public let day: Int
    public let index: Int
    public let total: Int
    public let sealedAt: Date?
    public var seen: Bool
    /// Le morceau joué dessus ; `nil` : aucun.
    public let sound: StorySound?

    public init(
        id: String, genesisID: String, genesisTitle: String, media: WorkMedia, note: String, createdAt: Date, day: Int,
        index: Int, total: Int, sealedAt: Date?, seen: Bool, sound: StorySound? = nil
    ) {
        self.id = id
        self.genesisID = genesisID
        self.genesisTitle = genesisTitle
        self.media = media
        self.note = note
        self.createdAt = createdAt
        self.day = day
        self.index = index
        self.total = total
        self.sealedAt = sealedAt
        self.seen = seen
        self.sound = sound
    }
}

/// Une vignette de la rangée en haut de Messages : un artiste qui a posé des fragments ces dernières 24 h.
public struct GenesisRailEntry: Identifiable, Equatable, Sendable {
    public let creator: Person
    public let cover: WorkMedia
    public let fragments: Int
    public let unseen: Int
    public let isMe: Bool
    public let lastAt: Date?

    public init(creator: Person, cover: WorkMedia, fragments: Int, unseen: Int, isMe: Bool, lastAt: Date?) {
        self.creator = creator
        self.cover = cover
        self.fragments = fragments
        self.unseen = unseen
        self.isMe = isMe
        self.lastAt = lastAt
    }

    public var id: String { creator.handle }
}

/// La naissance d'une œuvre publiée : tous ses fragments, dans l'ordre, et son antériorité prouvée.
public struct WorkGenesis: Equatable, Sendable {
    public let genesisID: String
    public let title: String
    public let fragments: [GenesisFragment]
    public let firstSealedAt: Date?

    public init(genesisID: String, title: String, fragments: [GenesisFragment], firstSealedAt: Date?) {
        self.genesisID = genesisID
        self.title = title
        self.fragments = fragments
        self.firstSealedAt = firstSealedAt
    }
}

/// Le fichier d'un fragment, pris dans la photothèque ou à l'appareil photo.
public struct GenesisMediaFile: Sendable {
    public let data: Data
    public let mime: String
    public let filename: String

    public init(data: Data, mime: String, filename: String) {
        self.data = data
        self.mime = mime
        self.filename = filename
    }
}

public protocol GenesisRepository: Sendable {
    func mine() async throws -> [GenesisSummary]
    func create(title: String) async throws -> GenesisSummary
    func delete(genesisID: String) async throws
    func addFragment(genesisID: String, file: GenesisMediaFile, note: String, sound: StorySoundChoice?) async throws -> GenesisFragment
    /// Une story simple, qui ne raconte aucune œuvre : vue 24 h, puis effacée.
    func addSimple(file: GenesisMediaFile, note: String, sound: StorySoundChoice?) async throws -> GenesisFragment
    func deleteFragment(id: String) async throws
    func attach(genesisID: String, workID: String) async throws
    func rail() async throws -> [GenesisRailEntry]
    func fragments(of handle: String) async throws -> [GenesisFragment]
    func markSeen(fragmentID: String) async throws
    func ofWork(workID: String) async throws -> WorkGenesis?
}

/// Le morceau de la bibliothèque libre joué sur une story, et son crédit (toujours affiché).
public struct StorySound: Equatable, Sendable {
    public let title: String
    public let artist: String
    public let credit: String
    public let url: URL
    /// Où il commence, en secondes.
    public let start: Double

    public init(title: String, artist: String, credit: String, url: URL, start: Double) {
        self.title = title
        self.artist = artist
        self.credit = credit
        self.url = url
        self.start = start
    }
}

/// Le morceau choisi pour une story qui part.
public struct StorySoundChoice: Equatable, Sendable {
    public let trackID: String
    public let start: Double

    public init(trackID: String, start: Double = 0) {
        self.trackID = trackID
        self.start = start
    }
}

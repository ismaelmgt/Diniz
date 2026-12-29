import Foundation

/// Le cachet du son que porte une œuvre (« ♪ Nom · @auteur ») : un son à quelqu'un, l'original ou une reprise.
public struct SoundStamp: Equatable, Hashable, Sendable {
    public let id: String
    public let name: String
    /// Vide : l'auteur du son en a retiré son nom.
    public let authorHandle: String
    /// Cette œuvre est celle où le son est né.
    public let isOriginal: Bool
    /// La pochette du son : l'image de son œuvre d'origine.
    public let coverURL: URL?

    public init(id: String, name: String, authorHandle: String, isOriginal: Bool, coverURL: URL? = nil) {
        self.id = id
        self.name = name
        self.authorHandle = authorHandle
        self.isOriginal = isOriginal
        self.coverURL = coverURL
    }

    /// « Nom · @auteur », ou le nom seul.
    public var label: String { authorHandle.isEmpty ? name : "\(name) · @\(authorHandle)" }
}

/// La page d'un son : l'écouter, les œuvres qui le portent (l'originale d'abord), l'utiliser.
public struct DinizSound: Identifiable, Sendable {
    public let id: String
    public let name: String
    public let authorHandle: String
    public let authorName: String
    public let authorAvatarURL: URL?
    public let url: URL?
    public let duration: Double
    public let isOpen: Bool
    public let isMine: Bool
    public let originID: String
    public let works: [Work]
    /// Combien d'œuvres le reprennent (l'originale non comprise).
    public let uses: Int
    public let coverURL: URL?
    /// Un morceau publié seul (pas un son posé sur des photos).
    public let isTrack: Bool

    public init(
        id: String, name: String, authorHandle: String, authorName: String, authorAvatarURL: URL?, url: URL?, duration: Double,
        isOpen: Bool, isMine: Bool, originID: String, works: [Work], uses: Int = 0, coverURL: URL? = nil, isTrack: Bool = false
    ) {
        self.uses = uses
        self.coverURL = coverURL
        self.isTrack = isTrack
        self.id = id
        self.name = name
        self.authorHandle = authorHandle
        self.authorName = authorName
        self.authorAvatarURL = authorAvatarURL
        self.url = url
        self.duration = duration
        self.isOpen = isOpen
        self.isMine = isMine
        self.originID = originID
        self.works = works
    }
}

/// Un son ouvert à la reprise, dans la liste « Sons DINIZ ».
public struct SoundCard: Identifiable, Equatable, Sendable {
    public enum Sort: String, CaseIterable, Sendable {
        case popular = "populaires", recent = "recents", following = "abonnements"

        public var label: String {
            switch self {
            case .popular: String(localized: "Populaires")
            case .recent: String(localized: "Récents")
            case .following: String(localized: "Mes abonnements")
            }
        }
    }

    public let id: String
    public let name: String
    public let authorHandle: String
    public let authorAvatarURL: URL?
    public let url: URL?
    public let duration: Double
    public let uses: Int
    public let coverURL: URL?
    public let isTrack: Bool

    public init(
        id: String, name: String, authorHandle: String, authorAvatarURL: URL?, url: URL?, duration: Double, uses: Int, coverURL: URL?,
        isTrack: Bool
    ) {
        self.id = id
        self.name = name
        self.authorHandle = authorHandle
        self.authorAvatarURL = authorAvatarURL
        self.url = url
        self.duration = duration
        self.uses = uses
        self.coverURL = coverURL
        self.isTrack = isTrack
    }

    /// Le son à reprendre, tel que l'atelier le pose.
    public var sound: DinizSound {
        DinizSound(
            id: id, name: name, authorHandle: authorHandle, authorName: authorHandle, authorAvatarURL: authorAvatarURL, url: url,
            duration: duration, isOpen: true, isMine: false, originID: "", works: [], uses: uses, coverURL: coverURL, isTrack: isTrack
        )
    }
}

/// Une œuvre d'un autre qui me mentionne : elle reprend un de mes sons, me crédite, ou remixe une de mes œuvres.
public struct Mention: Identifiable, Equatable, Sendable {
    public enum Kind: String, Sendable { case sound = "son", credit, remix }

    public let id: String
    public let kind: Kind
    public let contentID: String
    public let title: String
    public let thumbnailURL: URL?
    public let byHandle: String
    public let byName: String
    /// Le nom du son repris, ou le rôle crédité.
    public let detail: String
    public let soundID: String
    public let soundOpen: Bool
    /// Un crédit pas encore confirmé.
    public let pending: Bool
    public let isNew: Bool
    public let createdAt: Date

    public init(
        id: String, kind: Kind, contentID: String, title: String, thumbnailURL: URL?, byHandle: String, byName: String, detail: String,
        soundID: String, soundOpen: Bool, pending: Bool, isNew: Bool, createdAt: Date
    ) {
        self.id = id
        self.kind = kind
        self.contentID = contentID
        self.title = title
        self.thumbnailURL = thumbnailURL
        self.byHandle = byHandle
        self.byName = byName
        self.detail = detail
        self.soundID = soundID
        self.soundOpen = soundOpen
        self.pending = pending
        self.isNew = isNew
        self.createdAt = createdAt
    }
}

/// Mes Mentions (moi seul les vois), et combien sont arrivées depuis ma dernière visite.
public struct Mentions: Sendable {
    public let items: [Mention]
    public let unseen: Int

    public init(items: [Mention], unseen: Int) {
        self.items = items
        self.unseen = unseen
    }
}

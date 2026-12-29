import Foundation

// La messagerie de tout le monde : à deux et en groupe (les anciennes conversations d'équipe d'un projet se lisent
// encore).

public enum ChatKind: String, Sendable {
    case direct, group, project
}

/// Les onglets de la boîte : tout, les groupes, les demandes.
public enum ChatFolder: String, CaseIterable, Identifiable, Sendable {
    case all, groups, requests
    public var id: String { rawValue }
}

/// Dans un groupe, qui écrit : son créateur le décide.
public enum ChatWriteMode: String, CaseIterable, Identifiable, Sendable {
    /// Le créateur seul ; les membres lisent et donnent leur aura.
    case creator
    /// Le créateur et ceux à qui il donne la parole ; les autres peuvent la demander.
    case chosen
    /// Tout le monde : un groupe entre proches.
    case everyone
    public var id: String { rawValue }
}

/// La place d'un membre dans un groupe.
public enum ChatMemberRole: String, Sendable {
    /// Le créateur du groupe, qui l'anime.
    case owner
    case writer
    /// Il lit, et donne son aura aux messages.
    case reader
}

/// Ma demande pour écrire dans un groupe animé.
public enum ChatWriteAsk: String, Sendable {
    case none = ""
    case pending
    /// Refusée : elle se refait une semaine après.
    case refused
}

/// « Qui peut m'écrire ».
public enum WhoCanWrite: String, CaseIterable, Identifiable, Sendable {
    /// Ceux que je ne suis pas arrivent dans Demandes.
    case everyone
    /// Les comptes que je suis ; les autres ne peuvent pas m'écrire.
    case following
    /// Personne ne peut commencer une conversation avec moi.
    case nobody
    public var id: String { rawValue }
}

public enum ChatMessageKind: String, Sendable {
    case text, media, voice, work, system
}

/// Ce qui a été partagé dans une conversation.
public enum ChatShared: String, CaseIterable, Identifiable, Sendable {
    case works, media, links
    public var id: String { rawValue }
}

public struct ChatSettings: Equatable, Sendable {
    public var whoCanWrite: WhoCanWrite
    /// Les autres voient « Vu » sous leurs messages, et moi sous les miens.
    public var readReceipts: Bool
    /// Une photo reçue en demande reste floutée tant que je ne l'ouvre pas.
    public var blurUnknown: Bool
    public let blockedCount: Int

    public init(whoCanWrite: WhoCanWrite, readReceipts: Bool, blurUnknown: Bool, blockedCount: Int) {
        self.whoCanWrite = whoCanWrite
        self.readReceipts = readReceipts
        self.blurUnknown = blurUnknown
        self.blockedCount = blockedCount
    }
}

/// Le chiffre de l'onglet Messages, et celui des demandes.
public struct ChatSummary: Equatable, Sendable {
    public let unread: Int
    public let requests: Int

    public init(unread: Int, requests: Int) {
        self.unread = unread
        self.requests = requests
    }
}

public enum ChatMediaKind: String, Sendable {
    case image, video, audio
}

public struct ChatMedia: Identifiable, Equatable, Sendable {
    public let id: String
    public let kind: ChatMediaKind
    /// `nil` : le média n'existe plus.
    public let url: URL?
    public let width: Int
    public let height: Int
    /// En secondes (vidéo, message vocal).
    public let duration: Double
    public let posterURL: URL?
    public let dominantColorHex: String
    /// À montrer floutée, jusqu'à ce qu'on la touche.
    public let blurred: Bool
    /// Versions plus légères (voir `WorkMedia`) ; `nil` tant qu'elles ne sont pas prêtes.
    public let ecoURL: URL?
    public let standardURL: URL?
    public let streamURL: URL?

    public init(
        id: String, kind: ChatMediaKind, url: URL?, width: Int, height: Int, duration: Double, posterURL: URL?,
        dominantColorHex: String, blurred: Bool, ecoURL: URL? = nil, standardURL: URL? = nil, streamURL: URL? = nil
    ) {
        self.ecoURL = ecoURL
        self.standardURL = standardURL
        self.streamURL = streamURL
        self.id = id
        self.kind = kind
        self.url = url
        self.width = width
        self.height = height
        self.duration = duration
        self.posterURL = posterURL
        self.dominantColorHex = dominantColorHex
        self.blurred = blurred
    }
}

/// Une œuvre partagée dans la conversation.
public struct ChatWork: Equatable, Sendable {
    public let id: String
    /// Faux : effacée, retirée, ou réservée aux abonnés de son auteur.
    public let available: Bool
    public let title: String
    public let creator: Person
    public let domain: ArtDomain?
    public let isVideo: Bool
    public let coverURL: URL?
    public let duration: Double

    public init(
        id: String, available: Bool, title: String, creator: Person, domain: ArtDomain?, isVideo: Bool, coverURL: URL?,
        duration: Double
    ) {
        self.id = id
        self.available = available
        self.title = title
        self.creator = creator
        self.domain = domain
        self.isVideo = isVideo
        self.coverURL = coverURL
        self.duration = duration
    }
}

/// Le message auquel on répond, cité en tête de la bulle.
public struct ChatReply: Equatable, Sendable {
    public let id: String
    public let authorName: String
    public let preview: String

    public init(id: String, authorName: String, preview: String) {
        self.id = id
        self.authorName = authorName
        self.preview = preview
    }
}

public struct ChatReaction: Identifiable, Equatable, Sendable {
    public let emoji: String
    public let count: Int
    public let mine: Bool
    public var id: String { emoji }

    public init(emoji: String, count: Int, mine: Bool) {
        self.emoji = emoji
        self.count = count
        self.mine = mine
    }
}

/// L'aura donnée à un message d'un groupe : elle reste dans le groupe, hors paliers et hors fil.
public struct ChatAura: Equatable, Sendable {
    public let total: Int
    /// Mes points sur ce message, de −5 à +5 ; 0 : rien donné.
    public let mine: Int

    public init(total: Int = 0, mine: Int = 0) {
        self.total = total
        self.mine = mine
    }
}

public struct ChatMessage: Identifiable, Equatable, Sendable {
    public let id: String
    public let conversationID: String
    public let kind: ChatMessageKind
    /// `nil` pour un message de l'app (« Lina a rejoint l'équipe »).
    public let author: Person?
    public let isMine: Bool
    public let text: String
    public let media: [ChatMedia]
    public let work: ChatWork?
    public let replyTo: ChatReply?
    public let reactions: [ChatReaction]
    public let aura: ChatAura
    public let forwarded: Bool
    public let edited: Bool
    /// S'efface de lui-même (messages éphémères).
    public let ephemeral: Bool
    public let editable: Bool
    /// Le mien, et je peux encore le supprimer pour tout le monde.
    public let deletable: Bool
    /// Jusqu'à quand le supprimer sans trace (72 h après l'envoi).
    public let deleteUntil: Date
    public let createdAt: Date

    public init(
        id: String, conversationID: String, kind: ChatMessageKind, author: Person?, isMine: Bool, text: String,
        media: [ChatMedia], work: ChatWork?, replyTo: ChatReply?, reactions: [ChatReaction], forwarded: Bool,
        edited: Bool, ephemeral: Bool, editable: Bool, deletable: Bool, deleteUntil: Date, createdAt: Date,
        aura: ChatAura = ChatAura()
    ) {
        self.aura = aura
        self.id = id
        self.conversationID = conversationID
        self.kind = kind
        self.author = author
        self.isMine = isMine
        self.text = text
        self.media = media
        self.work = work
        self.replyTo = replyTo
        self.reactions = reactions
        self.forwarded = forwarded
        self.edited = edited
        self.ephemeral = ephemeral
        self.editable = editable
        self.deletable = deletable
        self.deleteUntil = deleteUntil
        self.createdAt = createdAt
    }
}

/// Jusqu'où un autre membre a lu (« Vu »).
public struct ChatRead: Equatable, Sendable {
    public let handle: String
    public let name: String
    public let readAt: Date

    public init(handle: String, name: String, readAt: Date) {
        self.handle = handle
        self.name = name
        self.readAt = readAt
    }
}

public struct ChatMember: Identifiable, Equatable, Sendable {
    public let person: Person
    /// Son surnom dans la conversation ; vide : son nom.
    public let nickname: String
    public let isMe: Bool
    /// N'a pas encore accepté la conversation.
    public let pending: Bool
    /// Dans un groupe : il l'anime, il écrit, ou il lit.
    public let role: ChatMemberRole
    public var id: String { person.handle }

    public init(person: Person, nickname: String, isMe: Bool, pending: Bool, role: ChatMemberRole = .writer) {
        self.role = role
        self.person = person
        self.nickname = nickname
        self.isMe = isMe
        self.pending = pending
    }
}

/// Le projet d'une conversation d'équipe.
public struct ChatProject: Equatable, Sendable {
    public let id: String
    public let title: String
    public let kind: String
    public let city: String
    public let shootStart: String
    public let shootEnd: String
    public let coverURL: URL?

    public init(id: String, title: String, kind: String, city: String, shootStart: String, shootEnd: String, coverURL: URL?) {
        self.id = id
        self.title = title
        self.kind = kind
        self.city = city
        self.shootStart = shootStart
        self.shootEnd = shootEnd
        self.coverURL = coverURL
    }
}

public struct ChatConversation: Identifiable, Equatable, Sendable {
    public let id: String
    public let kind: ChatKind
    /// L'autre personne (ou son surnom), le groupe, le projet.
    public let title: String
    /// « @identifiant » à deux, « 5 membres » en groupe ou en projet.
    public let subtitle: String
    public let avatars: [Person]
    public let project: ChatProject?
    public let members: [ChatMember]
    /// Une demande que je n'ai pas encore acceptée.
    public let isRequest: Bool
    /// J'ai écrit, l'autre n'a pas encore accepté.
    public let awaiting: Bool
    public let lastText: String
    public let lastAt: Date
    public let unread: Int
    public let muted: Bool
    public let theme: String
    public let ephemeralSeconds: Int
    public let reads: [ChatRead]
    public let canWrite: Bool
    /// Pourquoi je ne peux plus écrire ; vide si je peux.
    public let cannotWrite: String
    public let blockedByMe: Bool
    /// À deux : j'ai restreint cette personne (ses messages arrivent dans mes demandes).
    public let restricted: Bool
    /// Épinglée en haut de ma boîte (trois au plus) ; les autres n'en savent rien.
    public let pinned: Bool
    /// Groupe : qui écrit.
    public let writeMode: ChatWriteMode
    /// Groupe : je l'ai créé, je l'anime.
    public let isOwner: Bool
    /// Membres en tout (`members` n'en décrit que les cent premiers).
    public let memberCount: Int
    /// Groupe animé : ma demande pour écrire.
    public let myWriteAsk: ChatWriteAsk
    /// Groupe que j'anime : les demandes pour écrire qui attendent ma réponse.
    public let writeRequests: Int
    /// Groupe : quelques mots sur lui ; vide s'il n'en a pas.
    public let about: String
    /// Groupe : sa photo ; `nil` : les photos de ses membres.
    public let photoURL: URL?

    public init(
        id: String, kind: ChatKind, title: String, subtitle: String, avatars: [Person], project: ChatProject?,
        members: [ChatMember], isRequest: Bool, awaiting: Bool, lastText: String, lastAt: Date, unread: Int, muted: Bool,
        theme: String, ephemeralSeconds: Int, reads: [ChatRead], canWrite: Bool, cannotWrite: String, blockedByMe: Bool,
        restricted: Bool = false, pinned: Bool = false, writeMode: ChatWriteMode = .everyone, isOwner: Bool = false,
        memberCount: Int = 0, myWriteAsk: ChatWriteAsk = .none, writeRequests: Int = 0, about: String = "",
        photoURL: URL? = nil
    ) {
        self.writeMode = writeMode
        self.isOwner = isOwner
        self.memberCount = memberCount
        self.myWriteAsk = myWriteAsk
        self.writeRequests = writeRequests
        self.about = about
        self.photoURL = photoURL
        self.id = id
        self.kind = kind
        self.title = title
        self.subtitle = subtitle
        self.avatars = avatars
        self.project = project
        self.members = members
        self.isRequest = isRequest
        self.awaiting = awaiting
        self.lastText = lastText
        self.lastAt = lastAt
        self.unread = unread
        self.muted = muted
        self.theme = theme
        self.ephemeralSeconds = ephemeralSeconds
        self.reads = reads
        self.canWrite = canWrite
        self.cannotWrite = cannotWrite
        self.blockedByMe = blockedByMe
        self.restricted = restricted
        self.pinned = pinned
    }

    /// L'autre personne d'une conversation à deux.
    public var other: Person? {
        kind == .direct ? members.first { !$0.isMe }?.person : nil
    }

    /// Un groupe où tout le monde n'écrit pas : son créateur l'anime.
    public var isAnimated: Bool { kind == .group && writeMode != .everyone }

    /// Ceux qui écrivent dans un groupe, le créateur d'abord.
    public var writers: [ChatMember] {
        members.filter { $0.role == .owner } + members.filter { $0.role == .writer && !$0.pending }
    }
}

/// Un groupe à créer : son nom, quelques mots, sa photo, et qui y écrit.
public struct ChatGroupDraft: Sendable {
    public var title: String
    public var about: String
    public var photo: MediaUpload?
    public var writeMode: ChatWriteMode
    public var handles: [String]

    public init(title: String = "", about: String = "", photo: MediaUpload? = nil, writeMode: ChatWriteMode = .creator, handles: [String] = []) {
        self.title = title
        self.about = about
        self.photo = photo
        self.writeMode = writeMode
        self.handles = handles
    }
}

/// Une demande pour écrire dans un groupe animé : une phrase, que seul le créateur lit.
public struct ChatWriteRequest: Identifiable, Equatable, Sendable {
    public let person: Person
    public let sentence: String
    public let createdAt: Date
    public var id: String { person.handle }

    public init(person: Person, sentence: String, createdAt: Date) {
        self.person = person
        self.sentence = sentence
        self.createdAt = createdAt
    }
}

/// Ce que la connexion temps réel annonce ; le contenu se demande ensuite au serveur.
public enum ChatEvent: Equatable, Sendable {
    case message(conversationID: String, messageID: String)
    case messageUpdated(conversationID: String, messageID: String)
    case messageDeleted(conversationID: String, messageID: String)
    case read(conversationID: String)
    case typing(conversationID: String, handle: String)
    case conversation(conversationID: String)
    case conversationDeleted(conversationID: String)
    /// La connexion s'est coupée puis rouverte : ce qui est arrivé entre-temps se redemande au serveur.
    case reconnected
}

public protocol ChatRepository: Sendable {
    func summary() async throws -> ChatSummary
    func conversations(folder: ChatFolder, query: String) async throws -> [ChatConversation]
    /// La conversation qui existe déjà avec cette personne, sinon une nouvelle ; plusieurs personnes : un groupe.
    func open(handles: [String], title: String) async throws -> ChatConversation
    func conversation(id: String) async throws -> ChatConversation
    /// Du plus ancien au plus récent : les derniers, ceux d'avant `before`, ou ceux d'après `after`.
    func messages(conversationID: String, before: String, after: String) async throws -> [ChatMessage]
    func send(conversationID: String, text: String, media: [MediaUpload], contentID: String, replyTo: String) async throws -> ChatMessage
    func edit(messageID: String, text: String) async throws -> ChatMessage
    func delete(messageID: String) async throws
    /// `nil` retire ma réaction.
    func react(messageID: String, emoji: String?) async throws -> ChatMessage
    func forward(messageID: String, to conversationIDs: [String]) async throws -> [ChatMessage]
    func report(messageID: String, reason: ReportReason, details: String) async throws
    func accept(conversationID: String) async throws -> ChatConversation
    func refuse(conversationID: String) async throws
    func remove(conversationID: String) async throws
    func removeAndBlock(conversationID: String) async throws
    func mute(conversationID: String, muted: Bool) async throws -> ChatConversation
    func pin(conversationID: String, pinned: Bool) async throws -> ChatConversation
    func setTheme(conversationID: String, theme: String) async throws -> ChatConversation
    func setEphemeral(conversationID: String, seconds: Int) async throws -> ChatConversation
    func setTitle(conversationID: String, title: String) async throws -> ChatConversation
    func setNickname(conversationID: String, handle: String, nickname: String) async throws -> ChatConversation
    func addMembers(conversationID: String, handles: [String]) async throws -> ChatConversation
    /// Créer un groupe : sa photo part d'abord, puis le groupe.
    func createGroup(_ draft: ChatGroupDraft) async throws -> ChatConversation
    /// Qui écrit dans le groupe (son créateur seul le décide).
    func setWriteMode(conversationID: String, mode: ChatWriteMode) async throws -> ChatConversation
    /// Donner la parole à un membre, ou la lui retirer.
    func setWriter(conversationID: String, handle: String, canWrite: Bool) async throws -> ChatConversation
    /// « Demander à écrire » : une phrase pour le créateur.
    func askToWrite(conversationID: String, sentence: String) async throws -> ChatConversation
    func writeRequests(conversationID: String) async throws -> [ChatWriteRequest]
    /// Répondre à une demande pour écrire ; rend celles qui attendent encore.
    func answerWriteRequest(conversationID: String, handle: String, accept: Bool) async throws -> [ChatWriteRequest]
    /// Mon aura sur un message d'un groupe, de −5 à +5 ; `nil` la retire.
    func giveAura(messageID: String, points: Int?) async throws -> ChatMessage
    func leave(conversationID: String) async throws
    func search(conversationID: String, query: String) async throws -> [ChatMessage]
    func shared(conversationID: String, what: ChatShared) async throws -> [ChatMessage]
    func settings() async throws -> ChatSettings
    func saveSettings(_ settings: ChatSettings) async throws -> ChatSettings
    func restrict(handle: String, restricted: Bool) async throws
}

/// La connexion temps réel : ce qui arrive, et « en train d'écrire ».
public protocol ChatLive: Sendable {
    /// Les évènements, tant que la connexion est ouverte (elle se reprend d'elle-même si elle tombe).
    func events() -> AsyncStream<ChatEvent>
    func typing(conversationID: String) async
}

/// La messagerie : une seule porte d'entrée pour ses écrans.
public struct ManageChats: Sendable {
    private let repository: any ChatRepository
    private let live: any ChatLive
    public init(repository: any ChatRepository, live: any ChatLive) {
        self.repository = repository
        self.live = live
    }

    public func summary() async throws -> ChatSummary { try await repository.summary() }
    public func conversations(folder: ChatFolder, query: String = "") async throws -> [ChatConversation] {
        try await repository.conversations(folder: folder, query: query)
    }
    public func open(handles: [String], title: String = "") async throws -> ChatConversation {
        try await repository.open(handles: handles, title: title)
    }
    public func conversation(id: String) async throws -> ChatConversation { try await repository.conversation(id: id) }
    public func messages(conversationID: String, before: String = "", after: String = "") async throws -> [ChatMessage] {
        try await repository.messages(conversationID: conversationID, before: before, after: after)
    }
    public func send(
        conversationID: String, text: String, media: [MediaUpload] = [], contentID: String = "", replyTo: String = ""
    ) async throws -> ChatMessage {
        try await repository.send(conversationID: conversationID, text: text, media: media, contentID: contentID, replyTo: replyTo)
    }
    public func edit(messageID: String, text: String) async throws -> ChatMessage { try await repository.edit(messageID: messageID, text: text) }
    public func delete(messageID: String) async throws { try await repository.delete(messageID: messageID) }
    public func react(messageID: String, emoji: String?) async throws -> ChatMessage {
        try await repository.react(messageID: messageID, emoji: emoji)
    }
    public func forward(messageID: String, to conversationIDs: [String]) async throws -> [ChatMessage] {
        try await repository.forward(messageID: messageID, to: conversationIDs)
    }
    public func report(messageID: String, reason: ReportReason, details: String = "") async throws {
        try await repository.report(messageID: messageID, reason: reason, details: details)
    }
    public func accept(conversationID: String) async throws -> ChatConversation { try await repository.accept(conversationID: conversationID) }
    public func refuse(conversationID: String) async throws { try await repository.refuse(conversationID: conversationID) }
    public func remove(conversationID: String) async throws { try await repository.remove(conversationID: conversationID) }
    public func removeAndBlock(conversationID: String) async throws { try await repository.removeAndBlock(conversationID: conversationID) }
    public func mute(conversationID: String, muted: Bool) async throws -> ChatConversation {
        try await repository.mute(conversationID: conversationID, muted: muted)
    }
    public func pin(conversationID: String, pinned: Bool) async throws -> ChatConversation {
        try await repository.pin(conversationID: conversationID, pinned: pinned)
    }
    public func setTheme(conversationID: String, theme: String) async throws -> ChatConversation {
        try await repository.setTheme(conversationID: conversationID, theme: theme)
    }
    public func setEphemeral(conversationID: String, seconds: Int) async throws -> ChatConversation {
        try await repository.setEphemeral(conversationID: conversationID, seconds: seconds)
    }
    public func setTitle(conversationID: String, title: String) async throws -> ChatConversation {
        try await repository.setTitle(conversationID: conversationID, title: title)
    }
    public func setNickname(conversationID: String, handle: String, nickname: String) async throws -> ChatConversation {
        try await repository.setNickname(conversationID: conversationID, handle: handle, nickname: nickname)
    }
    public func addMembers(conversationID: String, handles: [String]) async throws -> ChatConversation {
        try await repository.addMembers(conversationID: conversationID, handles: handles)
    }
    public func createGroup(_ draft: ChatGroupDraft) async throws -> ChatConversation { try await repository.createGroup(draft) }
    public func setWriteMode(conversationID: String, mode: ChatWriteMode) async throws -> ChatConversation {
        try await repository.setWriteMode(conversationID: conversationID, mode: mode)
    }
    public func setWriter(conversationID: String, handle: String, canWrite: Bool) async throws -> ChatConversation {
        try await repository.setWriter(conversationID: conversationID, handle: handle, canWrite: canWrite)
    }
    public func askToWrite(conversationID: String, sentence: String) async throws -> ChatConversation {
        try await repository.askToWrite(conversationID: conversationID, sentence: sentence)
    }
    public func writeRequests(conversationID: String) async throws -> [ChatWriteRequest] {
        try await repository.writeRequests(conversationID: conversationID)
    }
    public func answerWriteRequest(conversationID: String, handle: String, accept: Bool) async throws -> [ChatWriteRequest] {
        try await repository.answerWriteRequest(conversationID: conversationID, handle: handle, accept: accept)
    }
    public func giveAura(messageID: String, points: Int?) async throws -> ChatMessage {
        try await repository.giveAura(messageID: messageID, points: points)
    }
    public func leave(conversationID: String) async throws { try await repository.leave(conversationID: conversationID) }
    public func search(conversationID: String, query: String) async throws -> [ChatMessage] {
        try await repository.search(conversationID: conversationID, query: query)
    }
    public func shared(conversationID: String, what: ChatShared) async throws -> [ChatMessage] {
        try await repository.shared(conversationID: conversationID, what: what)
    }
    public func settings() async throws -> ChatSettings { try await repository.settings() }
    public func saveSettings(_ settings: ChatSettings) async throws -> ChatSettings { try await repository.saveSettings(settings) }
    public func restrict(handle: String, restricted: Bool) async throws { try await repository.restrict(handle: handle, restricted: restricted) }
    public func events() -> AsyncStream<ChatEvent> { live.events() }
    public func typing(conversationID: String) async { await live.typing(conversationID: conversationID) }
}

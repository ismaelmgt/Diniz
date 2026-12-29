import Foundation

/// Ce que la retouche a décidé pour un média, sans jamais toucher à l'original : le serveur fabrique le rendu final.
public struct MediaEdit: Equatable, Hashable, Sendable, Codable {
    /// Le cadrage, en proportions (0…1) de l'image déjà tournée, retournée et redressée ; l'image entière par défaut.
    public struct Crop: Equatable, Hashable, Sendable, Codable {
        public var x: Double
        public var y: Double
        public var w: Double
        public var h: Double

        public init(x: Double = 0, y: Double = 0, w: Double = 1, h: Double = 1) {
            self.x = x
            self.y = y
            self.w = w
            self.h = h
        }

        public static let full = Crop()
        public var isFull: Bool { x == 0 && y == 0 && w == 1 && h == 1 }
    }

    public var filter: String
    public var filterVersion: Int
    public var intensity: Int
    /// Réglages nommés comme sur le serveur (exposure, contrast…) ; absent : 0.
    public var adjust: [String: Int]
    public var crop: Crop
    public var quarterTurns: Int
    public var straighten: Double
    public var mirror: Bool
    public var trimStart: Double
    /// 0 : jusqu'au bout.
    public var trimEnd: Double
    public var speed: Double
    public var volume: Int
    public var coverTime: Double
    /// Les textes écrits par-dessus.
    public var texts: [TextLayer]
    /// Vidéo : fondus d'entrée et de sortie du son d'origine, en secondes.
    public var fadeIn: Double
    public var fadeOut: Double
    /// Redresser une œuvre photographiée : ses 4 coins dans l'image d'origine, en proportions (x, y) — haut-gauche,
    /// haut-droit, bas-droit, bas-gauche. Vide : rien.
    public var corners: [Double]
    /// Neutraliser le reflet jaune d'un éclairage de salle.
    public var neutral: Bool

    public init(
        filter: String = "", filterVersion: Int = 1, intensity: Int = 100, adjust: [String: Int] = [:],
        crop: Crop = .full, quarterTurns: Int = 0, straighten: Double = 0, mirror: Bool = false,
        trimStart: Double = 0, trimEnd: Double = 0, speed: Double = 1, volume: Int = 100, coverTime: Double = 0,
        texts: [TextLayer] = [], fadeIn: Double = 0, fadeOut: Double = 0, corners: [Double] = [], neutral: Bool = false
    ) {
        self.corners = corners
        self.neutral = neutral
        self.texts = texts
        self.fadeIn = fadeIn
        self.fadeOut = fadeOut
        self.filter = filter
        self.filterVersion = filterVersion
        self.intensity = intensity
        self.adjust = adjust
        self.crop = crop
        self.quarterTurns = quarterTurns
        self.straighten = straighten
        self.mirror = mirror
        self.trimStart = trimStart
        self.trimEnd = trimEnd
        self.speed = speed
        self.volume = volume
        self.coverTime = coverTime
    }

    public func value(_ adjustment: Adjustment) -> Int { adjust[adjustment.rawValue] ?? 0 }

    public mutating func set(_ adjustment: Adjustment, _ value: Int) {
        adjust[adjustment.rawValue] = value == 0 ? nil : value
    }

    /// Les réglages touchés (un point sous chacun).
    public var touched: Set<Adjustment> { Set(Adjustment.allCases.filter { value($0) != 0 }) }
}

/// Les quatorze réglages, dans l'ordre de l'écran.
public enum Adjustment: String, CaseIterable, Identifiable, Sendable, Codable {
    case exposure, brightness, contrast, highlights, shadows, saturation, vibrance, warmth, tint, sharpness
    case structure, grain, vignette, fade

    public var id: String { rawValue }

    public var label: String {
        switch self {
        case .exposure: String(localized: "Exposition")
        case .brightness: String(localized: "Luminosité")
        case .contrast: String(localized: "Contraste")
        case .highlights: String(localized: "Hautes lumières")
        case .shadows: String(localized: "Ombres")
        case .saturation: String(localized: "Saturation")
        case .vibrance: String(localized: "Vibrance")
        case .warmth: String(localized: "Chaleur")
        case .tint: String(localized: "Teinte")
        case .sharpness: String(localized: "Netteté")
        case .structure: String(localized: "Structure")
        case .grain: String(localized: "Grain")
        case .vignette: String(localized: "Vignette")
        case .fade: String(localized: "Fondu")
        }
    }

    /// Grain, vignette et fondu vont de 0 à 100 ; les autres de −100 à +100.
    public var isPositiveOnly: Bool { self == .grain || self == .vignette || self == .fade }
}

/// Un filtre du catalogue du serveur : un jeu de réglages, et parfois le noir et blanc.
public struct FilterPreset: Equatable, Hashable, Sendable, Identifiable {
    public let name: String
    public let version: Int
    public let adjust: [String: Int]
    public let mono: Bool
    /// Sa famille (« Chauds », « Film »…) ; vide : sans famille.
    public let family: String

    public var id: String { name }

    public init(name: String, version: Int, adjust: [String: Int], mono: Bool, family: String = "") {
        self.name = name
        self.version = version
        self.adjust = adjust
        self.mono = mono
        self.family = family
    }
}

/// Le format du carrousel : il vaut pour tous ses médias.
public enum PublicationAspect: String, CaseIterable, Identifiable, Sendable {
    case original
    case square = "1:1"
    case portrait = "4:5"
    case story = "9:16"
    case landscape = "16:9"

    public var id: String { rawValue }
    public var label: String { self == .original ? String(localized: "Original") : rawValue }

    /// Largeur sur hauteur ; `nil` : celui du média.
    public var ratio: Double? {
        switch self {
        case .original: nil
        case .square: 1
        case .portrait: 4.0 / 5.0
        case .story: 9.0 / 16.0
        case .landscape: 16.0 / 9.0
        }
    }
}

/// Un morceau publié seul : l'habillage que l'app dessine autour de son son.
public enum Habillage: String, CaseIterable, Identifiable, Sendable {
    case platine, magneto, pochette, onde

    public var id: String { rawValue }

    public var label: String {
        switch self {
        case .platine: "Tourne-disque"
        case .magneto: String(localized: "Magnéto")
        case .pochette: String(localized: "Pochette")
        case .onde: String(localized: "Onde")
        }
    }
}

/// Où en est une publication.
public enum DraftState: String, Sendable {
    case brouillon, programme, enPublication = "en_publication", publie, echec
}

/// Un média du brouillon : l'envoi de son original et ses retouches.
public struct DraftMediaRef: Equatable, Sendable {
    public let uploadID: String
    public var edit: MediaEdit
    public let ready: Bool
    public let url: URL?
    public let kind: String

    public init(uploadID: String, edit: MediaEdit, ready: Bool = false, url: URL? = nil, kind: String = "") {
        self.uploadID = uploadID
        self.edit = edit
        self.ready = ready
        self.url = url
        self.kind = kind
    }
}

/// Une publication en préparation, gardée sur le serveur : on la retrouve sur un autre appareil.
public struct PublicationDraft: Equatable, Sendable, Identifiable {
    public let id: String
    public var state: DraftState
    /// La version lue : l'enregistrement est refusé si un autre appareil l'a modifiée entre-temps.
    public var version: Int
    public var text: String
    public var salon: ArtDomain?
    public var altText: String
    public var aspect: PublicationAspect
    public var media: [DraftMediaRef]
    public var soundUploadID: String
    /// Un morceau de la bibliothèque libre posé sur la publication ; vide : aucun.
    public var soundTrackID: String
    /// Où commence le passage du morceau joué en boucle, en secondes.
    public var soundStart: Double
    /// La durée du son (la musique des photos, ou un morceau), en secondes.
    public var soundLength: Double
    /// Le nom de mon son, s'il est à moi ; vide : « Son original ».
    public var soundName: String
    /// Mon son est ouvert à la reprise par les autres.
    public var soundOpen: Bool
    public var habillage: Habillage?
    public var credits: [CreditDraft]
    public var scheduledAt: Date?
    public var failure: String
    public var contentID: String
    public var updatedAt: Date
    /// Une suite dans l'infini : celle de mes œuvres qu'elle continue ; vide sinon.
    public var replyTo: String
    /// Le projet d'un brouillon créé avant la fin de Collab : gardé tel que le serveur le rend ; vide sinon.
    public var projectID: String
    /// Ma participation à ce duel (battles) : anonyme jusqu'à la fin du vote ; vide sinon.
    public var battleID: String
    /// Une seule vidéo montée sur des pistes ; sans prise : un carrousel.
    public var montage: Montage
    /// La forme « Un texte » : ses pages mises en forme (une ou plusieurs, un carrousel de pages), sans média.
    public var pages: [TextPage]
    /// La première page ; nil : ce n'est pas un texte. La remplacer garde les pages suivantes.
    public var page: TextPage? {
        get { pages.first }
        set {
            guard let newValue else { pages = []; return }
            if pages.isEmpty { pages = [newValue] } else { pages[0] = newValue }
        }
    }
    /// « La remixer » : les autres pourront la reprendre dans une œuvre à eux.
    public var remixOpen: Bool
    /// Ouverte aux battles (une œuvre d'un salon) : DINIZ pourra la mettre en duel dans l'arène.
    public var battleOpen: Bool
    /// Un brouillon de remix : l'œuvre d'origine, dont le crédit partira avec la publication (le serveur le garde).
    public var remixOf: RemixOrigin?
    /// Où écouter les sons envoyés des pistes Son (par envoi) : un brouillon rouvert s'écoute et montre leur onde.
    public var soundFileURLs: [String: URL] = [:]

    public init(
        id: String = UUID().uuidString.lowercased(), state: DraftState = .brouillon, version: Int = 0, text: String = "",
        salon: ArtDomain? = nil, altText: String = "", aspect: PublicationAspect = .original, media: [DraftMediaRef] = [],
        soundUploadID: String = "", habillage: Habillage? = nil, credits: [CreditDraft] = [], scheduledAt: Date? = nil,
        failure: String = "", contentID: String = "", updatedAt: Date = .now, replyTo: String = "", projectID: String = "",
        montage: Montage = Montage(), soundTrackID: String = "", soundStart: Double = 0, soundLength: Double = 60,
        soundName: String = "", soundOpen: Bool = true, battleID: String = "", page: TextPage? = nil,
        pages: [TextPage] = [], remixOpen: Bool = true, battleOpen: Bool = true, remixOf: RemixOrigin? = nil
    ) {
        self.remixOf = remixOf
        self.pages = pages.isEmpty ? (page.map { [$0] } ?? []) : pages
        self.remixOpen = remixOpen
        self.battleOpen = battleOpen
        self.battleID = battleID
        self.soundName = soundName
        self.soundOpen = soundOpen
        self.soundTrackID = soundTrackID
        self.soundStart = soundStart
        self.soundLength = soundLength
        self.montage = montage
        self.replyTo = replyTo
        self.projectID = projectID
        self.id = id
        self.state = state
        self.version = version
        self.text = text
        self.salon = salon
        self.altText = altText
        self.aspect = aspect
        self.media = media
        self.soundUploadID = soundUploadID
        self.habillage = habillage
        self.credits = credits
        self.scheduledAt = scheduledAt
        self.failure = failure
        self.contentID = contentID
        self.updatedAt = updatedAt
    }
}

public extension PublicationDraft {
    /// Son nom dans les listes : une suite de l'infini, la première ligne de son texte, ou « Sans texte ».
    var displayTitle: String {
        if !replyTo.isEmpty { return String(localized: "Une suite") }
        if !battleID.isEmpty { return String(localized: "Ma participation") }
        let first = text.components(separatedBy: "\n").first ?? ""
        if first.trimmingCharacters(in: .whitespaces).isEmpty, let page, !page.heading.isEmpty { return page.heading }
        if first.trimmingCharacters(in: .whitespaces).isEmpty { return String(localized: "Sans texte") }
        return first
    }
}

/// Un envoi par morceaux, vu par le serveur.
public struct UploadTicket: Equatable, Sendable {
    public enum State: String, Sendable { case sending = "en_envoi", ready = "pret", failed = "echec" }

    public let id: String
    public let state: State
    public let received: Int
    public let size: Int
    public let chunkSize: Int
    public let mediaID: String
    public let failure: String

    public init(id: String, state: State, received: Int, size: Int, chunkSize: Int, mediaID: String, failure: String) {
        self.id = id
        self.state = state
        self.received = received
        self.size = size
        self.chunkSize = chunkSize
        self.mediaID = mediaID
        self.failure = failure
    }
}

/// Le brouillon a changé sur un autre appareil : il faut le recharger avant d'écrire.
public struct DraftConflict: Error, Equatable, Sendable {
    public init() {}
}

/// Le chemin d'une publication : brouillons, envoi des originaux par morceaux, publication sûre, programmation.
/// Un morceau de la bibliothèque libre (domaine public, CC0 ou CC BY), avec son crédit.
public struct LibraryTrack: Equatable, Hashable, Sendable, Identifiable {
    public let id: String
    public let title: String
    public let artist: String
    /// La licence en clair (« CC BY 4.0 », « Domaine public »).
    public let licenseLabel: String
    /// Le crédit tel qu'il s'affichera sur l'œuvre.
    public let credit: String
    public let duration: Double
    /// Son genre s'il est connu ; vide sinon.
    public let genre: String
    /// D'où il vient : « Openverse », « Internet Archive » ou un catalogue (« Epidemic Sound »).
    public let source: String
    /// Le fichier, chez sa source (pour l'écouter) ; `nil` : un lien à demander au moment d'écouter
    /// (`PublicationRepository.listenURL`).
    public let url: URL?
    public let sourceURL: URL?

    public init(
        id: String, title: String, artist: String, licenseLabel: String, credit: String, duration: Double, genre: String,
        source: String, url: URL?, sourceURL: URL?
    ) {
        self.id = id
        self.title = title
        self.artist = artist
        self.licenseLabel = licenseLabel
        self.credit = credit
        self.duration = duration
        self.genre = genre
        self.source = source
        self.url = url
        self.sourceURL = sourceURL
    }
}

/// Un catalogue sous licence proposé en plus de la bibliothèque libre (aujourd'hui : Epidemic Sound, en essai).
public struct MusicSource: Equatable, Hashable, Sendable, Identifiable {
    public let id: String
    public let name: String

    public init(id: String, name: String) {
        self.id = id
        self.name = name
    }
}

public protocol PublicationRepository: Sendable {
    func filters() async throws -> [FilterPreset]
    /// La bibliothèque libre ; `query` cherche dans le titre et l'auteur, `mood` filtre par ambiance (vide : toutes).
    /// `source` vide : la bibliothèque libre ; sinon l'identifiant d'un catalogue de `musicSources()`.
    func libraryTracks(query: String, mood: String, source: String) async throws -> [LibraryTrack]
    /// Les catalogues sous licence ouverts par le serveur (souvent aucun).
    func musicSources() async throws -> [MusicSource]
    /// Le lien pour écouter un morceau dont `url` est vide (un catalogue : le lien expire, il se demande à l'écoute).
    func listenURL(trackID: String) async throws -> URL?
    /// Les ambiances proposées dans la bibliothèque libre.
    func libraryMoods() async throws -> [String]
    /// Les sons ouverts à la reprise (« Sons DINIZ ») ; `query` cherche dans leur nom et l'identifiant de leur auteur.
    func sounds(query: String, sort: SoundCard.Sort) async throws -> [SoundCard]
    /// La page d'un son : l'écouter, les œuvres qui le portent.
    func sound(id: String) async throws -> DinizSound
    /// Ouvrir ou fermer mon son à la reprise (pour la suite), le renommer (vide : inchangé).
    func updateSound(id: String, isOpen: Bool, name: String) async throws -> DinizSound
    /// Signaler un son qui n'est pas à la personne qui l'a posté : il est coupé le temps de l'examen.
    func reportSound(id: String, details: String) async throws
    /// Mes Mentions (moi seul les vois).
    func mentions() async throws -> Mentions
    func markMentionsSeen() async throws
    /// Retirer mon nom d'une œuvre qui reprend mon son ou me crédite (elle reste en ligne).
    func detachMention(kind: Mention.Kind, contentID: String) async throws
    /// Confirmer ou refuser un crédit qu'on me propose sur une œuvre.
    func answerCredit(id: String, accept: Bool) async throws
    func drafts() async throws -> [PublicationDraft]
    func draft(id: String) async throws -> PublicationDraft
    /// Remixer l'œuvre d'un autre : un brouillon à moi, déjà garni de ses médias, qui portera son crédit.
    func startRemix(contentID: String) async throws -> PublicationDraft
    /// Crée (version 0) ou enregistre ; `DraftConflict` si un autre appareil l'a modifié entre-temps.
    func save(_ draft: PublicationDraft) async throws -> PublicationDraft
    func delete(draftID: String) async throws
    /// La même clé ne publie jamais deux fois.
    func publish(draftID: String, key: String) async throws -> PublicationDraft
    func schedule(draftID: String, at: Date) async throws -> PublicationDraft
    func unschedule(draftID: String) async throws -> PublicationDraft
    func retry(draftID: String) async throws -> PublicationDraft
    func startUpload(mime: String, size: Int, sha256: String) async throws -> UploadTicket
    func uploadStatus(id: String) async throws -> UploadTicket
    func sendChunk(uploadID: String, offset: Int, data: Data) async throws -> UploadTicket
    func completeUpload(id: String) async throws -> UploadTicket
    /// Protection des œuvres : le réglage et où en sont mes œuvres.
    func protection() async throws -> WorkProtection
    func setProtection(enabled: Bool) async throws -> WorkProtection
    /// « Protéger aussi mes œuvres déjà en ligne ».
    func protectPublishedWorks() async throws -> WorkProtection
    func protectedWorks() async throws -> [ProtectedWork]
    /// La protection d'une de mes œuvres (la feuille « Ton œuvre est en ligne. »).
    func protection(contentID: String) async throws -> ProtectedWork
    /// Vérifier un fichier par son empreinte SHA-256 (calculée sur l'appareil).
    func checkFile(sha256: String) async throws -> FileCheck
}

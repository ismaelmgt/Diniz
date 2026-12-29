import Foundation

/// Un texte écrit par-dessus une photo, une vidéo ou un montage. Tout du long par défaut ; sinon de `start` à `end`
/// (en secondes). Sur une vidéo ou un montage, le serveur l'incruste ; sur une photo, celui de tout du long est
/// incrusté et celui qui n'apparaît qu'un temps est dessiné par l'app pendant qu'on la regarde.
public struct TextLayer: Equatable, Hashable, Sendable, Codable, Identifiable {
    public enum Style: String, CaseIterable, Identifiable, Sendable, Codable {
        /// L'italique des œuvres.
        case titre
        /// La police de l'interface.
        case simple
        /// Sur un fond plein, de la couleur choisie ; le texte prend le noir ou le blanc, le plus lisible.
        case bandeau

        public var id: String { rawValue }

        public var label: String {
            switch self {
            case .titre: String(localized: "Titre")
            case .simple: String(localized: "Simple")
            case .bandeau: String(localized: "Bandeau")
            }
        }
    }

    /// La police : vide, celle du style (« Titre » : l'italique des œuvres, sinon celle de l'interface).
    public enum Font: String, CaseIterable, Identifiable, Sendable, Codable {
        case auto = ""
        case titre, simple, machine, affiche, manuscrit, elegant, arrondi

        public var id: String { rawValue }

        public var label: String {
            switch self {
            case .auto: String(localized: "Auto")
            case .titre: String(localized: "Titre")
            case .simple: String(localized: "Simple")
            case .machine: String(localized: "Machine")
            case .affiche: String(localized: "Affiche")
            case .manuscrit: String(localized: "Manuscrit")
            case .elegant: String(localized: "Élégant")
            case .arrondi: String(localized: "Arrondi")
            }
        }

        /// Les polices qu'on choisit (« Auto » n'est jamais proposée).
        public static var choices: [Font] { allCases.filter { $0 != .auto } }
    }

    /// L'alignement des lignes.
    public enum Align: String, CaseIterable, Sendable, Codable {
        case center, left, right
    }

    public var id: UUID
    public var text: String
    public var style: Style
    public var font: Font
    public var align: Align
    /// « #RRGGBB ».
    public var color: String
    /// Centre du texte, en proportion de la largeur et de la hauteur de l'image.
    public var x: Double
    public var y: Double
    /// Taille des lettres, en proportion de la largeur de l'image.
    public var size: Double
    /// En degrés, dans le sens des aiguilles.
    public var rotation: Double
    public var start: Double
    /// 0 : jusqu'au bout.
    public var end: Double

    public init(
        id: UUID = UUID(), text: String, style: Style = .titre, color: String = "#FFFFFF", x: Double = 0.5,
        y: Double = 0.5, size: Double = 0.08, rotation: Double = 0, start: Double = 0, end: Double = 0,
        font: Font = .auto, align: Align = .center
    ) {
        self.id = id
        self.text = text
        self.style = style
        self.font = font
        self.align = align
        self.color = color
        self.x = x
        self.y = y
        self.size = size
        self.rotation = rotation
        self.start = start
        self.end = end
    }

    private enum CodingKeys: String, CodingKey {
        case id, text, style, font, align, color, x, y, size, rotation, start, end
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(UUID.self, forKey: .id)
        text = try c.decode(String.self, forKey: .text)
        style = try c.decode(Style.self, forKey: .style)
        font = try c.decodeIfPresent(Font.self, forKey: .font) ?? .auto
        align = try c.decodeIfPresent(Align.self, forKey: .align) ?? .center
        color = try c.decode(String.self, forKey: .color)
        x = try c.decode(Double.self, forKey: .x)
        y = try c.decode(Double.self, forKey: .y)
        size = try c.decode(Double.self, forKey: .size)
        rotation = try c.decode(Double.self, forKey: .rotation)
        start = try c.decode(Double.self, forKey: .start)
        end = try c.decode(Double.self, forKey: .end)
    }

    /// La police qui le dessine.
    public var fontKey: Font { font != .auto ? font : (style == .titre ? .titre : .simple) }

    /// Sur un fond plein (« Bandeau »).
    public var hasBackground: Bool { style == .bandeau }

    /// Affiché tout du long (ni début ni fin choisis).
    public var isLasting: Bool { start == 0 && end == 0 }

    /// Visible à cet instant (en secondes depuis le début).
    public func isVisible(at time: Double) -> Bool {
        time >= start && (end == 0 || time < end)
    }
}

/// Une seule vidéo, montée sur des pistes : la piste Vidéo (les prises, dans l'ordre), ce qui passe par-dessus, la
/// piste Texte et le son posé. Toujours vertical (9:16) ; une prise qui ne l'est pas est montrée entière.
public struct Montage: Equatable, Sendable {
    /// Une prise de la piste Vidéo. Une même prise coupée en deux donne deux prises.
    public struct Clip: Equatable, Sendable, Identifiable {
        public var id: UUID
        public var uploadID: String
        public var edit: MediaEdit
        /// Une photo : combien de secondes elle dure.
        public var photoDuration: Double

        public init(id: UUID = UUID(), uploadID: String, edit: MediaEdit = MediaEdit(), photoDuration: Double = Montage.photoDuration) {
            self.id = id
            self.uploadID = uploadID
            self.edit = edit
            self.photoDuration = photoDuration
        }
    }

    /// Une photo ou une vidéo posée par-dessus, de `start` à `end`.
    public struct Layer: Equatable, Sendable, Identifiable {
        public var id: UUID
        public var uploadID: String
        public var edit: MediaEdit
        public var start: Double
        public var end: Double
        /// Centre, en proportion du cadre ; largeur, en proportion de la largeur du cadre.
        public var x: Double
        public var y: Double
        public var width: Double
        /// En degrés, dans le sens des aiguilles.
        public var rotation: Double

        public init(
            id: UUID = UUID(), uploadID: String, edit: MediaEdit = MediaEdit(), start: Double, end: Double,
            x: Double = 0.5, y: Double = 0.3, width: Double = 0.4, rotation: Double = 0
        ) {
            self.id = id
            self.uploadID = uploadID
            self.edit = edit
            self.start = start
            self.end = end
            self.x = x
            self.y = y
            self.width = width
            self.rotation = rotation
        }
    }

    /// Un morceau de son posé : le passage d'un fichier son (`offset`, `length` ; 0 : jusqu'au bout), à `start`.
    /// Couper aux ciseaux donne deux morceaux du même fichier.
    public struct Sound: Equatable, Sendable, Identifiable {
        public var id: UUID
        /// L'envoi du son ; vide : un morceau de la bibliothèque libre (`trackID`) ou un son repris (`soundID`).
        public var uploadID: String
        public var trackID: String
        public var soundID: String
        public var start: Double
        public var offset: Double
        public var length: Double
        public var volume: Int
        public var fadeIn: Double
        public var fadeOut: Double
        /// La piste Son où il est posé (le mixeur règle chaque piste).
        public var lane: Int

        public init(
            id: UUID = UUID(), uploadID: String = "", trackID: String = "", soundID: String = "", start: Double, offset: Double = 0,
            length: Double = 0, volume: Int = 100, fadeIn: Double = 0, fadeOut: Double = 0, lane: Int = 0
        ) {
            self.lane = lane
            self.id = id
            self.uploadID = uploadID
            self.trackID = trackID
            self.soundID = soundID
            self.start = start
            self.offset = offset
            self.length = length
            self.volume = volume
            self.fadeIn = fadeIn
            self.fadeOut = fadeOut
        }
    }

    /// Une piste Son, telle que le mixeur la règle. « Seule » n'est qu'un réglage d'écoute : il n'est pas gardé.
    public struct SoundLane: Equatable, Sendable {
        /// Le volume de toute la piste, de 0 à 100, en plus de celui de chaque morceau.
        public var volume: Int
        /// Muette : on ne l'entend plus, ni à l'écoute ni à la sortie.
        public var muted: Bool
        /// Elle baisse d'elle-même quand une autre piste, ou le son des prises, se fait entendre (la musique sous la voix).
        public var ducked: Bool

        public init(volume: Int = 100, muted: Bool = false, ducked: Bool = false) {
            self.volume = volume
            self.muted = muted
            self.ducked = ducked
        }
    }

    /// Huit pistes Son au plus, comme le serveur.
    public static let soundLanes = 8

    /// Une photo dure trois secondes par défaut.
    public static let photoDuration = 3.0

    public var clips: [Clip]
    public var layers: [Layer]
    public var texts: [TextLayer]
    /// Quand le son posé commence, en secondes du montage.
    public var soundStart: Double
    public var soundVolume: Int
    /// Fondus d'entrée et de sortie du son posé, en secondes.
    public var soundFadeIn: Double
    public var soundFadeOut: Double
    /// Les pistes Son ; vide : le son du brouillon, réglé par `sound…`.
    public var sounds: [Sound]
    /// Le mixeur : les réglages de chaque piste Son, par numéro.
    public var lanes: [SoundLane]
    /// Le mixeur pour le son des prises (la vidéo) : volume, muet, ou baissé sous les pistes Son.
    public var clipLane: SoundLane

    public init(
        clips: [Clip] = [], layers: [Layer] = [], texts: [TextLayer] = [], soundStart: Double = 0, soundVolume: Int = 100,
        soundFadeIn: Double = 0, soundFadeOut: Double = 0, sounds: [Sound] = [], lanes: [SoundLane] = [],
        clipLane: SoundLane = SoundLane()
    ) {
        self.lanes = lanes
        self.clipLane = clipLane
        self.sounds = sounds
        self.clips = clips
        self.layers = layers
        self.texts = texts
        self.soundStart = soundStart
        self.soundVolume = soundVolume
        self.soundFadeIn = soundFadeIn
        self.soundFadeOut = soundFadeOut
    }

    /// Sans prise : pas de montage (un carrousel).
    public var isEmpty: Bool { clips.isEmpty }
}

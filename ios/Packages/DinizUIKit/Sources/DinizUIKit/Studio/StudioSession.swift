import AVFoundation
import DinizDomain
import ImageIO
import Observation
import PhotosUI
import SwiftUI
import UIKit
import UniformTypeIdentifiers

/// Un média de la publication en cours : son aperçu sur le téléphone, l'envoi de son original, ses retouches.
@MainActor
@Observable
final class StudioItem: Identifiable {
    enum Kind { case photo, video }

    let id = UUID()
    let kind: Kind
    /// Aperçu droit (sens de la prise de vue appliqué), 2 048 px au plus.
    var preview: UIImage?
    /// Vidéo : le fichier local (ou l'original sur le serveur pour un brouillon rouvert).
    let videoURL: URL?
    let size: CGSize
    let duration: Double
    /// L'envoi de l'original ; vide le temps que le serveur le déclare.
    var uploadID: String
    var edit: MediaEdit

    init(kind: Kind, preview: UIImage?, videoURL: URL?, size: CGSize, duration: Double, uploadID: String = "", edit: MediaEdit = MediaEdit()) {
        self.kind = kind
        self.preview = preview
        self.videoURL = videoURL
        self.size = size
        self.duration = duration
        self.uploadID = uploadID
        self.edit = edit
    }

    var isVideo: Bool { kind == .video }
}

/// Le son de la publication : un passage posé sur les photos, ou le morceau entier publié seul.
struct StudioSound: Equatable {
    var name: String
    var duration: Double
    var uploadID: String
    var localURL: URL?
    /// Un morceau de la bibliothèque libre (rien à envoyer : le serveur l'a déjà) ; vide : un fichier envoyé.
    var trackID = ""
    var remoteURL: URL?
    /// La licence d'un morceau de la bibliothèque (« Domaine public », « CC BY »…) ; vide : un fichier à moi.
    var license = ""
    /// Un son repris sur DINIZ (rien à envoyer : le serveur l'a) ; vide sinon.
    var soundID = ""

    /// Ce qu'on écoute : le fichier sur le téléphone, ou le morceau chez sa source.
    var playableURL: URL? { localURL ?? remoteURL }

    /// Prêt pour le serveur : envoyé, ou pris dans la bibliothèque.
    var isDeclared: Bool { !uploadID.isEmpty || !trackID.isEmpty || !soundID.isEmpty }

    /// Un fichier à moi (ni un morceau de la bibliothèque, ni un son repris).
    var isMine: Bool { trackID.isEmpty && soundID.isEmpty }
}

/// Une prise de la piste Vidéo du montage : un média de la publication, avec sa coupe et sa vitesse à elle (une même
/// prise coupée en deux donne deux prises).
struct StudioClip: Identifiable, Equatable {
    let id = UUID()
    let itemID: UUID
    var edit: MediaEdit
    var photoDuration: Double = Montage.photoDuration
}

/// Une photo ou une vidéo posée par-dessus le montage, de `start` à `end`.
struct StudioLayer: Identifiable, Equatable {
    let id = UUID()
    let itemID: UUID
    var start: Double
    var end: Double
    var x = 0.5
    var y = 0.3
    var width = 0.4
    /// En degrés, dans le sens des aiguilles.
    var rotation = 0.0
}

/// Un morceau de son posé sur le montage : le passage d'un fichier son (`offset`, `length`), à `start` (secondes du
/// montage). Couper aux ciseaux donne deux morceaux du même fichier ; la piste reste.
struct StudioSoundPiece: Identifiable, Equatable {
    var id = UUID()
    let fileID: UUID
    var start: Double
    var offset = 0.0
    var length: Double
    var volume = 100
    var fadeIn = 0.0
    var fadeOut = 0.0
    /// La piste Son où il est posé : le mixeur règle chaque piste (volume, muet, baisse sous les autres).
    var lane = 0
    /// Les fondus choisis à la main ; ceux qu'on entend (`fadeIn`, `fadeOut`) peuvent être plus longs, quand le morceau
    /// en croise un autre sur sa piste. Séparés, ils reviennent à ceux-là. `nil` : ceux qu'il avait en s'ouvrant.
    var chosenFadeIn: Double?
    var chosenFadeOut: Double?

    var end: Double { start + length }
}

/// La publication en cours de création : le brouillon (gardé sur le serveur) et ce que le téléphone en montre.
@MainActor
@Observable
final class StudioSession {
    let center: DinizPublicationCenter
    var draft: PublicationDraft
    /// Une suite dans l'infini : pas de texte, son art au choix ; seul l'auteur continue son œuvre.
    var reply: StudioReply?
    var items: [StudioItem] = []
    var selectedIndex = 0
    var sound: StudioSound?
    var isLoading = false
    var message: String?
    /// Médias choisis dans la galerie (leur identifiant) : rechoisir ne recharge pas.
    var loaded: [String: StudioItem] = [:]
    private(set) var captured: [StudioItem] = []
    private var saveTask: Task<Void, Never>?
    private var isSaving = false
    private var saveAgain = false
    /// Un changement attend son enregistrement (le court délai de `scheduleSave` n'est pas écoulé).
    private var savePending = false
    /// Le studio est fermé : plus aucun enregistrement ne se programme.
    private var isClosed = false
    /// Les conflits de suite d'un même enregistrement (un autre appareil qui écrit aussi) : au-delà, on s'arrête.
    private static let maxConflicts = 3
    /// Une seule vidéo montée sur des pistes, plutôt qu'un carrousel.
    var isMontage = false
    var clips: [StudioClip] = []
    var layers: [StudioLayer] = []
    var montageTexts: [TextLayer] = []
    var soundStart = 0.0
    var soundVolume = 100
    var soundFadeIn = 0.0
    var soundFadeOut = 0.0
    /// Les fichiers son du montage (envoyés au serveur), et les morceaux posés sur ses pistes Son.
    var soundFiles: [UUID: StudioSound] = [:]
    var sounds: [StudioSoundPiece] = []
    /// Le mixeur : les réglages de chaque piste Son, par numéro (une piste absente : 100 %, entendue).
    var soundLanes: [Montage.SoundLane] = []
    /// Le son des prises (la vidéo) dans le mixeur : sa ligne, comme une piste Son.
    var clipLane = Montage.SoundLane()
    /// « S » sur la ligne du son de la vidéo : le numéro qui la désigne pour « Seule ».
    static let videoLane = -1
    /// Des pistes Son seules, sans prise : la musique des photos (jouée en boucle) ou un morceau publié seul, mêlés en un
    /// son de `mixLength` secondes, réglées à la seconde près.
    var mixLength = 30.0
    /// La durée a été raccourcie exprès (outil Durée) : elle ne suit plus la fin du son le plus long.
    var mixLengthPinned = false
    /// Annuler / Rétablir dans le montage : l'état d'avant chaque geste.
    private(set) var undoStack: [MontageSnapshot] = []
    private(set) var redoStack: [MontageSnapshot] = []
    /// L'ordre des médias choisis dans la galerie : revenir aux médias les retrouve cochés, le montage reste entier.
    var pickOrder: [String] = []

    static let maxMedia = 10

    init(center: DinizPublicationCenter, draft: PublicationDraft = PublicationDraft()) {
        self.center = center
        self.draft = draft
    }

    var selected: StudioItem? { items.indices.contains(selectedIndex) ? items[selectedIndex] : items.first }
    var isTrack: Bool { draft.habillage != nil }
    /// Les sons repris sur DINIZ que porte la publication : leur crédit est posé d'office (C12).
    var reusedSoundCredits: [String] {
        var lines = Set<String>()
        for piece in sounds { if let file = soundFiles[piece.fileID], !file.soundID.isEmpty { lines.insert("♪ " + file.name) } }
        if let sound, !sound.soundID.isEmpty { lines.insert("♪ " + sound.name) }
        return lines.sorted()
    }
    /// « Utiliser ce son » : la publication part d'un son repris (C20).
    var isUsingSound = false
    /// Rien de choisi ni d'écrit : ni média, ni son, ni texte, ni page.
    var isBlank: Bool {
        items.isEmpty && sound == nil && sounds.isEmpty && draft.page == nil && draft.habillage == nil
            && draft.text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }
    /// Tous les originaux ont été déclarés au serveur, et aucun n'a échoué pour de bon : le brouillon peut partir.
    var isDeclared: Bool {
        items.allSatisfy { !$0.uploadID.isEmpty } && (draft.habillage == nil || sound?.uploadID.isEmpty == false || hasSoundMix)
            && sounds.allSatisfy { soundFiles[$0.fileID]?.isDeclared == true }
            && !hasFailedUpload
    }

    /// Pourquoi l'envoi de cet original a échoué pour de bon (refusé, arrivé abîmé) ; `nil` tant qu'il part ou s'il
    /// est arrivé. Il ne repartira pas : il faut le remplacer.
    func uploadFailure(_ uploadID: String) -> String? {
        uploadID.isEmpty ? nil : center.uploads.failure(uploadID)
    }

    /// Un original de la publication (un média, le son, un son des pistes) a échoué pour de bon : le serveur refuserait
    /// de la publier.
    var hasFailedUpload: Bool {
        items.contains { uploadFailure($0.uploadID) != nil }
            || (sound.map { $0.isMine && uploadFailure($0.uploadID) != nil } ?? false)
            || sounds.contains { piece in soundFiles[piece.fileID].map { $0.isMine && uploadFailure($0.uploadID) != nil } ?? false }
    }

    /// Des pistes Son seules (sans prise vidéo) : la musique des photos, ou un morceau monté.
    var hasSoundMix: Bool { !isMontage && !sounds.isEmpty }

    /// La plus longue durée des pistes Son seules : une boucle d'une minute sur des photos, un quart d'heure pour un
    /// morceau publié seul.
    var mixMaxLength: Double { isTrack ? 900 : Self.passageSeconds }

    /// La place pour poser un son : la durée du montage vidéo ; la durée choisie pour la musique des photos ; jusqu'à un
    /// quart d'heure pour un morceau (il dure jusqu'à la fin de son dernier son).
    var timelineLength: Double { isMontage ? montageDuration : isTrack ? mixMaxLength : mixLength }


    /// « Titre » ou « Titre + 2 » : ce que montrent la pastille et la ligne Son.
    var mixLabel: String {
        let names = sounds.map { soundName($0) }
        let distinct = names.reduce(into: [String]()) { if !$0.contains($1) { $0.append($1) } }
        guard let first = distinct.first else { return "" }
        let license = sounds.first.flatMap { soundFiles[$0.fileID]?.license } ?? ""
        let head = distinct.count > 1 ? "\(first) + \(distinct.count - 1)" : first
        return license.isEmpty ? head : "\(head) · \(license)"
    }

    /// Commencer des pistes Son seules avec un morceau de la bibliothèque, posé au début : la durée suit le morceau
    /// (30 s au plus sur des photos, on la règle ensuite à la seconde près).
    func startSoundMix(with track: LibraryTrack) {
        clearSoundMix()
        let heard = track.duration > 0 ? track.duration : 30
        mixLength = min(heard, isTrack ? mixMaxLength : 30)
        let piece = addLibrarySound(track, at: 0)
        if let index = sounds.firstIndex(where: { $0.id == piece.id }) { sounds[index].length = min(heard, mixLength) }
        undoStack.removeAll()
        redoStack.removeAll()
        scheduleSave()
    }

    /// Commencer des pistes Son seules avec un de mes fichiers (envoyé en entier) : la durée suit le fichier.
    func startSoundMix(with file: URL) async {
        clearSoundMix()
        mixLength = mixMaxLength
        guard let piece = await addMontageSound(from: file, at: 0) else { return }
        let heard = soundFileDuration(piece)
        mixLength = min(heard > 0 ? heard : 30, isTrack ? mixMaxLength : 30)
        if let index = sounds.firstIndex(where: { $0.id == piece.id }) { sounds[index].length = min(sounds[index].length, mixLength) }
        undoStack.removeAll()
        redoStack.removeAll()
        scheduleSave()
    }

    /// Commencer des pistes Son seules avec un son repris sur DINIZ (« Utiliser ce son ») : posé au début, son nom reste
    /// sur l'œuvre.
    func startSoundMix(with sound: DinizSound) {
        clearSoundMix()
        let fileID = UUID()
        soundFiles[fileID] = StudioSound(
            name: sound.name, duration: sound.duration, uploadID: "", localURL: nil, remoteURL: sound.url,
            license: sound.authorHandle.isEmpty ? "" : "@\(sound.authorHandle)", soundID: sound.id
        )
        let heard = sound.duration > 0 ? sound.duration : 30
        mixLength = min(heard, mixMaxLength)
        sounds = [StudioSoundPiece(fileID: fileID, start: 0, length: min(heard, mixLength))]
        if let url = sound.url { keepNearby(fileID, from: url) }
        scheduleSave()
    }

    /// Un son repris sur DINIZ posé à `start` sur une piste (ou en couche d'un morceau) : rien à envoyer, son nom reste.
    func addReusedSound(_ card: SoundCard, at start: Double) -> StudioSoundPiece {
        let fileID = soundFiles.first { $0.value.soundID == card.id }?.key ?? UUID()
        soundFiles[fileID] = StudioSound(
            name: card.name, duration: card.duration, uploadID: "", localURL: soundFiles[fileID]?.localURL, remoteURL: card.url,
            license: "@\(card.authorHandle)", soundID: card.id
        )
        if let url = card.url { keepNearby(fileID, from: url) }
        let heard = card.duration > 0 ? card.duration : timelineLength
        var piece = StudioSoundPiece(fileID: fileID, start: start, length: max(min(heard, timelineLength - start), 0.5))
        // Sur la première piste libre à cet endroit (règle : pas de chevauchement imprévu sur une piste).
        piece.lane = freeLane(from: piece.start, to: piece.end)
        checkpoint()
        sounds.append(piece)
        scheduleSave()
        return piece
    }

    /// Le son sera à moi (il naît avec l'œuvre, je le nomme, je dis s'il est ouvert) : des pistes faites d'au moins un
    /// fichier à moi, sans son repris (une reprise garde le nom de son auteur).
    var ownsSound: Bool {
        let files = sounds.compactMap { soundFiles[$0.fileID] }
        return hasSoundMix && files.contains { $0.isMine } && files.allSatisfy { $0.soundID.isEmpty }
    }

    /// Retirer les pistes Son seules (et l'ancien son unique).
    func clearSoundMix() {
        removeSound()
        sounds = []
        soundFiles = [:]
    }

    // MARK: - Rouvrir un brouillon

    /// Un brouillon gardé sur le serveur (celui-ci ou un autre appareil) : ses originaux sont relus pour l'aperçu.
    func reopen() async {
        isLoading = true
        defer { isLoading = false }
        items = []
        for ref in draft.media {
            if ref.kind == "video", let url = ref.url {
                let asset = AVURLAsset(url: url)
                let facts = await Self.videoFacts(asset)
                items.append(StudioItem(kind: .video, preview: facts.poster, videoURL: url, size: facts.size, duration: facts.duration, uploadID: ref.uploadID, edit: ref.edit))
            } else if let url = ref.url, let (data, _) = try? await URLSession.shared.data(from: url), let image = Self.upright(data) {
                items.append(StudioItem(kind: .photo, preview: image, videoURL: nil, size: image.size, duration: 0, uploadID: ref.uploadID, edit: ref.edit))
            } else {
                items.append(StudioItem(kind: .photo, preview: nil, videoURL: nil, size: CGSize(width: 4, height: 5), duration: 0, uploadID: ref.uploadID, edit: ref.edit))
            }
        }
        if !draft.soundUploadID.isEmpty {
            sound = StudioSound(name: String(localized: "Son choisi"), duration: 0, uploadID: draft.soundUploadID, localURL: nil)
        } else if !draft.soundTrackID.isEmpty {
            sound = StudioSound(name: String(localized: "Morceau libre"), duration: 0, uploadID: "", localURL: nil, trackID: draft.soundTrackID)
        }
        let montage = draft.montage
        // Un montage, ou des pistes Son seules (la musique de photos) : rouvert, on retrouve tout.
        if !montage.isEmpty || !montage.sounds.isEmpty {
            let byUpload = Dictionary(items.map { ($0.uploadID, $0) }, uniquingKeysWith: { first, _ in first })
            clips = montage.clips.compactMap { clip in
                byUpload[clip.uploadID].map { StudioClip(itemID: $0.id, edit: clip.edit, photoDuration: clip.photoDuration) }
            }
            layers = montage.layers.compactMap { layer in
                byUpload[layer.uploadID].map {
                    StudioLayer(
                        itemID: $0.id, start: layer.start, end: layer.end, x: layer.x, y: layer.y, width: layer.width,
                        rotation: layer.rotation
                    )
                }
            }
            montageTexts = montage.texts
            var files: [String: UUID] = [:]
            soundFiles = [:]
            sounds = montage.sounds.map { piece in
                let key = !piece.soundID.isEmpty ? "s:\(piece.soundID)" : piece.trackID.isEmpty ? piece.uploadID : "t:\(piece.trackID)"
                let fileID = files[key] ?? UUID()
                if files[key] == nil {
                    files[key] = fileID
                    let name = !piece.soundID.isEmpty ? String(localized: "Son repris") : piece.trackID.isEmpty ? String(localized: "Son") : String(localized: "Morceau libre")
                    soundFiles[fileID] = StudioSound(
                        name: name, duration: 0, uploadID: piece.uploadID, localURL: nil, trackID: piece.trackID, soundID: piece.soundID
                    )
                    // Un son envoyé : là où le serveur le garde, pour l'écouter et lire son onde.
                    if piece.trackID.isEmpty, piece.soundID.isEmpty, let url = draft.soundFileURLs[piece.uploadID] {
                        soundFiles[fileID]?.remoteURL = url
                        keepNearby(fileID, from: url)
                    }
                }
                return StudioSoundPiece(
                    fileID: fileID, start: piece.start, offset: piece.offset, length: piece.length, volume: piece.volume,
                    fadeIn: piece.fadeIn, fadeOut: piece.fadeOut, lane: min(max(piece.lane, 0), Montage.soundLanes - 1)
                )
            }
            soundLanes = montage.lanes
            clipLane = montage.clipLane
            // Un brouillon d'avant le mixeur : tous ses morceaux sur la piste 1, même ceux qui se chevauchent. Ils sont
            // rangés une fois sur des pistes distinctes, pour qu'un chevauchement ne devienne pas un fondu croisé.
            if montage.lanes.isEmpty, sounds.allSatisfy({ $0.lane == 0 }) {
                let order = sounds.indices.sorted { sounds[$0].start < sounds[$1].start }
                var ends: [Double] = []
                for index in order {
                    if let free = ends.firstIndex(where: { $0 <= sounds[index].start + 0.01 }), free < Montage.soundLanes {
                        sounds[index].lane = free
                        ends[free] = sounds[index].end
                    } else {
                        sounds[index].lane = min(ends.count, Montage.soundLanes - 1)
                        ends.append(sounds[index].end)
                    }
                }
            }
            // Un brouillon d'une version d'avant la règle : une piste ne joue jamais plus de deux morceaux à la fois.
            settleLanes()
            soundStart = montage.soundStart
            soundVolume = montage.soundVolume
            soundFadeIn = montage.soundFadeIn
            soundFadeOut = montage.soundFadeOut
            isMontage = !clips.isEmpty
            if clips.isEmpty, !sounds.isEmpty { mixLength = draft.soundLength }
            adoptDraftSound()
        }
    }

    // MARK: - Montage

    /// L'état du montage, pour Annuler / Rétablir.
    struct MontageSnapshot: Equatable {
        var clips: [StudioClip]
        var layers: [StudioLayer]
        var texts: [TextLayer]
        var soundStart: Double
        var soundVolume: Int
        var soundFadeIn: Double
        var soundFadeOut: Double
        var sounds: [StudioSoundPiece]
        var mixLength: Double
        var soundLanes: [Montage.SoundLane] = []
        var clipLane = Montage.SoundLane()
    }

    var montageSnapshot: MontageSnapshot {
        get {
            MontageSnapshot(
                clips: clips, layers: layers, texts: montageTexts, soundStart: soundStart, soundVolume: soundVolume,
                soundFadeIn: soundFadeIn, soundFadeOut: soundFadeOut, sounds: sounds, mixLength: mixLength, soundLanes: soundLanes,
                clipLane: clipLane
            )
        }
        set {
            clips = newValue.clips
            layers = newValue.layers
            montageTexts = newValue.texts
            soundStart = newValue.soundStart
            soundVolume = newValue.soundVolume
            soundFadeIn = newValue.soundFadeIn
            soundFadeOut = newValue.soundFadeOut
            sounds = newValue.sounds
            mixLength = newValue.mixLength
            soundLanes = newValue.soundLanes
            clipLane = newValue.clipLane
        }
    }

    /// Avant chaque geste qui change le montage : l'état d'avant part dans « Annuler ».
    func checkpoint() {
        let now = montageSnapshot
        guard undoStack.last != now else { return }
        undoStack.append(now)
        if undoStack.count > 60 { undoStack.removeFirst() }
        redoStack.removeAll()
    }

    func undo() {
        guard let previous = undoStack.popLast() else { return }
        redoStack.append(montageSnapshot)
        montageSnapshot = previous
        scheduleSave()
    }

    func redo() {
        guard let next = redoStack.popLast() else { return }
        undoStack.append(montageSnapshot)
        montageSnapshot = next
        scheduleSave()
    }

    func item(_ id: UUID) -> StudioItem? { items.first { $0.id == id } }

    // MARK: - Les règles du montage (planche M4)
    //
    // Les mêmes que le rendu du serveur (media/montage.py) : 30 images par seconde, les prises bout à bout, rien
    // au-delà de la fin du film. Ce qui est posé (élément par-dessus, texte) suit la prise sous son début.

    /// Les images par seconde du montage, comme au rendu.
    static let fps = 30.0
    /// Ce que le serveur accepte : au-delà, le montage serait refusé à la publication.
    static let maxClips = 30
    static let maxLayers = 20
    static let maxTexts = 50
    static let maxSounds = 40

    /// Un instant, calé sur l'image la plus proche.
    static func onFrame(_ time: Double) -> Double { (time * fps).rounded() / fps }

    /// Après un changement des prises (déplacée, rognée, ralentie, ajoutée, retirée) : chaque élément et chaque texte
    /// garde sa place dans la prise où il commençait ; puis rien ne dépasse le film. `before` : le montage d'avant.
    func settleMontage(from before: MontageSnapshot) {
        guard isMontage, montageIsLoaded else { return }
        // Ce qu'une règle a rogné ou retiré pendant le geste revient d'abord tel qu'au début du geste (un film raccourci
        // puis rallongé dans le même geste rend tout) ; ce qui a été ajouté depuis reste. Puis la règle 4 rogne.
        func restored<T: Identifiable & Equatable>(_ old: [T], _ now: [T], _ place: (inout T, T) -> Void) -> [T] where T.ID == UUID {
            let current = Dictionary(now.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
            let oldIDs = Set(old.map(\.id))
            return old.map { before in
                var item = current[before.id] ?? before
                place(&item, before)
                return item
            } + now.filter { !oldIDs.contains($0.id) }
        }
        // Les sons ne suivent pas les prises : ils reprennent leur place d'avant.
        sounds = restored(before.sounds, sounds) { $0.start = $1.start; $0.length = $1.length }
        // Des prises inchangées ne décalent rien.
        guard before.clips != clips else {
            layers = restored(before.layers, layers) { $0.start = $1.start; $0.end = $1.end }
            montageTexts = restored(before.texts, montageTexts) { $0.start = $1.start; $0.end = $1.end }
            fitMontageToFilm()
            return
        }
        /// Le nouveau début d'un élément qui commençait à `time` dans le montage d'avant.
        func follow(_ time: Double) -> Double {
            var start = 0.0
            for (index, clip) in before.clips.enumerated() {
                let length = duration(of: clip)
                if time < start + length || index == before.clips.count - 1 {
                    // La prise a disparu : l'élément reste où il était.
                    guard let now = clips.firstIndex(where: { $0.id == clip.id }) else { return time }
                    let offset = max(time - start, 0)
                    let kept = duration(of: clips[now])
                    // La prise a été coupée en deux (« Couper ici ») : ce qui était dans sa seconde moitié suit la
                    // nouvelle prise qui la continue, au lieu d'être tiré vers la fin de la première.
                    if offset >= kept, now + 1 < clips.count, clips[now + 1].itemID == clip.itemID,
                       !before.clips.contains(where: { $0.id == clips[now + 1].id }) {
                        return self.start(ofClip: now + 1) + min(offset - kept, max(duration(of: clips[now + 1]) - 1 / Self.fps, 0))
                    }
                    return self.start(ofClip: now) + min(offset, max(kept - 1 / Self.fps, 0))
                }
                start += length
            }
            return time
        }
        let currentLayers = Dictionary(layers.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
        let beforeLayerIDs = Set(before.layers.map(\.id))
        layers = before.layers.map { old in
            var layer = currentLayers[old.id] ?? old
            let shift = follow(old.start) - old.start
            layer.start = old.start + shift
            layer.end = old.end + shift
            return layer
        } + layers.filter { !beforeLayerIDs.contains($0.id) }
        let currentTexts = Dictionary(montageTexts.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
        let beforeTextIDs = Set(before.texts.map(\.id))
        montageTexts = before.texts.map { old in
            var text = currentTexts[old.id] ?? old
            let shift = follow(old.start) - old.start
            text.start = old.start + shift
            if old.end > 0 { text.end = old.end + shift }
            return text
        } + montageTexts.filter { !beforeTextIDs.contains($0.id) }
        fitMontageToFilm()
    }

    /// Toutes les prises sont là, avec leur durée : avant, la durée du film n'est pas encore connue et rien ne doit être
    /// rogné ni retiré (un brouillon qu'on rouvre charge ses vidéos un instant).
    var montageIsLoaded: Bool {
        clips.allSatisfy { clip in item(clip.itemID).map { !$0.isVideo || $0.duration > 0 } ?? false }
    }

    // MARK: - Les pistes Son et le mixeur (planches S1, S1b, S3 ; règles S4)

    /// Les réglages d'une piste ; une piste que le mixeur n'a pas touchée : 100 %, entendue, ne baisse pas.
    func lane(_ index: Int) -> Montage.SoundLane {
        soundLanes.indices.contains(index) ? soundLanes[index] : Montage.SoundLane()
    }

    /// Régler la ligne du son de la vidéo dans le mixeur.
    func setClipLane(_ change: (inout Montage.SoundLane) -> Void) {
        var settings = clipLane
        change(&settings)
        clipLane = settings
        scheduleSave()
    }

    /// Le montage a-t-il du son de prise (une vidéo) ? Sa ligne n'apparaît dans le mixeur que dans ce cas.
    var hasClipSound: Bool { isMontage && clips.contains { item($0.itemID)?.isVideo == true } }

    /// Ce qu'on entend du montage à `time`, comme à la sortie : les pistes Son passées au mixeur, et le son des prises
    /// passé par sa ligne (volume, muet, « Seule », et baissé sous les pistes Son qui ne baissent pas elles-mêmes).
    func heardMontage(at time: Double, solo: Int?) -> (pieces: [StudioSoundPiece], files: [UUID: StudioSound], rates: [UUID: Double]) {
        let clip = clipAudio()
        let tracksSpeak = sounds.contains { piece in
            let settings = lane(piece.lane)
            return piece.volume > 0 && time >= piece.start && time < piece.end && !settings.muted && !settings.ducked
                && (solo == nil || solo == piece.lane)
        }
        var factor = clipLane.muted || (solo != nil && solo != Self.videoLane) ? 0 : Double(clipLane.volume) / 100
        if clipLane.ducked, tracksSpeak { factor *= 0.25 }
        let pieces = clip.pieces.map { piece in
            var heard = piece
            heard.volume = Int((Double(piece.volume) * factor).rounded())
            return heard
        }
        let clipsSpeak = !clipLane.ducked && pieces.contains { time >= $0.start && time < $0.end && $0.volume > 0 }
        return (
            audibleSounds(at: time, solo: solo, clipsSpeak: clipsSpeak) + pieces,
            soundFiles.merging(clip.files) { kept, _ in kept }, clip.rates
        )
    }

    func setLane(_ index: Int, _ change: (inout Montage.SoundLane) -> Void) {
        guard (0..<Montage.soundLanes).contains(index) else { return }
        while soundLanes.count <= index { soundLanes.append(Montage.SoundLane()) }
        var settings = soundLanes[index]
        change(&settings)
        soundLanes[index] = settings
        scheduleSave()
    }

    /// La première piste où un morceau de `start` à `end` tient sans en chevaucher un autre ; la dernière sinon.
    func freeLane(from start: Double, to end: Double, ignoring id: UUID? = nil) -> Int {
        for lane in 0..<Montage.soundLanes {
            let busy = sounds.contains { $0.lane == lane && $0.id != id && $0.start < end && start < $0.end }
            if !busy { return lane }
        }
        return Montage.soundLanes - 1
    }

    /// Ce qu'on entend à cet instant, comme à la sortie : chaque morceau au volume de sa piste ; une piste muette se tait ;
    /// « Seule » (écoute seulement) fait taire les autres ; une piste qui baisse sous les autres descend au quart dès
    /// qu'une autre piste ou le son des prises se fait entendre.
    func audibleSounds(at time: Double, solo: Int?, clipsSpeak: Bool) -> [StudioSoundPiece] {
        let playing = sounds.filter { $0.volume > 0 && time >= $0.start && time < $0.end && !lane($0.lane).muted }
        let voices = clipsSpeak || playing.contains { !lane($0.lane).ducked }
        return sounds.map { piece in
            var heard = piece
            let settings = lane(piece.lane)
            var level = Double(piece.volume) * Double(settings.volume) / 100
            if settings.muted || (solo != nil && solo != piece.lane) { level = 0 }
            if settings.ducked, voices { level *= 0.25 }
            heard.volume = Int(level.rounded())
            return heard
        }
    }

    /// Le plus long fondu croisé permis entre deux morceaux voisins d'une piste : 10 s, et jamais plus de la moitié de
    /// l'un ou de l'autre. Ainsi une piste ne joue jamais plus de deux morceaux à la fois.
    static func crossfadeLimit(_ a: StudioSoundPiece, _ b: StudioSoundPiece) -> Double {
        min(10, a.length / 2, b.length / 2)
    }

    /// Un morceau tient sur la piste `lane` s'il n'y chevauche ses voisins que d'un fondu croisé permis (règle du son).
    func fits(_ piece: StudioSoundPiece, on lane: Int) -> Bool {
        sounds.allSatisfy { other in
            guard other.id != piece.id, other.lane == lane else { return true }
            let overlap = min(piece.end, other.end) - max(piece.start, other.start)
            return overlap <= Self.crossfadeLimit(piece, other) + 0.001
        }
    }

    /// Une piste joue un morceau à la fois, deux le temps d'un fondu croisé, jamais plus : un morceau posé ou glissé
    /// sur d'autres va sur la piste la plus proche où il tient ; s'il n'en reste aucune, il se cale juste après son
    /// voisin, en fondu croisé. `moved` : le morceau qu'on vient de bouger, c'est lui qui cède la place.
    func settleLanes(moved: UUID? = nil) {
        for _ in 0..<(sounds.count * 2 + 1) {
            guard let (kept, other) = firstClash(moved: moved), let index = sounds.firstIndex(where: { $0.id == other }),
                  let anchor = sounds.first(where: { $0.id == kept }) else { return }
            let piece = sounds[index]
            let lanes = (0..<Montage.soundLanes).filter { $0 != piece.lane }.sorted { abs($0 - piece.lane) < abs($1 - piece.lane) }
            if let lane = lanes.first(where: { fits(piece, on: $0) }) {
                sounds[index].lane = lane
            } else {
                sounds[index].start = Self.onFrame(max(anchor.end - Self.crossfadeLimit(anchor, piece), anchor.start))
            }
        }
    }

    /// Jusqu'où l'on peut tirer les bords d'un morceau sans couvrir ses voisins de piste plus que d'un fondu croisé :
    /// le début le plus tôt et la fin la plus tardive.
    func edgeBounds(_ piece: StudioSoundPiece) -> (earliestStart: Double, latestEnd: Double) {
        var earliest = 0.0
        var latest = Double.infinity
        for other in sounds where other.id != piece.id && other.lane == piece.lane {
            if other.start < piece.start {
                earliest = max(earliest, other.end - min(10, other.length / 2), 2 * other.end - piece.end)
            } else {
                latest = min(latest, other.start + min(10, other.length / 2), 2 * other.start - piece.start)
            }
        }
        return (earliest, latest)
    }

    /// Le premier chevauchement de trop sur une piste : (le morceau qui reste, celui qui doit céder).
    private func firstClash(moved: UUID?) -> (UUID, UUID)? {
        for lane in 0..<Montage.soundLanes {
            let row = sounds.filter { $0.lane == lane }.sorted { ($0.start, $0.end) < ($1.start, $1.end) }
            for (i, a) in row.enumerated() {
                for b in row[(i + 1)...] where b.start < a.end {
                    let overlap = min(a.end, b.end) - b.start
                    guard overlap > Self.crossfadeLimit(a, b) + 0.001 else { continue }
                    return b.id == moved || a.id != moved ? (a.id, b.id) : (b.id, a.id)
                }
            }
        }
        return nil
    }

    /// Deux morceaux d'une même piste qui se chevauchent se fondent l'un dans l'autre (fondu croisé, règle 7), et un
    /// fondu ne dépasse jamais la moitié de son morceau. Le croisement ne fait qu'allonger les fondus choisis à la main.
    func settleSoundFades() {
        settleLanes()
        for index in sounds.indices {
            if sounds[index].chosenFadeIn == nil { sounds[index].chosenFadeIn = sounds[index].fadeIn }
            if sounds[index].chosenFadeOut == nil { sounds[index].chosenFadeOut = sounds[index].fadeOut }
        }
        for index in sounds.indices {
            let piece = sounds[index]
            var fadeIn = piece.chosenFadeIn ?? 0
            var fadeOut = piece.chosenFadeOut ?? 0
            for other in sounds where other.id != piece.id && other.lane == piece.lane {
                if other.start < piece.start, other.end > piece.start { fadeIn = max(fadeIn, min(other.end, piece.end) - piece.start) }
                if other.start > piece.start, other.start < piece.end { fadeOut = max(fadeOut, piece.end - other.start) }
            }
            let half = piece.length / 2
            sounds[index].fadeIn = Self.onFrame(min(fadeIn, half, 10))
            sounds[index].fadeOut = Self.onFrame(min(fadeOut, half, 10))
        }
    }

    /// Un fondu choisi à la main (outil Volume et fondus, ou les poignées sur le morceau), puis les règles des fondus.
    func chooseFade(_ id: UUID, fadeIn: Double? = nil, fadeOut: Double? = nil) {
        guard let index = sounds.firstIndex(where: { $0.id == id }) else { return }
        if let fadeIn { sounds[index].chosenFadeIn = fadeIn; sounds[index].fadeIn = fadeIn }
        if let fadeOut { sounds[index].chosenFadeOut = fadeOut; sounds[index].fadeOut = fadeOut }
        settleSoundFades()
    }

    /// Le son des prises vidéo, comme au rendu (règle 9) : chaque prise est un morceau de son à sa place dans le film,
    /// à son volume, avec ses fondus et à sa vitesse. Joué avec les pistes Son pendant la lecture.
    func clipAudio() -> (pieces: [StudioSoundPiece], files: [UUID: StudioSound], rates: [UUID: Double]) {
        var pieces: [StudioSoundPiece] = []
        var files: [UUID: StudioSound] = [:]
        var rates: [UUID: Double] = [:]
        for (index, clip) in clips.enumerated() {
            guard let item = item(clip.itemID), item.isVideo, let url = item.videoURL, clip.edit.volume > 0 else { continue }
            files[item.id] = StudioSound(name: "", duration: item.duration, uploadID: "", localURL: url)
            pieces.append(StudioSoundPiece(
                id: clip.id, fileID: item.id, start: start(ofClip: index), offset: clip.edit.trimStart,
                length: duration(of: clip), volume: clip.edit.volume, fadeIn: clip.edit.fadeIn, fadeOut: clip.edit.fadeOut
            ))
            rates[clip.id] = clip.edit.speed
        }
        return (pieces, files, rates)
    }

    /// Rien ne dépasse le film, et tout tombe sur une image : ce qui finit après la dernière prise est rogné, ce qui
    /// commence après est retiré (« Annuler » le rend). Les pistes Son seules (musique des photos) n'ont pas de film.
    func fitMontageToFilm() {
        guard isMontage, !clips.isEmpty, montageIsLoaded else { return }
        let total = Self.onFrame(montageDuration)
        let frame = 1 / Self.fps
        layers = layers.compactMap { old in
            var layer = old
            layer.start = Self.onFrame(max(layer.start, 0))
            layer.end = Self.onFrame(min(layer.end, total))
            return layer.start < total - frame / 2 && layer.end > layer.start ? layer : nil
        }
        montageTexts = montageTexts.compactMap { old in
            var text = old
            text.start = Self.onFrame(max(text.start, 0))
            if text.end > 0 { text.end = Self.onFrame(min(text.end, total)) }
            guard text.start < total - frame / 2, text.end == 0 || text.end > text.start else { return nil }
            return text
        }
        sounds = sounds.compactMap { old in
            var piece = old
            piece.start = Self.onFrame(max(piece.start, 0))
            piece.length = Self.onFrame(min(piece.length, total - piece.start))
            return piece.start < total - frame / 2 && piece.length > 0 ? piece : nil
        }
    }

    /// La durée d'une prise dans le montage : une photo, le temps choisi ; une vidéo, le passage gardé à sa vitesse.
    func duration(of clip: StudioClip) -> Double {
        guard let item = item(clip.itemID), item.isVideo else { return clip.photoDuration }
        let end = clip.edit.trimEnd > 0 ? clip.edit.trimEnd : item.duration
        return max((end - clip.edit.trimStart) / clip.edit.speed, 0.1)
    }

    var montageDuration: Double { clips.reduce(0) { $0 + duration(of: $1) } }

    /// Quand commence la prise `index`, en secondes du montage.
    func start(ofClip index: Int) -> Double { clips.prefix(index).reduce(0) { $0 + duration(of: $1) } }

    /// La prise sous cet instant, et l'instant dans cette prise.
    func clip(at time: Double) -> (index: Int, local: Double)? {
        var start = 0.0
        for (index, clip) in clips.enumerated() {
            let length = duration(of: clip)
            if time < start + length || index == clips.count - 1 { return (index, min(max(time - start, 0), length)) }
            start += length
        }
        return nil
    }

    /// Passer en montage : chaque média devient une prise, dans l'ordre (les retouches suivent).
    func startMontage() {
        if clips.isEmpty { clips = items.map { StudioClip(itemID: $0.id, edit: $0.edit) } }
        isMontage = true
        syncMontage()
        adoptDraftSound()
        scheduleSave()
    }

    /// Le son choisi avant le montage devient un morceau de sa piste Son (une seule façon de poser un son).
    private func adoptDraftSound() {
        guard isMontage, sounds.isEmpty, let sound, sound.isDeclared else { return }
        let fileID = UUID()
        soundFiles[fileID] = sound
        let length = max(min(sound.duration > 0 ? sound.duration : montageDuration, montageDuration - soundStart), 0.5)
        sounds = [
            StudioSoundPiece(
                fileID: fileID, start: soundStart, offset: sound.trackID.isEmpty ? 0 : draft.soundStart, length: length,
                volume: soundVolume, fadeIn: soundFadeIn, fadeOut: soundFadeOut
            ),
        ]
        self.sound = nil
        draft.soundUploadID = ""
        draft.soundTrackID = ""
    }

    /// Un morceau de la bibliothèque libre posé à `start` sur une piste Son : rien à envoyer.
    func addLibrarySound(_ track: LibraryTrack, at start: Double) -> StudioSoundPiece {
        let fileID = soundFiles.first { $0.value.trackID == track.id }?.key ?? UUID()
        soundFiles[fileID] = StudioSound(
            name: track.title, duration: track.duration, uploadID: "", localURL: nil, trackID: track.id, remoteURL: track.url,
            license: track.licenseLabel
        )
        if let url = track.url { keepNearby(fileID, from: url) }
        let heard = track.duration > 0 ? track.duration : timelineLength
        var piece = StudioSoundPiece(fileID: fileID, start: start, length: max(min(heard, timelineLength - start), 0.5))
        // Sur la première piste libre à cet endroit (règle : pas de chevauchement imprévu sur une piste).
        piece.lane = freeLane(from: piece.start, to: piece.end)
        checkpoint()
        sounds.append(piece)
        scheduleSave()
        return piece
    }

    /// Un passage joué en boucle sur des photos : une minute au plus.
    static let passageSeconds = 60.0

    /// Un son ajouté au montage : préparé, envoyé, posé à `start` sur une piste Son (une nouvelle s'il le faut).
    func addMontageSound(from picked: URL, at start: Double) async -> StudioSoundPiece? {
        guard let (file, data) = await prepareSound(from: picked, passage: false) else { return nil }
        let fileID = UUID()
        soundFiles[fileID] = file
        var piece = StudioSoundPiece(fileID: fileID, start: start, length: max(min(file.duration, timelineLength - start), 0.5))
        // Sur la première piste libre à cet endroit (règle : pas de chevauchement imprévu sur une piste).
        piece.lane = freeLane(from: piece.start, to: piece.end)
        checkpoint()
        sounds.append(piece)
        do {
            let id = try await center.uploads.enqueue(data: data, mime: "audio/mp4")
            soundFiles[fileID]?.uploadID = id
            scheduleSave()
        } catch DinizFailure.rejected(let reason) {
            message = reason
            sounds.removeAll { $0.fileID == fileID }
        } catch {
            message = String(localized: "Le son n'a pas pu être envoyé.")
            sounds.removeAll { $0.fileID == fileID }
        }
        return piece
    }

    /// Un morceau de la bibliothèque, gardé sur le téléphone le temps de la création : il se lit et se cale sans attendre
    /// le réseau (le serveur, lui, le reprend chez sa source).
    private func keepNearby(_ fileID: UUID, from url: URL) {
        guard soundFiles[fileID]?.localURL == nil else { return }
        Task {
            guard let (downloaded, _) = try? await URLSession.shared.download(from: url) else { return }
            let kept = FileManager.default.temporaryDirectory
                .appendingPathComponent("morceau-\(UUID().uuidString).\(url.pathExtension.isEmpty ? "mp3" : url.pathExtension)")
            guard (try? FileManager.default.moveItem(at: downloaded, to: kept)) != nil else { return }
            soundFiles[fileID]?.localURL = kept
            // Un son rouvert ne disait pas sa durée : le fichier, lui, la donne.
            if soundFiles[fileID]?.duration == 0, let length = try? await AVURLAsset(url: kept).load(.duration).seconds, length.isFinite {
                soundFiles[fileID]?.duration = length
            }
        }
    }

    /// Le nom affiché d'un morceau de son.
    func soundName(_ piece: StudioSoundPiece) -> String { soundFiles[piece.fileID]?.name ?? String(localized: "Son") }

    /// La durée du fichier d'un morceau (0 : inconnue).
    func soundFileDuration(_ piece: StudioSoundPiece) -> Double { soundFiles[piece.fileID]?.duration ?? 0 }

    func stopMontage() {
        isMontage = false
        scheduleSave()
    }

    /// Les médias ont changé (choix dans la galerie) : un média nouveau devient une prise à la fin ; une prise ou un
    /// élément dont le média a disparu s'en va.
    func syncMontage() {
        guard isMontage else { return }
        let present = Set(items.map(\.id))
        clips.removeAll { !present.contains($0.itemID) }
        layers.removeAll { !present.contains($0.itemID) }
        let used = Set(clips.map(\.itemID)).union(layers.map(\.itemID))
        clips += items.filter { !used.contains($0.id) }.map { StudioClip(itemID: $0.id, edit: $0.edit) }
    }

    /// Un média ajouté depuis le montage (une prise ou un élément par-dessus) : préparé et envoyé comme les autres.
    func addMedia(_ pick: PhotosPickerItem) async -> StudioItem? {
        guard items.count < Self.maxMedia, let data = try? await pick.loadTransferable(type: Data.self) else {
            if items.count >= Self.maxMedia { message = String(localized: "Une publication utilise \(Self.maxMedia) médias au plus.") }
            return nil
        }
        guard let item = await prepare(data: data, type: pick.supportedContentTypes.first) else { return nil }
        // Comme une prise de l'appareil photo : elle reste si l'on revient aux médias de la galerie.
        captured.append(item)
        items.append(item)
        return item
    }

    /// Annuler un outil en mode : le montage revient à l'état d'avant, sans laisser de trace dans « Annuler ».
    func revert(to snapshot: MontageSnapshot) {
        montageSnapshot = snapshot
        if undoStack.last == snapshot { undoStack.removeLast() }
        scheduleSave()
    }

    private var montagePayload: Montage {
        func upload(_ id: UUID) -> String? { item(id).map(\.uploadID).flatMap { $0.isEmpty ? nil : $0 } }
        return Montage(
            clips: clips.compactMap { clip in upload(clip.itemID).map { Montage.Clip(uploadID: $0, edit: clip.edit, photoDuration: clip.photoDuration) } },
            layers: layers.compactMap { layer in
                upload(layer.itemID).map {
                    Montage.Layer(
                        uploadID: $0, start: layer.start, end: layer.end, x: layer.x, y: layer.y, width: layer.width,
                        rotation: layer.rotation
                    )
                }
            },
            texts: montageTexts,
            soundStart: soundStart,
            soundVolume: soundVolume,
            soundFadeIn: soundFadeIn,
            soundFadeOut: soundFadeOut,
            sounds: sounds.compactMap { piece in
                guard let file = soundFiles[piece.fileID], file.isDeclared else { return nil }
                return Montage.Sound(
                    uploadID: file.isMine ? file.uploadID : "", trackID: file.trackID, soundID: file.soundID, start: piece.start,
                    offset: piece.offset, length: piece.length, volume: piece.volume, fadeIn: piece.fadeIn, fadeOut: piece.fadeOut,
                    lane: piece.lane
                )
            },
            lanes: soundLanes,
            clipLane: clipLane
        )
    }

    // MARK: - Choisir

    /// La sélection de la galerie, dans l'ordre choisi ; les médias déjà chargés gardent leurs retouches.
    func load(_ picks: [PhotosPickerItem]) async {
        isLoading = true
        defer { isLoading = false }
        var next: [String: StudioItem] = [:]
        var ordered: [StudioItem] = []
        for pick in picks {
            let key = pick.itemIdentifier ?? UUID().uuidString
            if let kept = loaded[key] {
                next[key] = kept
                ordered.append(kept)
                continue
            }
            guard let data = try? await pick.loadTransferable(type: Data.self) else { continue }
            let type = pick.supportedContentTypes.first
            if let item = await prepare(data: data, type: type) {
                next[key] = item
                ordered.append(item)
            }
        }
        guard !Task.isCancelled else { return }
        loaded = next
        // Les médias déjà là gardent la place qu'on leur a donnée ; les nouveaux s'ajoutent à la suite.
        let chosen = Set(ordered.map(\.id))
        let kept = items.filter { chosen.contains($0.id) }
        let arranged = kept + ordered.filter { item in !kept.contains { $0.id == item.id } }
        let keys = Dictionary(next.map { ($0.value.id, $0.key) }, uniquingKeysWith: { first, _ in first })
        pickOrder = arranged.compactMap { keys[$0.id] }
        let room = max(Self.maxMedia - arranged.count, 0)
        if captured.count > room { captured = Array(captured.suffix(room)) }
        items = arranged + captured
        selectedIndex = min(selectedIndex, max(items.count - 1, 0))
        syncMontage()
        scheduleSave()
    }

    /// Change la place d'un média du carrousel ; l'ordre tient aussi en revenant aux médias de la galerie.
    func moveItem(from source: Int, to destination: Int) {
        guard items.indices.contains(source), items.indices.contains(destination), source != destination else { return }
        let selected = self.selected?.id
        let moved = items.remove(at: source)
        items.insert(moved, at: destination)
        if let selected, let index = items.firstIndex(where: { $0.id == selected }) { selectedIndex = index }
        // L'ordre des médias choisis dans la galerie suit (les prises de l'appareil photo restent à la fin).
        let keys = Dictionary(loaded.map { ($0.value.id, $0.key) }, uniquingKeysWith: { first, _ in first })
        pickOrder = items.compactMap { keys[$0.id] }
        scheduleSave()
    }

    func add(_ capture: CameraCapture.Result) async {
        let item: StudioItem?
        switch capture {
        case .photo(let image):
            item = await prepare(data: image.jpegData(compressionQuality: 0.95) ?? Data(), type: .jpeg)
        case .video(let url):
            item = await prepare(data: (try? Data(contentsOf: url)) ?? Data(), type: .quickTimeMovie)
        }
        guard let item, items.count < Self.maxMedia else { return }
        captured.append(item)
        items.append(item)
        selectedIndex = items.count - 1
        syncMontage()
        scheduleSave()
    }

    func remove(_ item: StudioItem) {
        items.removeAll { $0.id == item.id }
        captured.removeAll { $0.id == item.id }
        loaded = loaded.filter { $0.value.id != item.id }
        selectedIndex = min(selectedIndex, max(items.count - 1, 0))
        syncMontage()
        scheduleSave()
    }

    /// Prépare un média choisi : l'aperçu, puis l'envoi de l'original part aussitôt (sans attendre la suite).
    private func prepare(data: Data, type: UTType?) async -> StudioItem? {
        guard !data.isEmpty else { return nil }
        if type?.conforms(to: .movie) == true {
            let ext = type?.preferredFilenameExtension ?? "mov"
            let url = FileManager.default.temporaryDirectory.appendingPathComponent("studio-\(UUID().uuidString).\(ext)")
            guard (try? data.write(to: url)) != nil else { return nil }
            let facts = await Self.videoFacts(AVURLAsset(url: url))
            let item = StudioItem(kind: .video, preview: facts.poster, videoURL: url, size: facts.size, duration: facts.duration)
            send(item, data: data, mime: ext.lowercased() == "mp4" ? "video/mp4" : "video/quicktime")
            return item
        }
        guard let image = Self.upright(data) else { return nil }
        let item = StudioItem(kind: .photo, preview: image, videoURL: nil, size: image.size, duration: 0)
        // Le serveur lit JPEG, PNG et WebP : une photo HEIC part en JPEG, avec son sens de prise de vue.
        let (payload, mime) = Self.serverReady(data, type: type)
        send(item, data: payload, mime: mime)
        return item
    }

    private func send(_ item: StudioItem, data: Data, mime: String) {
        Task {
            do {
                item.uploadID = try await center.uploads.enqueue(data: data, mime: mime)
                scheduleSave()
            } catch DinizFailure.rejected(let reason) {
                message = reason
                remove(item)
            } catch {
                // L'envoi n'a pas pu être déclaré au serveur : rien n'est en file, le média ne partirait jamais (et
                // « Publier » resterait grisé). Il quitte la publication ; on l'ajoute à nouveau une fois le réseau revenu.
                message = String(localized: "Pas de réseau : ce média n'est pas parti. Ajoute-le à nouveau.")
                remove(item)
            }
        }
    }

    // MARK: - Son

    /// Un fichier audio choisi, en AAC (.m4a) : `passage`, ses 30 premières secondes ; sinon tout le morceau.
    private func prepareSound(from picked: URL, passage: Bool) async -> (StudioSound, Data)? {
        await prepareSound(from: picked, range: passage ? 0...Self.passageSeconds : nil)
    }

    /// Un fichier audio, en AAC (.m4a) : le passage `range` (en secondes), sinon tout le morceau.
    private func prepareSound(from picked: URL, range: ClosedRange<Double>?) async -> (StudioSound, Data)? {
        let access = picked.startAccessingSecurityScopedResource()
        defer { if access { picked.stopAccessingSecurityScopedResource() } }
        let asset = AVURLAsset(url: picked)
        let duration = (try? await asset.load(.duration).seconds) ?? 0
        guard duration > 0, let export = AVAssetExportSession(asset: asset, presetName: AVAssetExportPresetAppleM4A) else {
            message = String(localized: "Ce son est illisible.")
            return nil
        }
        if let range {
            let start = min(range.lowerBound, max(duration - 1, 0))
            let length = min(range.upperBound, duration) - start
            export.timeRange = CMTimeRange(
                start: CMTime(seconds: start, preferredTimescale: 600), duration: CMTime(seconds: length, preferredTimescale: 600)
            )
        }
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("son-\(UUID().uuidString).m4a")
        do {
            try await export.export(to: url, as: .m4a)
            let data = try Data(contentsOf: url)
            let name = picked.deletingPathExtension().lastPathComponent
            let kept = range.map { min($0.upperBound, duration) - min($0.lowerBound, duration) } ?? duration
            return (StudioSound(name: name, duration: kept, uploadID: "", localURL: url), data)
        } catch {
            message = String(localized: "Le son n'a pas pu être préparé.")
            return nil
        }
    }

    func removeSound() {
        sound = nil
        draft.soundUploadID = ""
        draft.soundTrackID = ""
        draft.soundStart = 0
        draft.soundLength = Self.passageSeconds
        scheduleSave()
    }

    // MARK: - Enregistrer au fil de l'eau

    /// Chaque changement part, peu après, avec la version lue.
    func scheduleSave() {
        guard !isClosed else { return }
        saveTask?.cancel()
        savePending = true
        saveTask = Task {
            try? await Task.sleep(for: .milliseconds(700))
            guard !Task.isCancelled else { return }
            await save()
        }
    }

    /// Enregistre tout de suite (avant de publier ou de programmer).
    func flush() async {
        saveTask?.cancel()
        await save()
    }

    /// Le studio se ferme (ou passe à un autre brouillon) : l'enregistrement qui attendait son délai est annulé et part
    /// tout de suite, une dernière fois ; ensuite plus rien ne se programme. Un enregistrement déjà en route finit seul.
    func close() {
        guard !isClosed else { return }
        isClosed = true
        guard savePending else { return }
        saveTask?.cancel()
        saveTask = Task { await save() }
    }

    private func save() async {
        // Rien à garder tant que rien n'est choisi ni écrit ; une page (Un texte) se garde dès qu'elle existe.
        guard !items.isEmpty || sound != nil || !sounds.isEmpty || draft.page != nil else { return }
        savePending = false
        if isSaving {
            saveAgain = true
            return
        }
        isSaving = true
        defer { isSaving = false }
        var conflicts = 0
        repeat {
            saveAgain = false
            var outgoing = draft
            outgoing.media = items.filter { !$0.uploadID.isEmpty }.map { DraftMediaRef(uploadID: $0.uploadID, edit: $0.edit) }
            // Un montage : une seule vidéo faite de ces médias ; des pistes Son seules : mêlées en un son de la durée
            // choisie ; sinon un carrousel (montage vide).
            if isMontage {
                outgoing.montage = montagePayload
            } else if hasSoundMix {
                let payload = montagePayload
                outgoing.montage = Montage(sounds: payload.sounds, lanes: payload.lanes)
                outgoing.soundLength = mixLength
            } else {
                outgoing.montage = Montage()
            }
            do {
                let saved = try await center.repository.save(outgoing)
                draft.version = saved.version
                draft.state = saved.state
            } catch is DraftConflict {
                // Un autre appareil l'a modifié : on reprend sa version, la nôtre l'emporte au prochain envoi. Mais une
                // publication déjà partie (en publication, publiée) ne se modifie plus : on s'arrête, sans boucler.
                guard let fresh = try? await center.repository.draft(id: draft.id) else { return }
                draft.state = fresh.state
                guard [.brouillon, .programme, .echec].contains(fresh.state) else {
                    message = String(localized: "Cette publication est déjà partie : elle ne se modifie plus.")
                    return
                }
                conflicts += 1
                guard conflicts < Self.maxConflicts else {
                    message = String(localized: "Ce brouillon change aussi sur un autre appareil : rouvre-le pour continuer.")
                    return
                }
                draft.version = fresh.version
                saveAgain = true
            } catch {
                return  // hors ligne : le brouillon partira au prochain changement
            }
        } while saveAgain
    }

    // MARK: - Lecture des fichiers

    /// Une image remise droite et réduite pour l'écran.
    static func upright(_ data: Data, maxSide: Int = 2048) -> UIImage? {
        guard let source = CGImageSourceCreateWithData(data as CFData, nil) else { return nil }
        let options: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceThumbnailMaxPixelSize: maxSide,
        ]
        guard let image = CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary) else { return nil }
        return UIImage(cgImage: image)
    }

    /// L'original tel que le serveur le lit : JPEG, PNG et WebP passent ; le reste devient un JPEG (métadonnées gardées).
    static func serverReady(_ data: Data, type: UTType?) -> (Data, String) {
        if type?.conforms(to: .jpeg) == true { return (data, "image/jpeg") }
        if type?.conforms(to: .png) == true { return (data, "image/png") }
        if type?.conforms(to: .webP) == true { return (data, "image/webp") }
        guard let source = CGImageSourceCreateWithData(data as CFData, nil) else { return (data, "image/jpeg") }
        let output = NSMutableData()
        guard let destination = CGImageDestinationCreateWithData(output, UTType.jpeg.identifier as CFString, 1, nil) else {
            return (data, "image/jpeg")
        }
        CGImageDestinationAddImageFromSource(destination, source, 0, [kCGImageDestinationLossyCompressionQuality: 0.94] as CFDictionary)
        return CGImageDestinationFinalize(destination) ? (output as Data, "image/jpeg") : (data, "image/jpeg")
    }

    static func videoFacts(_ asset: AVURLAsset) async -> (size: CGSize, duration: Double, poster: UIImage?) {
        let duration = (try? await asset.load(.duration).seconds) ?? 0
        var size = CGSize(width: 9, height: 16)
        if let track = try? await asset.loadTracks(withMediaType: .video).first,
           let (natural, transform) = try? await track.load(.naturalSize, .preferredTransform) {
            let shown = CGRect(origin: .zero, size: natural).applying(transform)
            size = CGSize(width: abs(shown.width), height: abs(shown.height))
        }
        let generator = AVAssetImageGenerator(asset: asset)
        generator.appliesPreferredTrackTransform = true
        generator.maximumSize = CGSize(width: 1200, height: 1200)
        let poster = try? await generator.image(at: .zero).image
        return (size, duration, poster.map { UIImage(cgImage: $0) })
    }
}

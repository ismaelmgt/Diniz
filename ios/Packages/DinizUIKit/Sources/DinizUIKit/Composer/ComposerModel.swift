import AVFoundation
import Observation
import PhotosUI
import SwiftUI
import CoreImage
import UIKit
import DinizDomain

/// Un média de la publication en cours : photo ou vidéo, avec son cadrage et, pour une vidéo, sa coupe et son son.
@MainActor
@Observable
final class ComposerItem: Identifiable {
    enum Kind { case photo, video }

    let id = UUID()
    let kind: Kind
    /// Fichier local (vidéo) ; `nil` pour une photo.
    let file: URL?
    /// Image (photo) ou première image (vidéo), pour l'aperçu et la bande.
    let image: UIImage?
    /// Taille affichée (orientation appliquée), en pixels.
    let size: CGSize
    let duration: Double
    /// Coupe, cadre et son (le format est celui de toute la publication).
    var settings: MontageSettings

    init(kind: Kind, file: URL?, image: UIImage?, size: CGSize, duration: Double) {
        self.kind = kind
        self.file = file
        self.image = image
        self.size = size
        self.duration = duration
        settings = MontageSettings(duration: duration)
    }

    var isVideo: Bool { kind == .video }
}

/// Son posé sur toute la publication (photos, carrousel) : un passage du morceau, joué en boucle.
struct PublicationSound: Equatable {
    let url: URL
    let name: String
    let duration: Double
    var levels: [Float]
    /// Début du passage choisi, en secondes.
    var start: Double = 0
    /// Longueur du passage joué en boucle.
    static let length: Double = 30

    var end: Double { min(start + Self.length, duration) }
}

/// La publication en cours de création : médias dans l'ordre, format commun, puis rendu des fichiers à envoyer.
@MainActor
@Observable
final class ComposerModel {
    var items: [ComposerItem] = []
    var selectedID: UUID?
    /// Un seul format pour tout le carrousel : il ne « saute » pas d'un média à l'autre.
    /// « Original » par défaut : rien n'est recadré tant qu'on ne choisit pas un format.
    var aspect: MontageAspect = .original
    var isLoading = false
    var isRendering = false
    /// Son de la publication quand il n'est pas mixé dans une vidéo seule.
    var sound: PublicationSound?
    /// Photos et vidéos prises avec l'appareil : elles suivent celles de la galerie.
    private(set) var captured: [ComposerItem] = []

    var selected: ComposerItem? { items.first { $0.id == selectedID } ?? items.first }
    /// Une vidéo seule : le son est mixé dedans (calé sur l'image, deux volumes). Sinon il se pose sur la publication.
    var mixesIntoVideo: Bool { items.count == 1 && items[0].isVideo }
    var soundName: String? {
        mixesIntoVideo ? items.first?.settings.soundURL.map { $0.deletingPathExtension().lastPathComponent } : sound?.name
    }

    /// Charge la sélection de la galerie, dans l'ordre choisi ; garde les médias déjà réglés.
    /// Au-delà de `limit`, les médias pris avec l'appareil cèdent la place : le dernier choix l'emporte.
    func load(_ picks: [PhotosPickerItem], keeping previous: [String: ComposerItem], limit: Int) async -> [String: ComposerItem] {
        isLoading = true
        defer { isLoading = false }
        var next: [String: ComposerItem] = [:]
        var ordered: [ComposerItem] = []
        for pick in picks {
            let key = pick.itemIdentifier ?? UUID().uuidString
            if let kept = previous[key] {
                next[key] = kept
                ordered.append(kept)
                continue
            }
            guard let data = try? await pick.loadTransferable(type: Data.self) else { continue }
            let type = pick.supportedContentTypes.first
            let item: ComposerItem?
            if type?.conforms(to: .movie) == true {
                item = await Self.video(data, ext: type?.preferredFilenameExtension ?? "mov")
            } else {
                item = UIImage(data: data).map { ComposerItem(kind: .photo, file: nil, image: $0, size: $0.size, duration: 0) }
            }
            if let item {
                next[key] = item
                ordered.append(item)
            }
        }
        guard !Task.isCancelled else { return previous }
        let room = max(limit - ordered.count, 0)
        if captured.count > room { captured = Array(captured.suffix(room)) }
        items = ordered + captured
        if selected == nil || !items.contains(where: { $0.id == selectedID }) { selectedID = items.first?.id }
        return next
    }

    func move(_ id: UUID, by offset: Int) {
        guard let from = items.firstIndex(where: { $0.id == id }) else { return }
        let to = min(max(from + offset, 0), items.count - 1)
        guard to != from else { return }
        items.move(fromOffsets: IndexSet(integer: from), toOffset: to > from ? to + 1 : to)
    }

    /// Ajoute une photo ou une vidéo prise avec l'appareil ; pour un seul média, elle remplace le précédent.
    func add(_ capture: CameraCapture.Result, limit: Int) async {
        let item: ComposerItem?
        switch capture {
        case .photo(let image):
            item = ComposerItem(kind: .photo, file: nil, image: image, size: image.size, duration: 0)
        case .video(let url):
            isLoading = true
            item = await Self.video(at: url)
            isLoading = false
        }
        guard let item else { return }
        if limit == 1 {
            captured = []
            items = []
        }
        guard items.count < limit else { return }
        captured.append(item)
        items.append(item)
        selectedID = item.id
    }

    func remove(_ id: UUID) {
        items.removeAll { $0.id == id }
        captured.removeAll { $0.id == id }
        selectedID = items.first?.id
    }

    /// Fichiers à publier : chaque photo recadrée au format, chaque vidéo coupée, cadrée et mixée.
    func render() async throws -> [MediaUpload] {
        isRendering = true
        defer { isRendering = false }
        var uploads: [MediaUpload] = []
        for (index, item) in items.enumerated() {
            var settings = item.settings
            settings.aspect = aspect
            if item.isVideo, let file = item.file {
                let composer = try await MontageComposer(
                    source: AVURLAsset(url: file), sound: settings.soundURL.map { AVURLAsset(url: $0) }, settings: settings
                )
                let url = try await composer.export()
                uploads.append(MediaUpload(data: try Data(contentsOf: url), filename: "oeuvre-\(index + 1).mp4"))
                try? FileManager.default.removeItem(at: url)
            } else if let image = item.image, let data = Self.crop(image, aspect: aspect, x: settings.cropX, y: settings.cropY, adjust: settings) {
                uploads.append(MediaUpload(data: data, filename: "oeuvre-\(index + 1).jpg"))
            }
        }
        if !mixesIntoVideo, let sound {
            uploads.append(MediaUpload(data: try await Self.excerpt(sound), filename: "son.m4a", isSound: true))
        }
        return uploads
    }

    /// Passage choisi du son, en AAC (.m4a).
    private static func excerpt(_ sound: PublicationSound) async throws -> Data {
        let asset = AVURLAsset(url: sound.url)
        guard let session = AVAssetExportSession(asset: asset, presetName: AVAssetExportPresetAppleM4A) else {
            throw MontageError.exportFailed
        }
        session.timeRange = CMTimeRange(
            start: CMTime(seconds: sound.start, preferredTimescale: 600),
            end: CMTime(seconds: sound.end, preferredTimescale: 600)
        )
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("son-\(UUID().uuidString).m4a")
        try await session.export(to: url, as: .m4a)
        defer { try? FileManager.default.removeItem(at: url) }
        return try Data(contentsOf: url)
    }

    /// Photo recadrée au format choisi, selon la position du cadre ; JPEG de bonne qualité.
    static func crop(_ image: UIImage, aspect: MontageAspect, x: Double, y: Double, adjust: MontageSettings? = nil) -> Data? {
        let size = image.size
        var frame = CGSize(width: size.width, height: size.height)
        if let ratio = aspect.ratio {
            frame = size.width / size.height > ratio
                ? CGSize(width: size.height * ratio, height: size.height)
                : CGSize(width: size.width, height: size.width / ratio)
        }
        let origin = CGPoint(x: (size.width - frame.width) * (x + 1) / 2, y: (size.height - frame.height) * (y + 1) / 2)
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        let rendered = UIGraphicsImageRenderer(size: frame, format: format).image { _ in
            image.draw(at: CGPoint(x: -origin.x, y: -origin.y))
        }
        guard let adjust, adjust.isAdjusted, let input = CIImage(image: rendered) else { return rendered.jpegData(compressionQuality: 0.9) }
        // Lumière, contraste et couleurs, comme dans l'aperçu de la retouche.
        guard let cg = MontageSettings.colorContext().createCGImage(adjust.colorAdjusted(input), from: input.extent) else {
            return rendered.jpegData(compressionQuality: 0.9)
        }
        return UIImage(cgImage: cg).jpegData(compressionQuality: 0.9)
    }

    private static func video(_ data: Data, ext: String) async -> ComposerItem? {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("creation-\(UUID().uuidString).\(ext)")
        guard (try? data.write(to: url)) != nil else { return nil }
        return await video(at: url)
    }

    /// Une vidéo déjà dans un fichier local : sa taille affichée, sa durée et sa première image.
    private static func video(at url: URL) async -> ComposerItem? {
        let asset = AVURLAsset(url: url)
        guard let track = try? await asset.loadTracks(withMediaType: .video).first,
              let (natural, transform) = try? await track.load(.naturalSize, .preferredTransform),
              let duration = try? await asset.load(.duration).seconds else { return nil }
        let shown = CGRect(origin: .zero, size: natural).applying(transform)
        let generator = AVAssetImageGenerator(asset: asset)
        generator.appliesPreferredTrackTransform = true
        generator.maximumSize = CGSize(width: 600, height: 600)
        let poster = try? await generator.image(at: .zero).image
        return ComposerItem(
            kind: .video, file: url, image: poster.map { UIImage(cgImage: $0) },
            size: CGSize(width: abs(shown.width), height: abs(shown.height)), duration: duration
        )
    }
}

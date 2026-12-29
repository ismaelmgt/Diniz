import AVFoundation
import CoreGraphics

/// Format de sortie du montage.
public enum MontageAspect: String, CaseIterable, Sendable {
    case original, portrait, fourFive, square, landscape

    public var label: String {
        switch self {
        case .original: String(localized: "Original")
        case .portrait: "9:16"
        case .fourFive: "4:5"
        case .square: "1:1"
        case .landscape: "16:9"
        }
    }

    /// Largeur / hauteur ; `nil` garde le format de la vidéo.
    public var ratio: CGFloat? {
        switch self {
        case .original: nil
        case .portrait: 9.0 / 16.0
        case .fourFive: 4.0 / 5.0
        case .square: 1
        case .landscape: 16.0 / 9.0
        }
    }
}

/// Réglages du montage d'une vidéo : coupe, format, son d'origine, son ajouté calé sur l'image.
public struct MontageSettings: Equatable, Sendable {
    /// Début et fin gardés, en secondes de la vidéo d'origine.
    public var trimStart: Double
    public var trimEnd: Double
    public var aspect: MontageAspect = .portrait
    public var originalVolume: Float = 1
    /// Son ajouté (fichier local) ; `nil` : aucun.
    public var soundURL: URL?
    /// Instant du son joué au début de la vidéo coupée, en secondes : c'est ce qu'on règle en faisant glisser la piste.
    public var soundStart: Double = 0
    public var soundVolume: Float = 0.8
    /// Position du cadre dans l'image, de -1 (bord gauche ou haut) à 1 (bord droit ou bas) ; 0 : centré.
    public var cropX: Double = 0
    public var cropY: Double = 0
    /// Réglages de l'image (photo ou vidéo), de −1 à 1 (0 : inchangé) : lumière, contraste, couleurs.
    public var light: Double = 0
    public var contrast: Double = 0
    public var colors: Double = 0

    /// Les réglages de lumière, contraste et couleurs ont-ils été touchés ?
    var isAdjusted: Bool { light != 0 || contrast != 0 || colors != 0 }

    public init(duration: Double) {
        trimStart = 0
        trimEnd = duration
    }

    var length: Double { max(trimEnd - trimStart, 0.1) }
}

/// Assemble la vidéo, son d'origine et son ajouté : la même composition sert à l'aperçu en direct et à l'export.
@MainActor
struct MontageComposer {
    let asset: AVComposition
    let video: AVVideoComposition
    let audio: AVAudioMix
    private let trackID: CMPersistentTrackID
    /// Placement de l'image dans le cadre publié (orientation, cadrage, réduction en 1080p).
    private let placement: CGAffineTransform
    private let sourceHeight: CGFloat
    private let renderSize: CGSize
    private let duration: CMTime

    init(source: AVURLAsset, sound: AVURLAsset?, settings: MontageSettings) async throws {
        let composition = AVMutableComposition()
        guard let sourceVideo = try await source.loadTracks(withMediaType: .video).first,
              let videoTrack = composition.addMutableTrack(withMediaType: .video, preferredTrackID: kCMPersistentTrackID_Invalid)
        else { throw MontageError.unreadable }
        let range = CMTimeRange(
            start: CMTime(seconds: settings.trimStart, preferredTimescale: 600),
            duration: CMTime(seconds: settings.length, preferredTimescale: 600)
        )
        try videoTrack.insertTimeRange(range, of: sourceVideo, at: .zero)
        var parameters: [AVMutableAudioMixInputParameters] = []
        if let sourceAudio = try await source.loadTracks(withMediaType: .audio).first,
           let track = composition.addMutableTrack(withMediaType: .audio, preferredTrackID: kCMPersistentTrackID_Invalid) {
            try track.insertTimeRange(range, of: sourceAudio, at: .zero)
            let mix = AVMutableAudioMixInputParameters(track: track)
            mix.setVolume(settings.originalVolume, at: .zero)
            parameters.append(mix)
        }
        if let sound, let soundAudio = try await sound.loadTracks(withMediaType: .audio).first,
           let track = composition.addMutableTrack(withMediaType: .audio, preferredTrackID: kCMPersistentTrackID_Invalid) {
            let soundLength = try await sound.load(.duration).seconds
            let start = min(max(settings.soundStart, 0), max(soundLength - 0.1, 0))
            let piece = min(settings.length, soundLength - start)
            if piece > 0.05 {
                try track.insertTimeRange(
                    CMTimeRange(start: CMTime(seconds: start, preferredTimescale: 600), duration: CMTime(seconds: piece, preferredTimescale: 600)),
                    of: soundAudio, at: .zero
                )
                let mix = AVMutableAudioMixInputParameters(track: track)
                mix.setVolume(settings.soundVolume, at: .zero)
                parameters.append(mix)
            }
        }
        let audioMix = AVMutableAudioMix()
        audioMix.inputParameters = parameters

        // Cadrage : on garde le centre de l'image dans le format choisi.
        let (natural, transform) = try await sourceVideo.load(.naturalSize, .preferredTransform)
        let shown = CGRect(origin: .zero, size: natural).applying(transform)
        let width = abs(shown.width), height = abs(shown.height)
        var render = CGSize(width: width, height: height)
        if let ratio = settings.aspect.ratio {
            render = width / height > ratio
                ? CGSize(width: height * ratio, height: height)
                : CGSize(width: width, height: width / ratio)
        }
        // Publication en 1080p au plus : assez pour un écran de téléphone, bien plus léger qu'une vidéo 4K.
        let scale = min(1, Self.maxSide / max(render.width, render.height))
        let crop = CGAffineTransform(
            translationX: -(width - render.width) * (settings.cropX + 1) / 2,
            y: -(height - render.height) * (settings.cropY + 1) / 2
        )
        render = CGSize(width: (render.width * scale / 2).rounded() * 2, height: (render.height * scale / 2).rounded() * 2)
        let placement = transform.concatenating(crop).concatenating(CGAffineTransform(scaleX: scale, y: scale))

        asset = composition
        audio = audioMix
        trackID = videoTrack.trackID
        self.placement = placement
        sourceHeight = natural.height
        renderSize = render
        duration = range.duration
        video = Self.videoComposition(
            trackID: videoTrack.trackID, placement: placement, sourceHeight: natural.height,
            renderSize: render, duration: range.duration, settings: settings
        )
    }

    /// La même vidéo avec d'autres réglages de lumière, contraste et couleurs, sans recomposer le son ni la coupe.
    func video(for settings: MontageSettings) -> AVVideoComposition {
        Self.videoComposition(
            trackID: trackID, placement: placement, sourceHeight: sourceHeight,
            renderSize: renderSize, duration: duration, settings: settings
        )
    }

    /// Réglée, la vidéo passe image par image dans `MontageCompositor` ; sinon AVFoundation la cadre seul.
    private static func videoComposition(
        trackID: CMPersistentTrackID, placement: CGAffineTransform, sourceHeight: CGFloat,
        renderSize: CGSize, duration: CMTime, settings: MontageSettings
    ) -> AVVideoComposition {
        let timeRange = CMTimeRange(start: .zero, duration: duration)
        let composition = AVMutableVideoComposition()
        composition.renderSize = renderSize
        composition.frameDuration = CMTime(value: 1, timescale: 30)
        if settings.isAdjusted {
            composition.customVideoCompositorClass = MontageCompositor.self
            composition.instructions = [MontageInstruction(
                timeRange: timeRange, trackID: trackID, transform: placement,
                sourceHeight: sourceHeight, renderSize: renderSize, settings: settings
            )]
        } else {
            let layer = AVMutableVideoCompositionLayerInstruction()
            layer.trackID = trackID
            layer.setTransform(placement, at: .zero)
            let instruction = AVMutableVideoCompositionInstruction()
            instruction.timeRange = timeRange
            instruction.layerInstructions = [layer]
            composition.instructions = [instruction]
        }
        return composition
    }

    /// Plus grand côté de la vidéo publiée, en pixels (1080p).
    static let maxSide: CGFloat = 1920

    /// Fichier final (MP4, H.264, 1080p au plus), tel qu'il sera publié ; lisible avant d'être entièrement chargé.
    func export() async throws -> URL {
        guard let session = AVAssetExportSession(asset: asset, presetName: AVAssetExportPreset1920x1080) else {
            throw MontageError.exportFailed
        }
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("montage-\(UUID().uuidString).mp4")
        session.videoComposition = video
        session.audioMix = audio
        // L'index en tête du fichier : la lecture démarre dès les premiers octets reçus.
        session.shouldOptimizeForNetworkUse = true
        try await session.export(to: url, as: .mp4)
        return url
    }
}

enum MontageError: Error {
    case unreadable, exportFailed
}

/// Niveaux sonores d'un fichier (0…1), pour dessiner sa forme d'onde réelle et caler le son à l'œil.
enum MontageWaveform {
    static func levels(of url: URL, count: Int) async -> [Float] {
        let asset = AVURLAsset(url: url)
        guard let track = try? await asset.loadTracks(withMediaType: .audio).first,
              let reader = try? AVAssetReader(asset: asset) else { return [] }
        let output = AVAssetReaderTrackOutput(track: track, outputSettings: [
            AVFormatIDKey: kAudioFormatLinearPCM, AVLinearPCMBitDepthKey: 16,
            AVLinearPCMIsFloatKey: false, AVLinearPCMIsBigEndianKey: false, AVNumberOfChannelsKey: 1,
            AVSampleRateKey: 8000,
        ])
        reader.add(output)
        reader.startReading()
        var samples: [Int16] = []
        while let buffer = output.copyNextSampleBuffer(), let block = CMSampleBufferGetDataBuffer(buffer) {
            let length = CMBlockBufferGetDataLength(block)
            var chunk = [Int16](repeating: 0, count: length / 2)
            CMBlockBufferCopyDataBytes(block, atOffset: 0, dataLength: length, destination: &chunk)
            samples.append(contentsOf: chunk)
        }
        guard !samples.isEmpty, count > 0 else { return [] }
        let size = max(samples.count / count, 1)
        var levels: [Float] = []
        var index = 0
        while index < samples.count, levels.count < count {
            let slice = samples[index..<min(index + size, samples.count)]
            let peak = slice.reduce(0) { max($0, abs(Int($1))) }
            levels.append(Float(peak) / Float(Int16.max))
            index += size
        }
        return levels
    }
}

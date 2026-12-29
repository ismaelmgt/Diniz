import AVFoundation
import CoreImage
import CoreImage.CIFilterBuiltins

extension MontageSettings {
    /// Lumière, contraste et couleurs : les mêmes pour une photo et pour chaque image d'une vidéo.
    func colorAdjusted(_ image: CIImage) -> CIImage {
        guard isAdjusted else { return image }
        let filter = CIFilter.colorControls()
        filter.inputImage = image
        filter.brightness = Float(light * 0.25)
        filter.contrast = Float(1 + contrast * 0.5)
        filter.saturation = Float(1 + colors)
        return filter.outputImage ?? image
    }

    /// Contexte de rendu des réglages : ils agissent sur les valeurs affichées (sRGB), comme sur Android,
    /// et non en lumière linéaire, où la moindre baisse de lumière noircit les ombres.
    static func colorContext() -> CIContext {
        CIContext(options: [.workingColorSpace: CGColorSpace(name: CGColorSpace.sRGB)!, .cacheIntermediates: false])
    }

    /// Les réglages sans lumière, contraste ni couleurs : ce qui oblige à recomposer la vidéo quand il change.
    var framing: MontageSettings {
        var copy = self
        copy.light = 0
        copy.contrast = 0
        copy.colors = 0
        return copy
    }
}

/// Consigne d'une vidéo réglée : le cadrage et les réglages de couleur, appliqués image par image par `MontageCompositor`.
final class MontageInstruction: NSObject, AVVideoCompositionInstructionProtocol, @unchecked Sendable {
    let timeRange: CMTimeRange
    let enablePostProcessing = false
    let containsTweening = false
    let requiredSourceTrackIDs: [NSValue]?
    let passthroughTrackID = kCMPersistentTrackID_Invalid
    let trackID: CMPersistentTrackID
    /// Placement de l'image source dans le cadre publié, en coordonnées Core Image (origine en bas à gauche).
    let placement: CGAffineTransform
    let renderSize: CGSize
    let settings: MontageSettings

    /// - Parameter transform: placement de l'image source dans le cadre, en coordonnées AVFoundation (origine en haut à gauche).
    init(
        timeRange: CMTimeRange, trackID: CMPersistentTrackID, transform: CGAffineTransform,
        sourceHeight: CGFloat, renderSize: CGSize, settings: MontageSettings
    ) {
        self.timeRange = timeRange
        self.trackID = trackID
        requiredSourceTrackIDs = [NSNumber(value: trackID)]
        // AVFoundation compte depuis le haut, Core Image depuis le bas : on retourne l'image avant et après le placement.
        let flipSource = CGAffineTransform(a: 1, b: 0, c: 0, d: -1, tx: 0, ty: sourceHeight)
        let flipRender = CGAffineTransform(a: 1, b: 0, c: 0, d: -1, tx: 0, ty: renderSize.height)
        placement = flipSource.concatenating(transform).concatenating(flipRender)
        self.renderSize = renderSize
        self.settings = settings
    }
}

/// Compose chaque image d'une vidéo réglée : cadrage, puis lumière, contraste et couleurs, comme pour une photo.
/// Les images HDR arrivent déjà ramenées en SDR (`supportsHDRSourceFrames` reste à `false`).
final class MontageCompositor: NSObject, AVVideoCompositing, @unchecked Sendable {
    private let context = MontageSettings.colorContext()

    let sourcePixelBufferAttributes: [String: any Sendable]? = [
        kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_32BGRA,
    ]
    let requiredPixelBufferAttributesForRenderContext: [String: any Sendable] = [
        kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_32BGRA,
    ]

    func renderContextChanged(_ newRenderContext: AVVideoCompositionRenderContext) {}

    func startRequest(_ request: AVAsynchronousVideoCompositionRequest) {
        guard let instruction = request.videoCompositionInstruction as? MontageInstruction,
              let source = request.sourceFrame(byTrackID: instruction.trackID),
              let frame = request.renderContext.newPixelBuffer() else {
            request.finish(with: MontageError.exportFailed)
            return
        }
        let size = request.renderContext.size
        let fit = CGAffineTransform(
            scaleX: size.width / max(instruction.renderSize.width, 1),
            y: size.height / max(instruction.renderSize.height, 1)
        )
        let bounds = CGRect(origin: .zero, size: size)
        let placed = CIImage(cvPixelBuffer: source).transformed(by: instruction.placement.concatenating(fit))
        let image = instruction.settings.colorAdjusted(placed)
            .composited(over: CIImage(color: .black).cropped(to: bounds))
            .cropped(to: bounds)
        context.render(image, to: frame)
        request.finish(withComposedVideoFrame: frame)
    }
}

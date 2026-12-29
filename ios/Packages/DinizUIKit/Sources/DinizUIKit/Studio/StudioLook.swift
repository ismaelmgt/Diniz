import CoreImage
import CoreImage.CIFilterBuiltins
import DinizDomain
import UIKit

/// L'aperçu des retouches sur le téléphone : la même formule que le rendu du serveur (qui, lui, fait foi).
///
/// Ordre : sens, œuvre ramenée à plat (4 coins) et reflet jaune, quarts de tour, miroir, redressement, cadrage, puis
/// les couleurs (filtre dosé + réglages).
enum StudioLook {
    static let context = CIContext(options: [.useSoftwareRenderer: false])

    /// Réglages à appliquer : le filtre dosé par son intensité, plus ceux de la personne ; et le noir et blanc.
    static func combined(_ edit: MediaEdit, filters: [FilterPreset]) -> (values: [Adjustment: Int], mono: Bool) {
        var total: [Adjustment: Int] = [:]
        for adjustment in Adjustment.allCases { total[adjustment] = edit.value(adjustment) }
        var mono = false
        if let preset = filters.first(where: { $0.name == edit.filter }) {
            for (name, value) in preset.adjust {
                guard let adjustment = Adjustment(rawValue: name) else { continue }
                total[adjustment, default: 0] += Int((Double(value) * Double(edit.intensity) / 100).rounded())
            }
            mono = preset.mono && edit.intensity >= 50
        }
        for adjustment in Adjustment.allCases {
            let low = adjustment.isPositiveOnly ? 0 : -100
            total[adjustment] = min(max(total[adjustment] ?? 0, low), 100)
        }
        return (total, mono)
    }

    /// La courbe d'un canal (0 rouge, 1 vert, 2 bleu), identique à celle du serveur.
    static func tone(_ input: Double, _ a: [Adjustment: Int], channel: Int) -> Double {
        func v(_ adjustment: Adjustment) -> Double { Double(a[adjustment] ?? 0) / 100 }
        var x = input * pow(2, v(.exposure))
        x += v(.brightness) * 0.25
        x = (x - 0.5) * (1 + v(.contrast)) + 0.5
        x += v(.highlights) * 0.25 * pow(max(0, x), 2)
        x += v(.shadows) * 0.25 * pow(1 - min(1, x), 2)
        let fade = v(.fade) * 0.18
        x = fade + x * (1 - fade)
        switch channel {
        case 0: x *= 1 + v(.warmth) * 0.25
        case 2: x *= 1 - v(.warmth) * 0.25
        default: x *= 1 - v(.tint) * 0.2
        }
        return min(max(x, 0), 1)
    }

    /// Géométrie : quarts de tour, miroir, redressement (sans coins vides), puis le cadrage ou le format au centre.
    /// Une œuvre photographiée de biais : ses 4 coins (en proportions, origine en haut à gauche) deviennent un rectangle,
    /// puis le reflet jaune d'un éclairage de salle est neutralisé. Comme le serveur.
    static func flatten(_ image: CIImage, edit: MediaEdit) -> CIImage {
        var output = image
        if edit.corners.count == 8 {
            let w = image.extent.width, h = image.extent.height
            func point(_ index: Int) -> CGPoint {
                CGPoint(x: image.extent.minX + edit.corners[index * 2] * w, y: image.extent.minY + (1 - edit.corners[index * 2 + 1]) * h)
            }
            let filter = CIFilter.perspectiveCorrection()
            filter.inputImage = output
            filter.topLeft = point(0)
            filter.topRight = point(1)
            filter.bottomRight = point(2)
            filter.bottomLeft = point(3)
            if let flat = filter.outputImage {
                output = flat.transformed(by: CGAffineTransform(translationX: -flat.extent.minX, y: -flat.extent.minY))
            }
        }
        if edit.neutral {
            // Les trois couleurs ramenées au même gris moyen, sans forcer (40 % au plus), comme le serveur.
            let average = CIFilter.areaAverage()
            average.inputImage = output
            average.extent = output.extent
            var pixel = [UInt8](repeating: 0, count: 4)
            if let mean = average.outputImage {
                context.render(mean, toBitmap: &pixel, rowBytes: 4, bounds: CGRect(x: 0, y: 0, width: 1, height: 1), format: .RGBA8, colorSpace: nil)
                let means = pixel.prefix(3).map { max(Double($0), 1) }
                let gray = means.reduce(0, +) / 3
                let gains = means.map { min(1.4, max(0.6, gray / $0)) }
                let matrix = CIFilter.colorMatrix()
                matrix.inputImage = output
                matrix.rVector = CIVector(x: gains[0], y: 0, z: 0, w: 0)
                matrix.gVector = CIVector(x: 0, y: gains[1], z: 0, w: 0)
                matrix.bVector = CIVector(x: 0, y: 0, z: gains[2], w: 0)
                output = matrix.outputImage ?? output
            }
        }
        return output
    }

    static func geometry(_ image: CIImage, edit: MediaEdit, aspect: PublicationAspect) -> CIImage {
        var output = image
        for _ in 0..<edit.quarterTurns { output = output.oriented(.right) }
        if edit.mirror { output = output.oriented(.upMirrored) }
        output = output.transformed(by: CGAffineTransform(translationX: -output.extent.minX, y: -output.extent.minY))
        if edit.straighten != 0 {
            let size = output.extent.size
            let zoom = straightenZoom(size, degrees: edit.straighten)
            let center = CGPoint(x: size.width / 2, y: size.height / 2)
            let rotation = CGAffineTransform(translationX: center.x, y: center.y)
                .rotated(by: -edit.straighten * .pi / 180)
                .translatedBy(x: -center.x, y: -center.y)
            let crop = CGRect(
                x: (size.width - size.width / zoom) / 2, y: (size.height - size.height / zoom) / 2,
                width: size.width / zoom, height: size.height / zoom
            )
            output = output.transformed(by: rotation).cropped(to: crop)
            output = output.transformed(by: CGAffineTransform(translationX: -crop.minX, y: -crop.minY))
        }
        return output.cropped(to: cropRect(output.extent.size, edit: edit, aspect: aspect))
    }

    /// Le rectangle gardé, en points de l'image (origine en bas à gauche pour CoreImage).
    static func cropRect(_ size: CGSize, edit: MediaEdit, aspect: PublicationAspect) -> CGRect {
        let c = edit.crop
        if !c.isFull {
            return CGRect(x: c.x * size.width, y: (1 - c.y - c.h) * size.height, width: c.w * size.width, height: c.h * size.height)
        }
        return centered(size, aspect: aspect)
    }

    static func centered(_ size: CGSize, aspect: PublicationAspect) -> CGRect {
        guard let ratio = aspect.ratio else { return CGRect(origin: .zero, size: size) }
        if size.width / size.height > ratio {
            let width = size.height * ratio
            return CGRect(x: (size.width - width) / 2, y: 0, width: width, height: size.height)
        }
        let height = size.width / ratio
        return CGRect(x: 0, y: (size.height - height) / 2, width: size.width, height: height)
    }

    static func straightenZoom(_ size: CGSize, degrees: Double) -> Double {
        let a = abs(degrees) * .pi / 180
        return max((size.width * cos(a) + size.height * sin(a)) / size.width, (size.width * sin(a) + size.height * cos(a)) / size.height)
    }

    /// Les couleurs : la courbe de chaque canal, saturation, noir et blanc, netteté, structure, vignette, grain.
    static func colors(_ image: CIImage, edit: MediaEdit, filters: [FilterPreset]) -> CIImage {
        let (a, mono) = combined(edit, filters: filters)
        var output = image
        if a.values.contains(where: { $0 != 0 }) || mono {
            let cube = CIFilter.colorCubeWithColorSpace()
            cube.cubeDimension = 24
            cube.cubeData = cubeData(a, dimension: 24)
            cube.colorSpace = CGColorSpace(name: CGColorSpace.sRGB)
            cube.inputImage = output
            output = cube.outputImage ?? output
        }
        let saturation = 1 + Double(a[.saturation] ?? 0) / 100 + Double(a[.vibrance] ?? 0) / 200
        if saturation != 1 || mono {
            let controls = CIFilter.colorControls()
            controls.inputImage = output
            controls.saturation = Float(mono ? 0 : max(0, saturation))
            output = controls.outputImage ?? output
        }
        let extent = image.extent
        let scale = max(extent.width, extent.height) / 1600
        if let sharp = a[.sharpness], sharp != 0 {
            if sharp > 0 {
                let filter = CIFilter.sharpenLuminance()
                filter.inputImage = output
                filter.sharpness = Float(Double(sharp) / 50)
                output = filter.outputImage ?? output
            } else {
                output = output.clampedToExtent().applyingGaussianBlur(sigma: Double(-sharp) / 50 * scale).cropped(to: extent)
            }
        }
        if let structure = a[.structure], structure > 0 {
            let filter = CIFilter.unsharpMask()
            filter.inputImage = output
            filter.radius = Float(12 * scale)
            filter.intensity = Float(Double(structure) / 100 * 1.5)
            output = filter.outputImage ?? output
        }
        if let vignette = a[.vignette], vignette > 0 {
            let filter = CIFilter.vignette()
            filter.inputImage = output
            filter.intensity = Float(Double(vignette) / 100 * 1.6)
            filter.radius = Float(max(extent.width, extent.height) / 2)
            output = filter.outputImage ?? output
        }
        if let grain = a[.grain], grain > 0, let noise = CIFilter.randomGenerator().outputImage {
            let mono = noise.applyingFilter("CIColorControls", parameters: [kCIInputSaturationKey: 0, kCIInputContrastKey: 1.4])
                .cropped(to: extent)
            let blend = CIFilter.overlayBlendMode()
            blend.inputImage = mono
            blend.backgroundImage = output
            if let mixed = blend.outputImage {
                let dissolve = CIFilter.dissolveTransition()
                dissolve.inputImage = output
                dissolve.targetImage = mixed
                dissolve.time = Float(Double(grain) / 100 * 0.5)
                output = dissolve.outputImage ?? output
            }
        }
        return output.cropped(to: extent)
    }

    /// Le cube de couleurs : chaque canal suit sa propre courbe (la formule ne mélange pas les canaux).
    private static func cubeData(_ a: [Adjustment: Int], dimension: Int) -> Data {
        let steps = (0..<dimension).map { Double($0) / Double(dimension - 1) }
        let red = steps.map { Float(tone($0, a, channel: 0)) }
        let green = steps.map { Float(tone($0, a, channel: 1)) }
        let blue = steps.map { Float(tone($0, a, channel: 2)) }
        var values: [Float] = []
        values.reserveCapacity(dimension * dimension * dimension * 4)
        for b in 0..<dimension {
            for g in 0..<dimension {
                for r in 0..<dimension {
                    values.append(red[r])
                    values.append(green[g])
                    values.append(blue[b])
                    values.append(1)
                }
            }
        }
        return values.withUnsafeBufferPointer { Data(buffer: $0) }
    }

    /// Une photo retouchée, pour l'écran : `maxSide` borne le travail (aperçus, vignettes des filtres).
    static func render(_ image: UIImage, edit: MediaEdit, aspect: PublicationAspect, filters: [FilterPreset], maxSide: CGFloat = 1400, geometry applyGeometry: Bool = true) -> UIImage? {
        guard let cg = image.cgImage else { return nil }
        var input = CIImage(cgImage: cg).oriented(CGImagePropertyOrientation(image.imageOrientation))
        let longest = max(input.extent.width, input.extent.height)
        if longest > maxSide {
            input = input.transformed(by: CGAffineTransform(scaleX: maxSide / longest, y: maxSide / longest))
        }
        input = input.transformed(by: CGAffineTransform(translationX: -input.extent.minX, y: -input.extent.minY))
        if applyGeometry { input = geometry(flatten(input, edit: edit), edit: edit, aspect: aspect) }
        let output = colors(input, edit: edit, filters: filters)
        guard let rendered = context.createCGImage(output, from: output.extent) else { return nil }
        return UIImage(cgImage: rendered)
    }
}

extension CGImagePropertyOrientation {
    init(_ orientation: UIImage.Orientation) {
        switch orientation {
        case .up: self = .up
        case .down: self = .down
        case .left: self = .left
        case .right: self = .right
        case .upMirrored: self = .upMirrored
        case .downMirrored: self = .downMirrored
        case .leftMirrored: self = .leftMirrored
        case .rightMirrored: self = .rightMirrored
        @unknown default: self = .up
        }
    }
}

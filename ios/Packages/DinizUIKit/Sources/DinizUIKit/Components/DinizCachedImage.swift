import ImageIO
import SwiftUI
import UIKit

/// Images des œuvres : téléchargées une fois, réduites à la taille d'un écran hors du fil principal, gardées en mémoire.
/// Un carrousel glisse ainsi d'une photo à l'autre sans recharger ni redécoder l'image en pleine résolution.
@MainActor
public final class DinizImageStore {
    public static let shared = DinizImageStore()

    /// Plus grand côté gardé, en pixels : assez pour un écran plein, bien moins qu'une photo d'appareil.
    private nonisolated static let maxPixel = 2400
    private let cache = NSCache<NSURL, UIImage>()
    private var running: [URL: Task<UIImage?, Never>] = [:]

    private init() {
        cache.totalCostLimit = 160 * 1024 * 1024
    }

    public func cached(_ url: URL) -> UIImage? {
        cache.object(forKey: url as NSURL)
    }

    public func image(_ url: URL) async -> UIImage? {
        if let hit = cached(url) { return hit }
        if let task = running[url] { return await task.value }
        let task = Task.detached(priority: .userInitiated) { () -> UIImage? in
            guard let (data, _) = try? await URLSession.shared.data(from: url) else { return nil }
            return Self.downsample(data, maxPixel: Self.maxPixel)
        }
        running[url] = task
        let image = await task.value
        running[url] = nil
        if let image, let cg = image.cgImage {
            cache.setObject(image, forKey: url as NSURL, cost: cg.bytesPerRow * cg.height)
        }
        return image
    }

    /// Prépare les images à venir (les photos suivantes d'un carrousel).
    public func prefetch(_ urls: [URL]) {
        for url in urls where cached(url) == nil && running[url] == nil {
            Task { _ = await image(url) }
        }
    }

    private nonisolated static func downsample(_ data: Data, maxPixel: Int) -> UIImage? {
        guard let source = CGImageSourceCreateWithData(data as CFData, [kCGImageSourceShouldCache: false] as CFDictionary) else {
            return nil
        }
        let options: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceShouldCacheImmediately: true,
            kCGImageSourceThumbnailMaxPixelSize: maxPixel,
        ]
        guard let image = CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary) else { return nil }
        return UIImage(cgImage: image)
    }
}

/// Une image d'œuvre, servie par `DinizImageStore` : affichée immédiatement si elle est déjà prête.
public struct DinizCachedImage: View {
    private let url: URL
    private let fills: Bool
    @State private var image: UIImage?

    /// - Parameter fills: remplir le cadre (rogné) ; sinon l'image entière y tient.
    public init(url: URL, fills: Bool) {
        self.url = url
        self.fills = fills
    }

    public var body: some View {
        Group {
            if let shown = image ?? DinizImageStore.shared.cached(url) {
                Image(uiImage: shown)
                    .resizable()
                    .aspectRatio(contentMode: fills ? .fill : .fit)
            } else {
                Color.clear
            }
        }
        .task(id: url) {
            if image == nil { image = await DinizImageStore.shared.image(url) }
        }
    }
}

import AVFoundation
import SwiftUI
import UIKit

/// Aperçu d'une vidéo : sa première image, extraite à la demande et gardée en mémoire.
public struct VideoThumbnail: View {
    private let url: URL
    private let playMarkSize: CGFloat
    @State private var image: UIImage?

    /// - Parameter playMarkSize: la taille du signe « lecture » posé au centre (plus petit sur une vignette).
    public init(url: URL, playMarkSize: CGFloat = 18) {
        self.url = url
        self.playMarkSize = playMarkSize
    }

    public var body: some View {
        ZStack {
            if let image {
                Image(uiImage: image).resizable().scaledToFill()
            }
            Image(systemName: "play.fill")
                .font(.system(size: playMarkSize, weight: .semibold))
                .foregroundStyle(.white)
                .shadow(color: .black.opacity(0.5), radius: 4)
        }
        .task(id: url) { image = await Self.frame(of: url) }
        .accessibilityHidden(true)
    }

    @MainActor private static let cache = NSCache<NSURL, UIImage>()

    @MainActor
    private static func frame(of url: URL) async -> UIImage? {
        if let cached = cache.object(forKey: url as NSURL) { return cached }
        let generator = AVAssetImageGenerator(asset: AVURLAsset(url: url))
        generator.appliesPreferredTrackTransform = true
        generator.maximumSize = CGSize(width: 480, height: 480)
        guard let (cgImage, _) = try? await generator.image(at: CMTime(seconds: 0.1, preferredTimescale: 600)) else { return nil }
        let image = UIImage(cgImage: cgImage)
        cache.setObject(image, forKey: url as NSURL)
        return image
    }
}

import SwiftUI
import DinizDomain

/// Ligne d'œuvre compacte : vignette, titre en serif, créateur, aura + et − séparées.
/// Bibliothèque d'un salon ; réutilisable en widget (profil, tableau de bord).
public struct WorkRow: View {
    private let work: Work
    private let rank: Int?

    public init(work: Work, rank: Int? = nil) {
        self.work = work
        self.rank = rank
    }

    public var body: some View {
        HStack(spacing: DinizSpacing.lg) {
            if let rank {
                Text("\(rank)")
                    .font(DinizFont.interface(DinizFontSize.workTitle, weight: .bold))
                    .foregroundStyle(DinizPalette.textPrimary)
                    .frame(width: 24)
            }
            WorkThumbnail(media: work.media)
            VStack(alignment: .leading, spacing: DinizSpacing.xs) {
                Text(work.title)
                    .font(DinizFont.oeuvre(DinizFontSize.workTitle))
                    .foregroundStyle(DinizPalette.textPrimary)
                    .lineLimit(1)
                Text(work.creatorName)
                    .font(DinizFont.interface(DinizFontSize.body))
                    .foregroundStyle(DinizPalette.textSecondary)
                    .lineLimit(1)
            }
            Spacer(minLength: 0)
            VStack(alignment: .trailing, spacing: DinizSpacing.xs) {
                HStack(spacing: DinizSpacing.sm) {
                    Text("+ \(work.aura.plus)")
                        .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .bold))
                        .foregroundStyle(DinizPalette.textPrimary)
                    Text("− \(work.aura.minus)")
                        .font(DinizFont.interface(DinizFontSize.body))
                        .foregroundStyle(DinizPalette.textSecondary)
                }
                if work.aura.contested {
                    Text("CONTESTÉ")
                        .font(DinizFont.interface(DinizFontSize.label, weight: .medium))
                        .dinizTracking(1)
                        .foregroundStyle(DinizPalette.auraText)
                        .padding(.horizontal, DinizSpacing.sm)
                        .padding(.vertical, 2)
                        .overlay(Rectangle().strokeBorder(DinizPalette.aura, lineWidth: 1))
                }
            }
        }
        .padding(.vertical, DinizSpacing.md)
        .contentShape(Rectangle())
        .overlay(alignment: .bottom) {
            Rectangle().fill(DinizPalette.border).frame(height: 1)
        }
        .accessibilityElement(children: .combine)
    }
}

/// Vignette d'œuvre : image recadrée, ou couleur dominante et symbole lecture pour une vidéo.
public struct WorkThumbnail: View {
    private let media: WorkMedia
    private let size: CGSize

    public init(media: WorkMedia, size: CGSize = CGSize(width: 56, height: 72)) {
        self.media = media
        self.size = size
    }

    public var body: some View {
        ZStack {
            Color(dinizHexString: media.dominantColorHex) ?? DinizPalette.surfaceRaised
            if media.kind == .image {
                AsyncImage(url: media.thumbnailURL) { phase in
                    if let image = phase.image { image.resizable().scaledToFill() } else { Color.clear }
                }
            } else {
                Image(systemName: "play.fill").foregroundStyle(.white)
            }
        }
        .frame(width: size.width, height: size.height)
        .clipShape(RoundedRectangle(cornerRadius: DinizRadius.sm))
    }
}

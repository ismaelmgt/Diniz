import SwiftUI
import DinizDomain

/// La rangée en haut de Messages : d'abord les directs en cours (contour rouge, « DIRECT »), puis les artistes que je
/// suis qui ont publié des stories (et les miennes) ; on en publie une depuis le « + » du profil. Des vignettes verticales, pas des ronds, dont le contour est coupé en un arc par story.
public struct GenesisRail: View {
    let center: GenesisCenter
    @State private var watching: GenesisRailEntry?
    @State private var watchingLive: LiveStream?
    @Environment(\.dinizStreams) private var streams
    @Environment(\.dinizLive) private var liveScreens

    public init(center: GenesisCenter) {
        self.center = center
    }

    public var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(alignment: .top, spacing: DinizSpacing.md) {
                if let streams, liveScreens != nil {
                    ForEach(streams.live.filter { !$0.isMine }) { stream in
                        Button { watchingLive = stream } label: { liveCard(stream) }
                            .buttonStyle(.plain)
                            .accessibilityLabel(String(localized: "\(stream.creator.displayName) est en direct"))
                    }
                }
                ForEach(center.rail) { entry in
                    Button { watching = entry } label: { card(entry) }
                        .buttonStyle(.plain)
                        .accessibilityLabel(label(entry))
                }
            }
            .padding(.horizontal, DinizSpacing.xl)
            .padding(.top, 9)  // la pastille « Direct » dépasse du haut des vignettes
        }
        .task { await center.loadRail() }
        // Les directs qui commencent ou finissent apparaissent d'eux-mêmes, tant que la rangée est à l'écran.
        .task { await streams?.follow() }
        .fullScreenCover(item: $watchingLive) { stream in
            Group { liveScreens?.viewer(stream) { watchingLive = nil } }
                .dinizLayer(.reading)
        }
        .fullScreenCover(item: $watching) { entry in
            GenesisViewer(center: center, source: .creator(entry.creator)) { watching = nil }
                .dinizLayer(.reading)
        }
    }

    /// Un direct en cours : une image du direct (sa photo de profil en attendant), un contour rouge et « Direct ».
    private func liveCard(_ stream: LiveStream) -> some View {
        VStack(spacing: 6) {
            ZStack {
                DinizPalette.surfaceRaised
                if let url = stream.creator.avatarURL {
                    DinizCachedImage(url: url, fills: true)
                } else {
                    DinizAvatar(url: nil, name: stream.creator.displayName, size: 46)
                }
                // Une image du direct, renouvelée toutes les dix secondes (sa photo dessous le temps qu'elle arrive).
                if let snapshot = stream.snapshotURL {
                    DinizCachedImage(url: snapshot, fills: true).id(snapshot)
                }
            }
            .frame(width: 64, height: 92)
            .clipShape(RoundedRectangle(cornerRadius: 16))
            .allowsHitTesting(false)
            .overlay { RoundedRectangle(cornerRadius: 16).strokeBorder(DinizPalette.live, lineWidth: 2.5) }
            .overlay(alignment: .top) { LiveTag().offset(y: -8) }
            Text(firstName(stream.creator.displayName))
                .font(DinizFont.interface(DinizFontSize.caption, weight: .semibold))
                .foregroundStyle(DinizPalette.textPrimary)
                .lineLimit(1)
        }
        .frame(width: 64)
        .contentShape(Rectangle())
    }

    private func card(_ entry: GenesisRailEntry) -> some View {
        let unseen = entry.unseen > 0
        return VStack(spacing: 6) {
            AsyncImage(url: entry.cover.posterURL ?? entry.cover.thumbnailURL) { phase in
                if let image = phase.image {
                    image.resizable().scaledToFill()
                } else {
                    Rectangle().fill(DinizPalette.surfaceRaised)
                }
            }
            .frame(width: 64, height: 92)
            .clipShape(RoundedRectangle(cornerRadius: 16))
            // Rognée à l'œil, une image étirée pour remplir capterait encore les touchers hors du cadre (une couverture
            // en paysage ouvrait la story de la vignette voisine) : le toucher revient à la vignette entière.
            .allowsHitTesting(false)
            .overlay { SegmentedBorder(total: entry.fragments, seen: entry.fragments - entry.unseen) }
            Text(entry.isMe ? String(localized: "Toi") : firstName(entry.creator.displayName))
                .font(DinizFont.interface(DinizFontSize.caption, weight: unseen ? .semibold : .regular))
                .foregroundStyle(unseen ? DinizPalette.textPrimary : DinizPalette.textMuted)
                .lineLimit(1)
        }
        .frame(width: 64)
        .contentShape(Rectangle())
    }

    private func firstName(_ name: String) -> String {
        name.split(separator: " ").first.map(String.init) ?? name
    }

    private func label(_ entry: GenesisRailEntry) -> String {
        let who = entry.isMe ? String(localized: "Ta story") : String(localized: "Story de \(entry.creator.displayName)")
        return entry.unseen > 0 ? "\(who), \(String(localized: "\(entry.unseen) à voir"))" : who
    }
}

/// Le contour d'une vignette, coupé en autant d'arcs que de stories (douze au plus) : violets pour celles à voir, gris
/// pour celles déjà vues. Le nombre se lit dans le cadre, sans rien poser sur l'image.
private struct SegmentedBorder: View {
    let total: Int
    let seen: Int

    private static let radius: CGFloat = 16
    /// L'écart entre deux arcs, bouts arrondis compris (ils mangent la moitié de l'épaisseur de chaque côté).
    private static let gap: CGFloat = 6.5

    var body: some View {
        let count = min(max(total, 1), 12)
        let watched = min(max(seen, 0), count)
        let width: CGFloat = watched < count ? 2.5 : 1.5
        GeometryReader { box in
            let shape = RoundedRectangle(cornerRadius: Self.radius).inset(by: width / 2)
            let inner = CGSize(width: box.size.width - width, height: box.size.height - width)
            let radius = Self.radius - width / 2
            let perimeter = 2 * (inner.width + inner.height) - 8 * radius + 2 * .pi * radius
            let segment = perimeter / CGFloat(count)
            let style = count > 1
                ? StrokeStyle(lineWidth: width, lineCap: .round, dash: [segment - Self.gap, Self.gap])
                : StrokeStyle(lineWidth: width)
            ZStack {
                if watched > 0 {
                    shape.trim(from: 0, to: CGFloat(watched) / CGFloat(count))
                        .stroke(DinizPalette.textMuted.opacity(0.45), style: style)
                }
                if watched < count {
                    shape.trim(from: CGFloat(watched) / CGFloat(count), to: 1)
                        .stroke(DinizPalette.aura, style: style)
                }
            }
        }
        .accessibilityHidden(true)
    }
}

/// La petite pastille « Direct », posée sur le haut d'une vignette ou d'une photo de profil.
struct LiveTag: View {
    var body: some View {
        HStack(spacing: 4) {
            Circle().fill(.white).frame(width: 5, height: 5)
            Text("Direct").font(DinizFont.interface(DinizFontSize.label, weight: .semibold))
        }
        .foregroundStyle(.white)
        .padding(.horizontal, 7)
        .frame(height: 18)
        .background(Capsule().fill(DinizPalette.live))
        .overlay(Capsule().strokeBorder(DinizPalette.background, lineWidth: 2))
        .accessibilityHidden(true)
    }
}

import SwiftUI
import DinizDomain

/// Grille d'œuvres d'un atelier : trois colonnes, vignettes au format portrait. Réutilisable en widget.
public struct WorkGrid: View {
    private let works: [Work]
    private let onOpen: (Work) -> Void
    private let onStats: ((Work) -> Void)?
    private let pinned: [String]
    private let onPin: ((Work) -> Void)?
    /// iPad : la largeur de la grille, d'où son nombre de colonnes (trois sur iPhone).
    @State private var width: CGFloat = 0
    @Environment(\.horizontalSizeClass) private var sizeClass

    /// Trois colonnes ; sur iPad, une colonne de plus par tranche de 190 points, cinq au plus.
    private var columns: [GridItem] {
        let count = sizeClass == .regular ? min(5, max(3, Int(width / 190))) : 3
        return Array(repeating: GridItem(.flexible(), spacing: 2), count: count)
    }

    /// - Parameters:
    ///   - onStats: petit bouton « statistiques » sur chaque vignette, seulement dans mon propre atelier.
    ///   - pinned: œuvres épinglées en tête de l'atelier (un repère discret les signale).
    ///   - onPin: épingler ou désépingler par un appui long, seulement dans mon propre atelier.
    public init(
        works: [Work], onOpen: @escaping (Work) -> Void, onStats: ((Work) -> Void)? = nil,
        pinned: [String] = [], onPin: ((Work) -> Void)? = nil
    ) {
        self.works = works
        self.onOpen = onOpen
        self.onStats = onStats
        self.pinned = pinned
        self.onPin = onPin
    }

    public var body: some View {
        LazyVGrid(columns: columns, spacing: 2) {
            ForEach(works) { work in
                Button { onOpen(work) } label: {
                    (Color(dinizHexString: work.media.dominantColorHex) ?? DinizPalette.surfaceRaised)
                        .overlay {
                            // L'image remplit la case en débordant ; seule la case reçoit le toucher, sinon on ouvrirait
                            // l'œuvre voisine en touchant le débord.
                            Group {
                                if work.habillage != nil {
                                    // Un morceau seul : on le reconnaît d'un coup d'œil, toujours le disque dans sa pochette
                                    // (sa photo dessus), quel que soit l'habillage de sa page.
                                    HabillageView(habillage: .pochette, coverURL: work.media.thumbnailURL, title: work.title, isPlaying: false)
                                        .padding(6)
                                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                                        // Un fond clair : le disque noir s'y détache.
                                        .background(Color(dinizHex: 0xECE9E4))
                                } else if work.media.kind == .image {
                                    AsyncImage(url: work.media.thumbnailURL) { phase in
                                        if let image = phase.image { image.resizable().scaledToFill() } else { Color.clear }
                                    }
                                } else {
                                    VideoThumbnail(url: work.media.thumbnailURL)
                                }
                            }
                            // Une œuvre sensible : floutée dans les grilles aussi, son avertissement par-dessus.
                            .blur(radius: work.warning != nil ? 18 : 0)
                            .allowsHitTesting(false)
                        }
                        .overlay {
                            if work.warning != nil {
                                Image(systemName: "eye.slash")
                                    .font(.system(size: 18, weight: .semibold))
                                    .foregroundStyle(.white)
                                    .shadow(color: .black.opacity(0.5), radius: 3)
                                    .accessibilityLabel("Contenu sensible")
                            }
                        }
                        .aspectRatio(3 / 4, contentMode: .fit)
                        .clipped()
                        .contentShape(Rectangle())
                        .overlay(alignment: .bottom) {
                            // L'aura d'abord, entière ; l'étiquette du domaine prend ce qui reste, sans la couvrir.
                            HStack(alignment: .bottom, spacing: DinizSpacing.xs) {
                                Text("+ \(work.aura.plus)")
                                    .font(DinizFont.interface(DinizFontSize.caption, weight: .bold))
                                    .foregroundStyle(.white)
                                    .shadow(color: .black.opacity(0.6), radius: 3)
                                    .fixedSize()
                                Spacer(minLength: 0)
                                // Étiquette discrète : le domaine de l'œuvre.
                                if let domain = work.domain {
                                    Text(domain.label)
                                        .font(DinizFont.interface(DinizFontSize.label, weight: .semibold))
                                        .lineLimit(1)
                                        .minimumScaleFactor(0.8)
                                        .foregroundStyle(.white)
                                        .padding(.horizontal, 5)
                                        .padding(.vertical, 1)
                                        .background(Capsule().fill(.black.opacity(0.45)))
                                }
                            }
                            .padding(DinizSpacing.xs)
                        }
                }
                .buttonStyle(.plain)
                .accessibilityLabel("\(work.title), \(work.aura.plus) points d'aura")
                .contextMenu {
                    if let onPin {
                        let isPinned = pinned.contains(work.id)
                        Button(isPinned ? String(localized: "Désépingler") : String(localized: "Épingler en haut"), systemImage: isPinned ? "pin.slash" : "pin") {
                            onPin(work)
                        }
                    }
                }
                .overlay(alignment: .topLeading) {
                    if pinned.contains(work.id) {
                        Image(systemName: "pin.fill")
                            .font(.system(size: 10, weight: .semibold))
                            .foregroundStyle(.white)
                            .frame(width: 22, height: 22)
                            .background(Circle().fill(.black.opacity(0.45)))
                            .padding(DinizSpacing.xs + 2)
                            .accessibilityLabel("Épinglée")
                    } else if work.gallery.count > 1 {
                        Image(systemName: "square.on.square.fill")
                            .font(.system(size: 13, weight: .semibold))
                            .foregroundStyle(.white)
                            .shadow(color: .black.opacity(0.6), radius: 3)
                            .padding(DinizSpacing.sm)
                            .accessibilityLabel("\(work.gallery.count) photos")
                    }
                }
                .overlay(alignment: .topTrailing) {
                    if let onStats {
                        Button { onStats(work) } label: {
                            Image(systemName: "chart.bar.fill")
                                .font(.system(size: 11, weight: .semibold))
                                .foregroundStyle(.white)
                                .frame(width: 26, height: 26)
                                .background(Circle().fill(.black.opacity(0.45)))
                                .frame(width: 44, height: 44)
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel("Statistiques de \(work.title)")
                    }
                }
            }
        }
        .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
    }
}

/// Le repère d'une épingle, en haut à gauche d'une œuvre, d'un fil ou d'une collaboration épinglés.
public struct DinizPinMark: View {
    public init() {}

    public var body: some View {
        Image(systemName: "pin.fill")
            .font(.system(size: 10, weight: .semibold))
            .foregroundStyle(.white)
            .frame(width: 22, height: 22)
            .background(Circle().fill(.black.opacity(0.45)))
            .padding(DinizSpacing.xs + 2)
            .accessibilityLabel("Épinglé")
    }
}

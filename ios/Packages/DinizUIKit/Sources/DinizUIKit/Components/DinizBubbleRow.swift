import SwiftUI

/// Une bulle de la rangée : une image (ou un signe), un nom, et un nombre de nouveautés.
public struct DinizBubble: Identifiable, Hashable {
    /// Une case de mosaïque : une image, ou à défaut un signe.
    public struct Tile: Hashable {
        public let imageURL: URL?
        public let systemImage: String

        public init(imageURL: URL?, systemImage: String) {
            self.imageURL = imageURL
            self.systemImage = systemImage
        }
    }

    public let id: String
    public let title: String
    public let imageURL: URL?
    /// Quatre cases en mosaïque (2 × 2), à la place d'une seule image.
    public let mosaic: [Tile]
    public let systemImage: String
    public let badge: Int

    public init(id: String, title: String, imageURL: URL? = nil, mosaic: [Tile] = [], systemImage: String, badge: Int = 0) {
        self.id = id
        self.title = title
        self.imageURL = imageURL
        self.mosaic = mosaic
        self.systemImage = systemImage
        self.badge = badge
    }
}

/// Rangée de bulles (salons, rubriques des projets) : chaque bulle a son image ou son signe,
/// celle qui est ouverte est cerclée de noir.
public struct DinizBubbleRow: View {
    private let items: [DinizBubble]
    private let selection: String?
    private let onSelect: (String) -> Void

    public init(_ items: [DinizBubble], selection: String?, onSelect: @escaping (String) -> Void) {
        self.items = items
        self.selection = selection
        self.onSelect = onSelect
    }

    public var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(alignment: .top, spacing: DinizSpacing.md) {
                ForEach(items) { item in
                    Button { onSelect(item.id) } label: { bubble(item, selected: item.id == selection) }
                        .buttonStyle(.plain)
                        .accessibilityLabel(item.badge > 0 ? item.title + ", " + String(localized: "\(item.badge) nouveautés") : item.title)
                        .accessibilityAddTraits(item.id == selection ? .isSelected : [])
                }
            }
            .padding(.horizontal, DinizSpacing.xl)
            .padding(.vertical, 4)
        }
    }

    /// Quatre cases : chacune son image, ou son signe.
    private func mosaic(_ tiles: [DinizBubble.Tile]) -> some View {
        Grid(horizontalSpacing: 1.5, verticalSpacing: 1.5) {
            ForEach(0..<2, id: \.self) { row in
                GridRow {
                    ForEach(0..<2, id: \.self) { column in
                        let index = row * 2 + column
                        Color.clear
                            .overlay {
                                if index < tiles.count, let url = tiles[index].imageURL {
                                    DinizCachedImage(url: url, fills: true)
                                } else {
                                    ZStack {
                                        DinizPalette.surfaceRaised
                                        if index < tiles.count {
                                            Image(systemName: tiles[index].systemImage)
                                                .font(.system(size: 11, weight: .medium))
                                                .foregroundStyle(DinizPalette.textPrimary)
                                        }
                                    }
                                }
                            }
                            .clipped()
                    }
                }
            }
        }
        .background(DinizPalette.background)
    }

    private func bubble(_ item: DinizBubble, selected: Bool) -> some View {
        VStack(spacing: 7) {
            ZStack {
                Circle().fill(DinizPalette.surfaceRaised)
                if item.mosaic.count > 1 {
                    mosaic(item.mosaic)
                } else if let url = item.imageURL {
                    DinizCachedImage(url: url, fills: true)
                } else {
                    Image(systemName: item.systemImage)
                        .font(.system(size: 22, weight: .regular))
                        .foregroundStyle(DinizPalette.textPrimary)
                }
            }
            .frame(width: 60, height: 60)
            .clipShape(Circle())
            .padding(4)
            .overlay(Circle().strokeBorder(selected ? DinizPalette.textPrimary : Color.clear, lineWidth: 2))
            .overlay(alignment: .topTrailing) {
                if item.badge > 0 {
                    Text("\(item.badge)")
                        .font(DinizFont.interface(DinizFontSize.label, weight: .bold))
                        .foregroundStyle(DinizPalette.onPrimary)
                        .padding(.horizontal, 5)
                        .frame(minWidth: 20, minHeight: 20)
                        .background(Capsule().fill(DinizPalette.textPrimary))
                        .overlay(Capsule().strokeBorder(DinizPalette.background, lineWidth: 2))
                }
            }
            Text(item.title)
                .font(DinizFont.interface(DinizFontSize.caption, weight: selected ? .bold : .regular))
                .foregroundStyle(selected ? DinizPalette.textPrimary : DinizPalette.textSecondary)
                .lineLimit(1)
                .fixedSize()
        }
        .frame(minWidth: 68)
        .contentShape(Rectangle())
    }
}

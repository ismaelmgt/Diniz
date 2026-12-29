import SwiftUI
import DinizDomain

/// Les trois fils d'un onglet, en tête : Pour toi · Abonnements · Récent ; celui affiché est souligné. Le même en haut
/// de Général et d'Infinite. Chaque mot se touche sur 44 pt de haut et une marge de côté, pas seulement sur son texte.
public struct DinizModeTabs: View {
    private let selected: FeedMode
    private let onMedia: Bool
    private let onSelect: (FeedMode) -> Void

    /// - Parameter onMedia: posé sur une œuvre en plein écran (texte blanc, ombré).
    public init(selected: FeedMode, onMedia: Bool = false, onSelect: @escaping (FeedMode) -> Void) {
        self.selected = selected
        self.onMedia = onMedia
        self.onSelect = onSelect
    }

    public var body: some View {
        HStack(spacing: 0) {
            ForEach(FeedMode.allCases) { mode in
                let isSelected = selected == mode
                Button {
                    onSelect(mode)
                } label: {
                    Text(mode.label)
                        .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: isSelected ? .semibold : .regular))
                        .foregroundStyle(onMedia ? Color.white.opacity(isSelected ? 1 : 0.7) : (isSelected ? DinizPalette.textPrimary : DinizPalette.textSecondary))
                        // Un mot long se resserre : les trois fils restent sur une ligne, dans toutes les langues.
                        .lineLimit(1)
                        .minimumScaleFactor(0.7)
                        .padding(.bottom, 3)
                        .overlay(alignment: .bottom) {
                            if isSelected {
                                Rectangle().fill(onMedia ? Color.white : DinizPalette.textPrimary).frame(height: 2)
                            }
                        }
                        .padding(.horizontal, DinizSpacing.sm)
                        .frame(minHeight: 44)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(isSelected ? .isSelected : [])
            }
        }
        .shadow(color: .black.opacity(onMedia ? 0.4 : 0), radius: 6)
        .padding(.vertical, DinizSpacing.xs)
    }
}

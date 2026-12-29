import SwiftUI

/// Filtre (domaines, catégories). Actif : plein, couleur du texte principal. Inactif : simple contour.
public struct DinizChip: View {
    private let title: String
    private let isSelected: Bool
    private let action: () -> Void

    public init(_ title: String, isSelected: Bool, action: @escaping () -> Void) {
        self.title = title
        self.isSelected = isSelected
        self.action = action
    }

    public var body: some View {
        Button(action: action) {
            Text(title)
                .font(DinizFont.interface(DinizFontSize.body, weight: isSelected ? .semibold : .regular))
                .foregroundStyle(isSelected ? DinizPalette.onPrimary : DinizPalette.textPrimary)
                .padding(.horizontal, DinizSpacing.lg)
                .frame(minHeight: 36)
                .background {
                    Capsule()
                        .fill(isSelected ? DinizPalette.textPrimary : Color.clear)
                        .overlay(Capsule().strokeBorder(isSelected ? Color.clear : DinizPalette.border, lineWidth: 1))
                }
                .contentShape(Capsule())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(isSelected ? .isSelected : [])
    }
}

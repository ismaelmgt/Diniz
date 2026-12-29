import SwiftUI

/// En-tête d'onglet : petite étiquette espacée (optionnelle), grand titre, actions à droite.
public struct DinizScreenHeader<Trailing: View>: View {
    private let label: String?
    private let title: String
    private let trailing: Trailing

    public init(_ title: String, label: String? = nil, @ViewBuilder trailing: () -> Trailing) {
        self.title = title
        self.label = label
        self.trailing = trailing()
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: DinizSpacing.xs) {
            if let label {
                Text(label.uppercased())
                    .font(DinizFont.interface(DinizFontSize.label, weight: .medium))
                    .dinizTracking(2)
                    .foregroundStyle(DinizPalette.textSecondary)
            }
            HStack(alignment: .firstTextBaseline) {
                Text(title)
                    .font(DinizFont.interface(DinizFontSize.display, weight: .bold))
                    .dinizTracking(-1.5)
                    .foregroundStyle(DinizPalette.textPrimary)
                    .accessibilityAddTraits(.isHeader)
                Spacer()
                trailing
                    .foregroundStyle(DinizPalette.textPrimary)
            }
        }
        .padding(.horizontal, DinizSpacing.xl)
        .padding(.top, DinizSpacing.md)
    }
}

extension DinizScreenHeader where Trailing == EmptyView {
    public init(_ title: String, label: String? = nil) {
        self.init(title, label: label) { EmptyView() }
    }
}

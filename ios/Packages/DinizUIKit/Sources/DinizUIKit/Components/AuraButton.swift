import SwiftUI

/// Bouton Aura : le seul élément de l'interface qui porte le dégradé Aube du logo.
public struct AuraButton: View {
    public enum Style: Sendable {
        /// Rond, icône seule (colonne d'actions du fil).
        case icon
        /// Avec libellé (panneau de don, direct) : variante profonde pour un texte blanc lisible.
        case label(String)
    }

    private let style: Style
    private let action: () -> Void

    public init(_ style: Style, action: @escaping () -> Void) {
        self.style = style
        self.action = action
    }

    public var body: some View {
        Button(action: action) {
            switch style {
            case .icon:
                AuraSparkleShape()
                    .fill(.white)
                    .frame(width: 24, height: 24)
                    .frame(width: 56, height: 56)
                    .background(Circle().fill(gradient(DinizGradient.aube)))
            case .label(let title):
                HStack(spacing: DinizSpacing.sm) {
                    AuraSparkleShape()
                        .fill(.white)
                        .frame(width: 18, height: 18)
                    Text(title)
                }
                .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                .foregroundStyle(.white)
                .frame(maxWidth: .infinity, minHeight: 48)
                .background(Capsule().fill(gradient(DinizGradient.aubeTexte)))
            }
        }
        .buttonStyle(.plain)
        .accessibilityLabel(accessibilityTitle)
    }

    private var accessibilityTitle: String {
        switch style {
        case .icon: String(localized: "Donner de l'aura")
        case .label(let title): title
        }
    }

    private func gradient(_ colors: [Color]) -> LinearGradient {
        LinearGradient(colors: colors, startPoint: .topLeading, endPoint: .bottomTrailing)
    }
}

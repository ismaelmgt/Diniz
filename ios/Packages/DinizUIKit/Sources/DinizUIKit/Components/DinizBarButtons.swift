import SwiftUI

/// Les boutons des barres de l'app (Fermer, Annuler, OK…) : posés tels quels, sans bulle ni ombre, dans la police de
/// l'app. Dans une barre d'outils, ajouter `.dinizPlain()` à l'élément : depuis iOS 26, le système y pose sinon une
/// bulle de verre.

/// Fermer : une croix en trait, comme les autres icônes ; toute la zone de 44 points réagit au toucher.
public struct DinizCloseButton: View {
    private let tint: Color
    private let action: () -> Void

    public init(tint: Color = DinizPalette.textPrimary, action: @escaping () -> Void) {
        self.tint = tint
        self.action = action
    }

    public var body: some View {
        Button(action: action) {
            Image(systemName: "xmark")
                .font(.system(size: 17, weight: .regular))
                .foregroundStyle(tint)
                .frame(width: 44, height: 44)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel("Fermer")
    }
}

/// Un mot dans une barre (Annuler, OK…) : du texte seul ; en gras pour l'action qui valide ; estompé quand il est
/// désactivé.
public struct DinizBarWord: View {
    private let title: Text
    private let isBold: Bool
    private let action: () -> Void
    @Environment(\.isEnabled) private var isEnabled

    public init(_ title: LocalizedStringKey, isBold: Bool = false, action: @escaping () -> Void) {
        self.title = Text(title)
        self.isBold = isBold
        self.action = action
    }

    /// Un mot déjà traduit (« Discuter », « Ajouter »…).
    public init(verbatim title: String, isBold: Bool = false, action: @escaping () -> Void) {
        self.title = Text(verbatim: title)
        self.isBold = isBold
        self.action = action
    }

    public var body: some View {
        Button(action: action) {
            title
                .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: isBold ? .semibold : .regular))
                .foregroundStyle(isEnabled ? DinizPalette.textPrimary : DinizPalette.textMuted)
                .lineLimit(1)
                // Le mot entier, toujours : la barre ne le coupe jamais en « A… ».
                .fixedSize()
                .padding(.horizontal, 4)
                .frame(minHeight: 44)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}

public extension ToolbarContent {
    /// Sans la bulle de verre que le système pose autour des boutons de barre (iOS 26, la version minimale de DINIZ).
    /// Pas de test de version ici : dans une barre d'outils, `if #available` ne se lie pas dans la version optimisée
    /// (le SDK n'exporte pas le symbole de `buildLimitedAvailability`).
    func dinizPlain() -> some ToolbarContent {
        sharedBackgroundVisibility(.hidden)
    }
}

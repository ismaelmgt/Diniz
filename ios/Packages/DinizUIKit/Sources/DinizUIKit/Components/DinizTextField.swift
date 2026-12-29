import SwiftUI

/// Champ de saisie de la charte : filet fin, texte principal. `secure` masque la saisie (mot de passe).
public struct DinizTextField: View {
    /// Rôle du champ pour le Trousseau et le remplissage automatique.
    public enum Kind: Sendable {
        case plain, username, password, newPassword
        /// Un nom qu'on donne (une collection…) : une majuscule en tête.
        case name
    }

    private let placeholder: String
    private let kind: Kind
    @Binding private var text: String

    public init(_ placeholder: String, text: Binding<String>, kind: Kind = .plain) {
        self.placeholder = placeholder
        self.kind = kind
        _text = text
    }

    public var body: some View {
        field
            .font(DinizFont.interface(DinizFontSize.bodyLarge))
            .foregroundStyle(DinizPalette.textPrimary)
            .textInputAutocapitalization(kind == .name ? .sentences : .never)
            .autocorrectionDisabled()
            .padding(.horizontal, DinizSpacing.lg)
            .frame(minHeight: 48)
            .overlay(RoundedRectangle(cornerRadius: DinizRadius.md).strokeBorder(DinizPalette.border, lineWidth: 1))
    }

    @ViewBuilder
    private var field: some View {
        switch kind {
        case .plain, .name: TextField(placeholder, text: $text)
        case .username: TextField(placeholder, text: $text).textContentType(.username)
        case .password: SecureField(placeholder, text: $text).textContentType(.password)
        case .newPassword: SecureField(placeholder, text: $text).textContentType(.newPassword)
        }
    }
}

import SwiftUI

/// Champ du parcours d'accueil : grand texte, simple filet dessous, préfixe facultatif (« @ »).
public struct DinizLineField: View {
    public enum Kind: Sendable {
        /// `code` : un code à recopier (code de secours) ; ni nom, ni identifiant : iOS n'y propose rien.
        /// `email` : une adresse e-mail ; `oneTimeCode` : le code à 6 chiffres reçu par e-mail (iOS le propose depuis Mail),
        /// sur le pavé de chiffres ASCII : un téléphone en arabe proposerait sinon « ١٢٣ », que le serveur ne lit pas.
        case plain, username, newPassword, password, code, email, oneTimeCode
    }

    private let placeholder: String
    private let prefix: String?
    private let kind: Kind
    @Binding private var text: String
    private var focus: FocusState<Bool>.Binding
    /// Mot de passe montré en clair (l'œil) ; masqué par défaut.
    @State private var isRevealed = false

    private var isPassword: Bool { kind == .newPassword || kind == .password }

    public init(_ placeholder: String, text: Binding<String>, prefix: String? = nil, kind: Kind = .plain, focus: FocusState<Bool>.Binding) {
        self.placeholder = placeholder
        self.prefix = prefix
        self.kind = kind
        _text = text
        self.focus = focus
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: DinizSpacing.sm) {
            HStack(spacing: 2) {
                if let prefix {
                    Text(prefix).foregroundStyle(text.isEmpty ? DinizPalette.textMuted : DinizPalette.textPrimary)
                }
                field
                    .focused(focus)
                    .textInputAutocapitalization(kind == .plain ? .words : .never)
                    .autocorrectionDisabled(kind != .plain)
                    .submitLabel(.continue)
                    // Un nom tapé part du côté de la langue ; un identifiant, un mot de passe ou un code (latins) partent
                    // de la gauche, collés au « @ ».
                    .multilineTextAlignment(kind == .plain ? DinizLanguage.readingAlignment : .leading)
                if isPassword { revealButton }
            }
            .font(DinizFont.interface(DinizFontSize.title * 0.85, weight: .semibold))
            .foregroundStyle(DinizPalette.textPrimary)
            Rectangle()
                .fill(focus.wrappedValue ? DinizPalette.textPrimary : DinizPalette.border)
                .frame(height: focus.wrappedValue ? 2 : 1)
                .animation(.easeOut(duration: 0.15), value: focus.wrappedValue)
        }
    }

    @ViewBuilder
    private var field: some View {
        switch kind {
        case .plain: TextField(placeholder, text: $text).textContentType(.name)
        case .username: TextField(placeholder, text: $text).textContentType(.username)
        case .newPassword, .password:
            let content: UITextContentType = kind == .newPassword ? .newPassword : .password
            if isRevealed {
                TextField(placeholder, text: $text).textContentType(content).keyboardType(.asciiCapable)
            } else {
                SecureField(placeholder, text: $text).textContentType(content)
            }
        case .code: TextField(placeholder, text: $text).textContentType(nil).keyboardType(.asciiCapable)
        case .email: TextField(placeholder, text: $text).textContentType(.emailAddress).keyboardType(.emailAddress)
        case .oneTimeCode: TextField(placeholder, text: $text).textContentType(.oneTimeCode).keyboardType(.asciiCapableNumberPad)
        }
    }

    /// L'œil : montrer ou masquer le mot de passe tapé, sans quitter le champ.
    private var revealButton: some View {
        Button {
            isRevealed.toggle()
            focus.wrappedValue = true
        } label: {
            Image(systemName: isRevealed ? "eye.slash" : "eye")
                .font(.system(size: 20, weight: .regular))
                .foregroundStyle(DinizPalette.textSecondary)
                .frame(width: 44, height: 44)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(isRevealed ? String(localized: "Masquer le mot de passe") : String(localized: "Afficher le mot de passe"))
    }
}

/// Avancement du parcours : un segment par étape, les étapes faites en plein.
public struct StepProgress: View {
    private let current: Int
    private let total: Int

    public init(current: Int, total: Int) {
        self.current = current
        self.total = total
    }

    public var body: some View {
        HStack(spacing: DinizSpacing.xs) {
            ForEach(0..<total, id: \.self) { index in
                Capsule()
                    .fill(index < current ? DinizPalette.textPrimary : DinizPalette.border)
                    .frame(height: 3)
            }
        }
        .animation(.easeOut(duration: 0.2), value: current)
        .accessibilityElement()
        .accessibilityLabel("Étape \(current) sur \(total)")
    }
}

/// Jauge du mot de passe : longueur minimale, puis solidité (longueur, phrase, variété).
public struct PasswordStrength: View {
    private let password: String
    public static let minimum = 10

    public init(password: String) {
        self.password = password
    }

    /// 0 à 3 segments pleins.
    private var level: Int {
        guard password.count >= Self.minimum else { return password.isEmpty ? 0 : 1 }
        let variety = [password.contains(" "), password.contains(where: \.isNumber), password.contains(where: \.isUppercase)]
            .filter { $0 }.count
        return password.count >= 16 || variety >= 2 ? 3 : 2
    }

    private var hint: String {
        let missing = Self.minimum - password.count
        if password.isEmpty { return String(localized: "10 caractères au moins. Une phrase marche bien.") }
        if missing > 0 { return missing == 1 ? String(localized: "Encore 1 caractère") : String(localized: "Encore \(missing) caractères") }
        return level == 3 ? String(localized: "Solide") : String(localized: "Correct. Plus long, il sera plus solide.")
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: DinizSpacing.sm) {
            HStack(spacing: DinizSpacing.xs) {
                ForEach(0..<3, id: \.self) { index in
                    Capsule()
                        .fill(index < level ? DinizPalette.textPrimary : DinizPalette.border)
                        .frame(height: 3)
                }
            }
            Text(hint)
                .font(DinizFont.interface(DinizFontSize.body))
                .foregroundStyle(DinizPalette.textSecondary)
        }
        .animation(.easeOut(duration: 0.15), value: level)
    }
}

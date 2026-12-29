import SwiftUI
import UIKit
import DinizDomain
import DinizUIKit

/// Parcours d'accueil obligatoire : on n'entre dans DINIZ qu'avec un compte.
/// Accueil, puis une question par écran (identifiant, nom, mot de passe) ou la connexion en deux temps.
public struct OnboardingScreen: View {
    @Bindable private var session: SessionViewModel
    /// Le serveur de DINIZ : ses pages publiques des Conditions et de la Politique de confidentialité.
    private let serverURL: URL?
    @State private var password = ""
    /// À l'inscription, le mot de passe retapé : il doit être identique au premier.
    @State private var confirmation = ""
    @State private var code = ""
    @State private var copied = false
    @FocusState private var focused: Bool
    @FocusState private var secondFocused: Bool

    public init(session: SessionViewModel, serverURL: URL? = nil) {
        self.session = session
        self.serverURL = serverURL
    }

    public var body: some View {
        Group {
            switch session.step {
            case .welcome: welcome
            case .signUpHandle: signUpHandle
            case .signUpName: signUpName
            case .signUpEmail: signUpEmail
            case .signUpEmailCode(let email): signUpEmailCode(email)
            case .signUpPassword: signUpPassword
            case .logInHandle: logInHandle
            case .logInPassword(let name): logInPassword(name)
            case .recover(let name): recover(name)
            case .recoverByEmail(let name): recoverByEmail(name)
            case .recoveryCodes(let codes): recoveryCodes(codes)
            }
        }
        // iPad : l'accueil et ses formulaires dans une colonne, des boutons à taille de main.
        .dinizTabletColumn(DinizTablet.formWidth)
        .background(DinizPalette.background.ignoresSafeArea())
        // Un glissé vers le bas referme le clavier, sur chaque étape.
        .dinizSwipeDownClosesKeyboard()
        .animation(.easeOut(duration: 0.2), value: session.step)
        .onChange(of: session.step) { _, step in
            // Chaque étape repart d'un champ vide : le mot de passe raté de la connexion ne devient pas le nouveau.
            password = ""
            if step != .signUpPassword { confirmation = "" }
            // Le code d'inscription survit à l'étape du mot de passe : refusé à la création du compte, il revient tel
            // quel à son étape (Retour), pour être corrigé.
            if !isRecover(step), !isEmailCode(step), step != .signUpPassword { code = "" }
            // Le champ de l'étape précédente quitte l'écran en gardant `focused` à vrai : le redire n'y change rien et
            // le clavier tombait. On le rend donc au champ de la nouvelle étape au tour suivant, une fois celui-ci posé.
            focused = false
            secondFocused = false
            guard step != .welcome, !isRecoveryCodes(step) else { return }
            Task { @MainActor in focused = true }
        }
        .onChange(of: session.status) { _, status in
            if case .signedIn = status { password = ""; confirmation = "" }  // le mot de passe ne reste pas en mémoire de l'écran
        }
    }

    // MARK: - Accueil

    private var welcome: some View {
        VStack(spacing: DinizSpacing.md) {
            Spacer()
            Image("LionAube")
                .resizable()
                .scaledToFit()
                .frame(width: 120, height: 120)
                .accessibilityHidden(true)
            Text("Diniz")
                .font(DinizFont.interface(DinizFontSize.display, weight: .bold))
                .dinizTracking(4)
                .foregroundStyle(DinizPalette.textPrimary)
                .accessibilityAddTraits(.isHeader)
            Spacer()
            if let message = session.message { note(message) }
            VStack(spacing: DinizSpacing.md) {
                primary(String(localized: "Créer un compte")) { session.start(.signUp) }
                secondary(String(localized: "J'ai déjà un compte")) { session.start(.logIn) }
            }
        }
        .padding(.horizontal, DinizSpacing.xl)
        .padding(.bottom, DinizSpacing.xl)
    }

    // MARK: - Inscription

    private var signUpHandle: some View {
        StepLayout(
            step: 1, of: stepCount, title: String(localized: "Choisis ton identifiant"),
            hint: String(localized: "C'est ton nom public sur Diniz. Lettres minuscules, chiffres, _ et ."),
            onBack: { session.back() }, message: session.message,
            action: (String(localized: "Continuer"), session.handleStatus == .available, { Task { await session.continueFromHandle() } })
        ) {
            DinizLineField(String(localized: "identifiant"), text: $session.handle, prefix: "@", kind: .username, focus: $focused)
                .onSubmit { Task { await session.continueFromHandle() } }
            handleStatusLine
        }
    }

    @ViewBuilder
    private var handleStatusLine: some View {
        switch session.handleStatus {
        case .idle: EmptyView()
        case .checking: status(String(localized: "Vérification…"), tone: DinizPalette.textMuted)
        case .available: status(String(localized: "✓ Disponible"), tone: DinizPalette.textPrimary)
        case .taken: status(String(localized: "Déjà pris. Essaie une variante."), tone: DinizPalette.auraText)
        case .invalid: status(String(localized: "3 à 30 caractères : a-z, 0-9, _ et ."), tone: DinizPalette.auraText)
        case .refused(let reason): status(reason, tone: DinizPalette.auraText)
        case .unreachable: status(String(localized: "Le serveur est injoignable."), tone: DinizPalette.auraText)
        }
    }

    private var signUpName: some View {
        StepLayout(
            step: 2, of: stepCount, title: String(localized: "Comment veux-tu qu'on t'appelle ?"),
            hint: String(localized: "Ton nom affiché, à côté de tes œuvres. Tu pourras le changer."),
            onBack: { session.back() }, message: session.message,
            action: (String(localized: "Continuer"), !session.displayName.trimmingCharacters(in: .whitespaces).isEmpty, { session.continueFromName() })
        ) {
            DinizLineField(String(localized: "Nom affiché"), text: $session.displayName, focus: $focused)
                .onSubmit { session.continueFromName() }
        }
    }

    /// Quatre étapes avec l'adresse e-mail, trois sans.
    private var stepCount: Int { session.canRecoverByEmail ? 4 : 3 }

    private var signUpEmail: some View {
        StepLayout(
            step: 3, of: stepCount, title: String(localized: "Ton adresse e-mail"),
            hint: String(localized: "On t'envoie un code pour la vérifier. Elle reste privée et te permet de retrouver ton compte."),
            onBack: { session.back() }, message: session.message,
            action: (
                session.isSending ? String(localized: "Envoi…") : String(localized: "Recevoir le code"),
                session.email.contains("@") && session.email.contains(".") && !session.isSending,
                { Task { await session.sendEmailCode() } }
            )
        ) {
            DinizLineField(String(localized: "adresse@exemple.fr"), text: $session.email, kind: .email, focus: $focused)
                .onSubmit { Task { await session.sendEmailCode() } }
        }
    }

    private func signUpEmailCode(_ email: String) -> some View {
        StepLayout(
            step: 3, of: stepCount, title: String(localized: "Le code reçu"),
            hint: String(localized: "Tape le code à 6 chiffres envoyé à \(email). Il est valable 15 minutes."),
            onBack: { session.back() }, message: session.message,
            action: (String(localized: "Continuer"), SessionViewModel.codeDigits(code).count == 6, { session.continueFromEmailCode(code) })
        ) {
            DinizLineField("123456", text: $code, kind: .oneTimeCode, focus: $focused)
                .onSubmit { session.continueFromEmailCode(code) }
            Button(String(localized: "Renvoyer un code")) { Task { await session.sendEmailCode() } }
                .font(DinizFont.interface(DinizFontSize.body, weight: .medium))
                .foregroundStyle(DinizPalette.textSecondary)
                .frame(minHeight: 44)
                .disabled(session.isSending)
        }
    }

    private var signUpPassword: some View {
        StepLayout(
            step: stepCount, of: stepCount, title: String(localized: "Crée ton mot de passe"),
            hint: String(localized: "Il protège ton compte et te permet de te reconnecter sur un autre téléphone."),
            onBack: { session.back() }, message: session.message,
            action: (
                session.isSending ? String(localized: "Création…") : String(localized: "Créer mon compte"),
                password.count >= PasswordStrength.minimum && confirmation == password && !session.isSending,
                { Task { await session.submit(password: password) } }
            )
        ) {
            DinizLineField(String(localized: "Mot de passe"), text: $password, kind: .newPassword, focus: $focused)
                .onSubmit { secondFocused = true }
            PasswordStrength(password: password)
            DinizLineField(String(localized: "Confirme le mot de passe"), text: $confirmation, kind: .newPassword, focus: $secondFocused)
                .onSubmit {
                    if password.count >= PasswordStrength.minimum && confirmation == password && !session.isSending {
                        Task { await session.submit(password: password) }
                    }
                }
            if !confirmation.isEmpty && confirmation != password {
                Text("Les deux mots de passe ne sont pas identiques.")
                    .font(DinizFont.interface(DinizFontSize.body))
                    .foregroundStyle(DinizPalette.textSecondary)
            }
            terms
        }
    }

    /// Ce qu'on accepte en créant son compte (l'App Store le demande pour un réseau où chacun publie) : l'âge minimum
    /// et les deux textes, lisibles à leur adresse publique.
    @ViewBuilder
    private var terms: some View {
        if let serverURL {
            let conditions = serverURL.appending(path: "v1/legal/conditions/page").absoluteString
            let privacy = serverURL.appending(path: "v1/legal/confidentialite/page").absoluteString
            Text(.init(String(localized: "En créant ton compte, tu confirmes avoir au moins 15 ans et tu acceptes les [Conditions d'utilisation](\(conditions)) et la [Politique de confidentialité](\(privacy)).")))
                .font(DinizFont.interface(DinizFontSize.caption))
                .foregroundStyle(DinizPalette.textSecondary)
                .tint(DinizPalette.textPrimary)
                .padding(.top, DinizSpacing.sm)
        }
    }

    // MARK: - Connexion

    private var logInHandle: some View {
        StepLayout(
            step: nil, of: nil, title: String(localized: "Ton identifiant"),
            hint: String(localized: "Celui que tu as choisi à l'inscription."),
            onBack: { session.back() }, message: session.message,
            action: (session.isSending ? String(localized: "Recherche…") : String(localized: "Continuer"), !session.normalizedHandle.isEmpty && !session.isSending, {
                Task { await session.continueFromHandle() }
            })
        ) {
            DinizLineField(String(localized: "identifiant"), text: $session.handle, prefix: "@", kind: .username, focus: $focused)
                .onSubmit { Task { await session.continueFromHandle() } }
        }
    }

    private func logInPassword(_ name: String) -> some View {
        StepLayout(
            step: nil, of: nil, title: String(localized: "Bon retour, \(firstName(name))"), hint: "@\(session.normalizedHandle)",
            onBack: { session.back() }, message: session.message,
            action: (session.isSending ? String(localized: "Connexion…") : String(localized: "Me connecter"), !password.isEmpty && !session.isSending, {
                Task { await session.submit(password: password) }
            }),
            avatar: initials(name)
        ) {
            DinizLineField(String(localized: "Mot de passe"), text: $password, kind: .password, focus: $focused)
                .onSubmit { Task { await session.submit(password: password) } }
            if session.canRecover {
                Button(String(localized: "Mot de passe oublié ?")) { session.forgotPassword() }
                    .font(DinizFont.interface(DinizFontSize.body, weight: .medium))
                    .foregroundStyle(DinizPalette.textSecondary)
                    .frame(minHeight: 44)
            }
        }
    }

    // MARK: - Mot de passe oublié

    private func recover(_ name: String) -> some View {
        StepLayout(
            step: nil, of: nil, title: String(localized: "Mot de passe oublié"),
            hint: String(localized: "Tape un de tes codes de secours, puis ton nouveau mot de passe. Tes autres appareils seront déconnectés."),
            onBack: { session.back() }, message: session.message,
            action: (
                session.isSending ? String(localized: "Connexion…") : String(localized: "Changer et me connecter"),
                code.filter({ $0.isLetter || $0.isNumber }).count >= 8 && password.count >= PasswordStrength.minimum && !session.isSending,
                { Task { await session.recover(code: code, newPassword: password) } }
            ),
            avatar: initials(name)
        ) {
            DinizLineField(String(localized: "Code de secours"), text: $code, kind: .code, focus: $focused)
            DinizLineField(String(localized: "Nouveau mot de passe"), text: $password, kind: .newPassword, focus: $secondFocused)
            PasswordStrength(password: password)
            if session.canRecoverByEmail {
                Button(String(localized: "Plutôt recevoir un code par e-mail")) { Task { await session.recoverByEmail() } }
                    .font(DinizFont.interface(DinizFontSize.body, weight: .medium))
                    .foregroundStyle(DinizPalette.textSecondary)
                    .frame(minHeight: 44)
                    .disabled(session.isSending)
            }
        }
    }

    private func recoverByEmail(_ name: String) -> some View {
        StepLayout(
            step: nil, of: nil, title: String(localized: "Mot de passe oublié"),
            hint: String(localized: "Si ton compte a une adresse e-mail vérifiée, un code à 6 chiffres vient d'y partir. Tape-le, puis ton nouveau mot de passe. Tes autres appareils seront déconnectés."),
            onBack: { session.back() }, message: session.message,
            action: (
                session.isSending ? String(localized: "Connexion…") : String(localized: "Changer et me connecter"),
                SessionViewModel.codeDigits(code).count == 6 && password.count >= PasswordStrength.minimum && !session.isSending,
                { Task { await session.recoverWithEmailCode(code, newPassword: password) } }
            ),
            avatar: initials(name)
        ) {
            DinizLineField(String(localized: "Code reçu par e-mail"), text: $code, kind: .oneTimeCode, focus: $focused)
            DinizLineField(String(localized: "Nouveau mot de passe"), text: $password, kind: .newPassword, focus: $secondFocused)
            PasswordStrength(password: password)
        }
    }

    // MARK: - Codes de secours

    /// Juste après l'inscription : les codes, une seule fois. Rien n'est enregistré ailleurs que là où la personne les met.
    private func recoveryCodes(_ codes: [String]) -> some View {
        StepLayout(
            step: nil, of: nil, title: String(localized: "Tes codes de secours"),
            hint: String(localized: "Si tu oublies ton mot de passe, un de ces codes te permet d'en choisir un nouveau. Chacun ne sert qu'une fois. Garde-les hors de l'app : une note, une photo, un papier."),
            onBack: nil, message: nil,
            action: (String(localized: "C'est noté"), true, { session.codesKept() })
        ) {
            RecoveryCodesGrid(codes: codes)
            Button {
                UIPasteboard.general.string = codes.joined(separator: "\n")
                copied = true
            } label: {
                Label(copied ? String(localized: "Codes copiés") : String(localized: "Copier les codes"), systemImage: copied ? "checkmark" : "doc.on.doc")
                    .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                    .foregroundStyle(DinizPalette.textPrimary)
                    .frame(minHeight: 44)
            }
            .buttonStyle(.plain)
        }
    }

    // MARK: - Éléments

    private func primary(_ title: String, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title)
                .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                .foregroundStyle(DinizPalette.onPrimary)
                .frame(maxWidth: .infinity, minHeight: 52)
                .background(Capsule().fill(DinizPalette.textPrimary))
        }
        .buttonStyle(.plain)
    }

    private func secondary(_ title: String, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title)
                .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                .foregroundStyle(DinizPalette.textPrimary)
                .frame(maxWidth: .infinity, minHeight: 52)
                .overlay(Capsule().strokeBorder(DinizPalette.border, lineWidth: 1))
        }
        .buttonStyle(.plain)
    }

    private func status(_ text: String, tone: Color) -> some View {
        Text(text).font(DinizFont.interface(DinizFontSize.body, weight: .medium)).foregroundStyle(tone)
    }

    private func note(_ text: String) -> some View {
        Text(text)
            .font(DinizFont.interface(DinizFontSize.body))
            .foregroundStyle(DinizPalette.auraText)
            .multilineTextAlignment(.center)
    }

    private func isRecover(_ step: OnboardingStep) -> Bool {
        if case .recover = step { return true }
        if case .recoverByEmail = step { return true }
        return false
    }

    private func isEmailCode(_ step: OnboardingStep) -> Bool {
        if case .signUpEmailCode = step { return true }
        return false
    }

    private func isRecoveryCodes(_ step: OnboardingStep) -> Bool {
        if case .recoveryCodes = step { return true }
        return false
    }

    private func firstName(_ name: String) -> String {
        name.split(separator: " ").first.map(String.init) ?? name
    }

    private func initials(_ name: String) -> String {
        let letters = name.split(separator: " ").prefix(2).compactMap(\.first)
        return letters.isEmpty ? "·" : String(letters).uppercased()
    }
}

/// Mise en page d'une étape : retour, avancement, grand titre, aide, contenu, bouton en bas. Le haut défile (un petit
/// écran, une grande police, le clavier ouvert) ; le bouton reste en bas, au-dessus du clavier : c'est lui qui valide
/// quand le clavier n'a pas de touche Retour (le pavé numérique du code).
private struct StepLayout<Content: View>: View {
    let step: Int?
    let of: Int?
    let title: String
    let hint: String
    /// `nil` : pas de retour (le compte vient d'être créé).
    let onBack: (() -> Void)?
    let message: String?
    let action: (String, Bool, () -> Void)
    var avatar: String?
    @ViewBuilder let content: () -> Content

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    if let onBack {
                        Button(action: onBack) {
                            Image(systemName: "arrow.backward")
                                .font(.system(size: 20, weight: .medium))
                                .foregroundStyle(DinizPalette.textPrimary)
                                .frame(width: 44, height: 44, alignment: .leading)
                        }
                        .accessibilityLabel("Retour")
                    } else {
                        Color.clear.frame(height: 44)
                    }
                    if let step, let of {
                        StepProgress(current: step, total: of).padding(.top, DinizSpacing.sm)
                        Text("ÉTAPE \(step) SUR \(of)")
                            .font(DinizFont.interface(DinizFontSize.label, weight: .medium))
                            .dinizTracking(2)
                            .foregroundStyle(DinizPalette.textMuted)
                            .padding(.top, DinizSpacing.xl)
                    }
                    if let avatar {
                        Text(avatar)
                            .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                            .foregroundStyle(DinizPalette.onPrimary)
                            .frame(width: 56, height: 56)
                            .background(Circle().fill(DinizPalette.textPrimary))
                            .padding(.top, DinizSpacing.xl)
                    }
                    Text(title)
                        .font(DinizFont.interface(DinizFontSize.title, weight: .bold))
                        .dinizTracking(-0.8)
                        .foregroundStyle(DinizPalette.textPrimary)
                        .padding(.top, DinizSpacing.sm)
                        .accessibilityAddTraits(.isHeader)
                    Text(hint)
                        .font(DinizFont.interface(DinizFontSize.bodyLarge))
                        .foregroundStyle(DinizPalette.textSecondary)
                        .padding(.top, DinizSpacing.xs)
                    VStack(alignment: .leading, spacing: DinizSpacing.md) {
                        content()
                    }
                    .padding(.top, DinizSpacing.xxl)
                    if let message {
                        Text(message)
                            .font(DinizFont.interface(DinizFontSize.body))
                            .foregroundStyle(DinizPalette.auraText)
                            .padding(.top, DinizSpacing.md)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.horizontal, DinizSpacing.xl)
                .padding(.bottom, DinizSpacing.xl)
            }
            .scrollDismissesKeyboard(.interactively)
            .scrollBounceBehavior(.basedOnSize)
            Button(action: action.2) {
                Text(action.0)
                    .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                    .foregroundStyle(DinizPalette.onPrimary)
                    .frame(maxWidth: .infinity, minHeight: 52)
                    .background(Capsule().fill(DinizPalette.textPrimary))
                    .opacity(action.1 ? 1 : 0.35)
            }
            .buttonStyle(.plain)
            .disabled(!action.1)
            .padding(.horizontal, DinizSpacing.xl)
        }
        .padding(.bottom, DinizSpacing.lg)
    }
}

/// Les codes de secours, deux par ligne, dans une police à chasse fixe (on les recopie sans se tromper).
struct RecoveryCodesGrid: View {
    let codes: [String]

    var body: some View {
        LazyVGrid(columns: [GridItem(.flexible(), spacing: DinizSpacing.md), GridItem(.flexible())], spacing: DinizSpacing.sm) {
            ForEach(codes, id: \.self) { code in
                Text(verbatim: code)
                    .font(.system(size: 19, weight: .medium, design: .monospaced))
                    .foregroundStyle(DinizPalette.textPrimary)
                    .frame(maxWidth: .infinity, minHeight: 44)
                    .background(RoundedRectangle(cornerRadius: DinizRadius.md).fill(DinizPalette.surface))
                    .textSelection(.enabled)
            }
        }
        .environment(\.layoutDirection, .leftToRight)  // des codes latins : même ordre dans toutes les langues
        .accessibilityElement(children: .combine)
    }
}

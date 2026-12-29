import SwiftUI
import DinizUIKit

// MARK: - Connexion

/// Se connecter avec un compte de l'équipe de modération (le même identifiant que dans DINIZ).
struct SignInView: View {
    @Bindable var store: ModerationStore
    @State private var handle = ""
    @State private var password = ""
    @FocusState private var field: Field?

    private enum Field { case handle, password }

    var body: some View {
        VStack(alignment: .leading, spacing: DinizSpacing.lg) {
            Spacer()
            Text("DINIZ · MONITEUR")
                .font(DinizFont.interface(DinizFontSize.caption, weight: .semibold)).dinizTracking(2)
                .foregroundStyle(DinizPalette.textSecondary)
            Text("L'app de l'équipe").font(DinizFont.interface(34, weight: .semibold))
            Text("Connecte-toi avec ton compte DINIZ. Seuls les comptes de l'équipe de modération y ont accès.")
                .font(DinizFont.interface(DinizFontSize.bodyLarge))
                .foregroundStyle(DinizPalette.textSecondary)
            VStack(spacing: DinizSpacing.sm) {
                TextField(String(localized: "Identifiant"), text: $handle)
                    .textContentType(.username)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .focused($field, equals: .handle)
                    .submitLabel(.next)
                    .onSubmit { field = .password }
                    .modifier(FieldStyle())
                SecureField(String(localized: "Mot de passe"), text: $password)
                    .textContentType(.password)
                    .focused($field, equals: .password)
                    .submitLabel(.go)
                    .onSubmit(signIn)
                    .modifier(FieldStyle())
            }
            Button(action: signIn) {
                Text(store.phase == .signingIn ? "Connexion…" : "Se connecter")
                    .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                    .foregroundStyle(DinizPalette.onPrimary)
                    .frame(maxWidth: .infinity, minHeight: 52)
                    .background(Capsule().fill(DinizPalette.textPrimary))
                    .contentShape(Capsule())
            }
            .buttonStyle(.plain)
            .disabled(handle.isEmpty || password.isEmpty || store.phase == .signingIn)
            Spacer()
        }
        .foregroundStyle(DinizPalette.textPrimary)
        .padding(.horizontal, DinizSpacing.xl)
        .background(DinizPalette.background.ignoresSafeArea())
        .dinizSwipeDownClosesKeyboard()
        .moderationMessage(store)
    }

    private func signIn() {
        guard !handle.isEmpty, !password.isEmpty else { return }
        field = nil
        let secret = password
        Task {
            await store.signIn(handle: handle, password: secret)
            password = ""
        }
    }
}

struct FieldStyle: ViewModifier {
    func body(content: Content) -> some View {
        content
            .font(DinizFont.interface(DinizFontSize.bodyLarge))
            .padding(.horizontal, DinizSpacing.md)
            .frame(minHeight: 50)
            .background(RoundedRectangle(cornerRadius: 12).fill(DinizPalette.surface))
            .overlay(RoundedRectangle(cornerRadius: 12).strokeBorder(DinizPalette.border, lineWidth: 1))
    }
}

// MARK: - Les onglets

enum ModerationTab: CaseIterable {
    case pile, accounts, health

    var title: String {
        switch self {
        case .pile: String(localized: "Pile")
        case .accounts: String(localized: "Comptes")
        case .health: String(localized: "Santé")
        }
    }

    var icon: String {
        switch self {
        case .pile: "square.stack.3d.up"
        case .accounts: "person.crop.circle"
        case .health: "waveform.path.ecg"
        }
    }
}

struct RootView: View {
    @Bindable var store: ModerationStore
    @State private var tab: ModerationTab = .pile

    var body: some View {
        ZStack(alignment: .bottom) {
            Group {
                switch tab {
                case .pile: PileView(store: store) { tab = .health }
                case .accounts: AccountsView(store: store)
                case .health: HealthView(store: store)
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .safeAreaInset(edge: .bottom) { Color.clear.frame(height: 64) }
            // La barre reste en bas, sous le clavier : elle ne remonte pas cacher le champ qu'on remplit.
            bar
                .frame(maxHeight: .infinity, alignment: .bottom)
                .ignoresSafeArea(.keyboard, edges: .bottom)
        }
        .background(DinizPalette.background.ignoresSafeArea())
        .task { await store.refresh() }
        .moderationMessage(store)
    }

    private var bar: some View {
        HStack(spacing: 0) {
            ForEach(ModerationTab.allCases, id: \.self) { item in
                Button { tab = item } label: {
                    VStack(spacing: 4) {
                        Image(systemName: item.icon).font(.system(size: 18, weight: .medium))
                        Text(item.title).font(DinizFont.interface(DinizFontSize.label, weight: tab == item ? .semibold : .regular))
                    }
                    .foregroundStyle(tab == item ? DinizPalette.textPrimary : DinizPalette.textSecondary)
                    .frame(maxWidth: .infinity, minHeight: 52)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(tab == item ? .isSelected : [])
            }
        }
        .padding(.horizontal, 6)
        .background(RoundedRectangle(cornerRadius: 22).fill(DinizPalette.surface))
        .overlay(RoundedRectangle(cornerRadius: 22).strokeBorder(DinizPalette.border, lineWidth: 1))
        .padding(.horizontal, DinizSpacing.lg)
        .padding(.bottom, 4)
    }
}

/// La couleur des alertes de quota : un ambre, seul accent de l'app (jamais l'améthyste, réservée à l'aura).
enum Warn {
    static let color = Color(red: 0.94, green: 0.78, blue: 0.45)
    static let background = Color(red: 0.11, green: 0.10, blue: 0.07)
    static let border = Color(red: 0.42, green: 0.35, blue: 0.18)
}

// MARK: - Pièces communes

struct ScreenTitle: View {
    let text: String
    var body: some View {
        Text(text).font(DinizFont.interface(28, weight: .semibold)).accessibilityAddTraits(.isHeader)
    }
}

extension View {
    /// Ce qui n'a pas abouti : une feuille DINIZ, jamais une alerte du système.
    func moderationMessage(_ store: ModerationStore) -> some View {
        sheet(isPresented: Binding(get: { store.message != nil }, set: { if !$0 { store.message = nil } })) {
            DinizConfirmSheet(
                title: String(localized: "Ça n'a pas abouti"),
                lines: [("exclamationmark.circle", store.message ?? "")],
                action: String(localized: "OK"), showsCancel: false
            ) { store.message = nil }
        }
    }
}

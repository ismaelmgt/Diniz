import SwiftUI
import UIKit
import DinizDomain
import DinizUIKit

/// Paramètres du compte : une page, des cartes par groupe, chaque ligne ouvre sa page.
/// Ne figurent ici que les réglages qui fonctionnent déjà ; les autres groupes viendront avec leur service.
struct SettingsScreen: View {
    @Bindable var viewModel: ProfileViewModel
    /// Les réglages de la messagerie, fournis par l'app.
    @Environment(\.dinizMessagesSettings) private var messagesSettings
    @AppStorage(DinizPreferences.themeKey) private var themeRaw = DinizTheme.system.rawValue
    @AppStorage(DinizPreferences.describeReminderKey) private var remindToDescribe = true

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    // Piste A (validée) : une seule page, des cartes par groupe, une ligne par réglage et sa valeur à
                    // droite ; deux fois moins haute qu'avant, sans icônes ni sous-titres.
                    if let account = viewModel.state.account {
                        SettingsGroup(title: String(localized: "COMPTE")) {
                            NavigationLink { IdentityPage(account: account) } label: {
                                SettingsLine(title: String(localized: "Identité"), value: "@\(account.handle)")
                            }
                            NavigationLink { SecurityPage(viewModel: viewModel) } label: {
                                SettingsLine(
                                    title: String(localized: "Sécurité"),
                                    value: account.hasPassword ? String(localized: "Mot de passe") : String(localized: "Mot de passe à définir"),
                                    alert: !account.hasPassword
                                )
                            }
                            NavigationLink { MyDataPage(support: viewModel.support, imports: viewModel.imports) } label: {
                                SettingsLine(title: String(localized: "Mes données"))
                            }
                            WorkProtectionEntry()
                        }
                        SettingsGroup(title: String(localized: "QUI VOIT QUOI")) {
                            NavigationLink { PrivacyPage(viewModel: viewModel) } label: {
                                SettingsLine(
                                    title: String(localized: "Confidentialité"),
                                    value: account.isPrivate ? String(localized: "Profil privé") : String(localized: "Profil public")
                                )
                            }
                            if let messagesSettings {
                                NavigationLink { messagesSettings.page() } label: { SettingsLine(title: String(localized: "Messages")) }
                            }
                            NavigationLink { BlockedPage(viewModel: viewModel) } label: { SettingsLine(title: String(localized: "Bloqués")) }
                            NavigationLink { MutedPage(viewModel: viewModel) } label: {
                                SettingsLine(title: String(localized: "Artistes masqués"), isLast: true)
                            }
                        }
                        SettingsGroup(title: String(localized: "AURA ET BATTLES")) {
                            NavigationLink { ChallengesPage(viewModel: viewModel) } label: {
                                SettingsLine(title: String(localized: "Défis"), value: account.challengePolicy.label, isLast: true)
                            }
                        }
                    }
                    SettingsGroup(title: String(localized: "APP")) {
                        NavigationLink { NotificationSettingsPage(viewModel: viewModel.notifications) } label: {
                            SettingsLine(title: String(localized: "Notifications"))
                        }
                        NavigationLink { AppearancePage() } label: {
                            SettingsLine(title: String(localized: "Apparence"), value: theme.label)
                        }
                        NavigationLink { LanguagePage() } label: {
                            SettingsLine(title: String(localized: "Langue"), value: DinizLanguage.name(of: DinizLanguage.current))
                        }
                        NavigationLink { ImageDescriptionsPage() } label: {
                            SettingsLine(title: String(localized: "Décrire les images"), value: remindToDescribe ? String(localized: "Rappel") : nil)
                        }
                        NavigationLink { PlaybackPage(support: viewModel.support) } label: {
                            SettingsLine(title: String(localized: "Lecture et données"), isLast: true)
                        }
                    }
                    SettingsGroup(title: "Diniz") {
                        NavigationLink { StatsScreen(stats: viewModel.stats) } label: { SettingsLine(title: String(localized: "Statistiques")) }
                        NavigationLink { CharterPage() } label: { SettingsLine(title: String(localized: "Charte")) }
                        NavigationLink { HelpPage(support: viewModel.support) } label: {
                            SettingsLine(title: String(localized: "Aide et signalement"))
                        }
                        NavigationLink { LegalTextsPage(support: viewModel.support) } label: {
                            SettingsLine(title: String(localized: "Mentions légales"), isStrong: true, isLast: true)
                        }
                    }
                    Button { viewModel.send(.logOut) } label: {
                        Text("Se déconnecter")
                            .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .medium))
                            .foregroundStyle(DinizPalette.textPrimary)
                            .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
                    }
                    .buttonStyle(.plain)
                    .padding(.top, DinizSpacing.xl)
                    .padding(.horizontal, DinizSpacing.md)
                    if let account = viewModel.state.account {
                        NavigationLink { DeleteAccountPage(support: viewModel.support, handle: account.handle) } label: {
                            Text("Supprimer le compte")
                                .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .medium))
                                .foregroundStyle(DinizPalette.textSecondary)
                                .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
                        }
                        .buttonStyle(.plain)
                        .padding(.horizontal, DinizSpacing.md)
                    }
                }
                .buttonStyle(.plain)
                .padding(.horizontal, DinizSpacing.lg)
                .padding(.bottom, DinizSpacing.xxl)
            }
            .background(DinizPalette.background)
            .navigationTitle("Paramètres")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    DinizCloseButton { viewModel.send(.dismissSettings) }
                }
                .dinizPlain()
            }
        }
        .tint(DinizPalette.textPrimary)
    }

    private var theme: DinizTheme { DinizTheme(rawValue: themeRaw) ?? .system }
}

/// Titre de groupe des paramètres.
struct SettingsHeader: View {
    let title: String

    var body: some View {
        Text(title)
            .font(DinizFont.interface(DinizFontSize.label, weight: .medium))
            .dinizTracking(2)
            .foregroundStyle(DinizPalette.textMuted)
            .padding(.top, DinizSpacing.xl)
            .padding(.bottom, DinizSpacing.xs)
            .accessibilityAddTraits(.isHeader)
    }
}

/// Ligne de paramètre : icône, titre, détail, chevron.
struct SettingsRow: View {
    let icon: String
    let title: String
    let detail: String?
    var alert = false

    var body: some View {
        HStack(spacing: DinizSpacing.md) {
            Image(systemName: icon)
                .font(.system(size: 18))
                .foregroundStyle(DinizPalette.textPrimary)
                .frame(width: 24)
            VStack(alignment: .leading, spacing: 2) {
                Text(title)
                    .font(DinizFont.interface(DinizFontSize.bodyLarge))
                    .foregroundStyle(DinizPalette.textPrimary)
                if let detail {
                    Text(detail)
                        .font(DinizFont.interface(DinizFontSize.caption))
                        .foregroundStyle(alert ? DinizPalette.auraText : DinizPalette.textSecondary)
                }
            }
            .multilineTextAlignment(.leading)
            Spacer(minLength: DinizSpacing.sm)
            Image(systemName: "chevron.forward")
                .font(.system(size: 13, weight: .semibold))
                .foregroundStyle(DinizPalette.textMuted)
        }
        .padding(.vertical, DinizSpacing.md)
        .contentShape(Rectangle())
        .overlay(alignment: .bottom) { Rectangle().fill(DinizPalette.border).frame(height: 0.5) }
    }
}

/// Valeur affichée en lecture seule (nom, identifiant).
private struct SettingsValue: View {
    let label: String
    let value: String

    var body: some View {
        HStack {
            Text(label)
                .font(DinizFont.interface(DinizFontSize.bodyLarge))
                .foregroundStyle(DinizPalette.textPrimary)
            Spacer()
            Text(value)
                .font(DinizFont.interface(DinizFontSize.bodyLarge))
                .foregroundStyle(DinizPalette.textSecondary)
        }
        .padding(.vertical, DinizSpacing.md)
        .overlay(alignment: .bottom) { Rectangle().fill(DinizPalette.border).frame(height: 0.5) }
        .accessibilityElement(children: .combine)
    }
}

private struct IdentityPage: View {
    let account: Account

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                SettingsHeader(title: String(localized: "PUBLIC"))
                SettingsValue(label: String(localized: "Nom affiché"), value: account.displayName)
                SettingsValue(label: String(localized: "Identifiant"), value: "@\(account.handle)")
                Text("L'identifiant est définitif : il sert d'adresse à ton profil.")
                    .font(DinizFont.interface(DinizFontSize.body))
                    .foregroundStyle(DinizPalette.textSecondary)
                    .padding(.top, DinizSpacing.md)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, DinizSpacing.xl)
        }
        .background(DinizPalette.background)
        .navigationTitle("Identité")
        .navigationBarTitleDisplayMode(.inline)
    }
}

private struct SecurityPage: View {
    @Bindable var viewModel: ProfileViewModel

    var body: some View {
        let hasPassword = viewModel.state.account?.hasPassword ?? true
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                SettingsHeader(title: String(localized: "CONNEXION"))
                Button { viewModel.send(.openPasswordForm) } label: {
                    SettingsRow(
                        icon: "key", title: hasPassword ? String(localized: "Changer le mot de passe") : String(localized: "Définir un mot de passe"),
                        detail: hasPassword ? String(localized: "Tes autres appareils seront déconnectés") : String(localized: "Sans lui, impossible de te reconnecter ailleurs"),
                        alert: !hasPassword
                    )
                }
                .buttonStyle(.plain)
                if let security = viewModel.security, security.canManageEmail {
                    let email = security.confirmedEmail ?? viewModel.state.account?.email ?? ""
                    NavigationLink { EmailPage(security: security, current: email) } label: {
                        SettingsRow(
                            icon: "envelope", title: String(localized: "Adresse e-mail"),
                            detail: email.isEmpty ? String(localized: "À ajouter : elle te permet de retrouver ton compte") : email,
                            alert: email.isEmpty
                        )
                    }
                    .buttonStyle(.plain)
                }
                if let security = viewModel.security {
                    let left = security.codesLeft ?? viewModel.state.account?.recoveryCodesLeft ?? 0
                    let accountID = viewModel.state.account?.id
                    // Les codes de l'inscription jamais confirmés comme notés : ils restent dix, mais personne ne les a.
                    // `codesLeft` change avec de nouveaux codes : la ligne se relit et l'alerte part.
                    let neverNoted = accountID.map { RecoveryCodesNotice.isPending(for: $0) } ?? false
                    NavigationLink { RecoveryCodesPage(security: security, accountID: accountID) } label: {
                        SettingsRow(
                            icon: "lifepreserver", title: String(localized: "Codes de secours"),
                            detail: neverNoted
                                ? String(localized: "Jamais notés : crée-en de nouveaux")
                                : left > 0 ? String(localized: "Encore \(left) sur 10, pour un mot de passe oublié") : String(localized: "À créer : sans eux, un mot de passe oublié ferme le compte"),
                            alert: neverNoted || left == 0
                        )
                    }
                    .buttonStyle(.plain)
                    DevicesSection(security: security)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, DinizSpacing.xl)
        }
        .background(DinizPalette.background)
        .navigationTitle("Sécurité")
        .navigationBarTitleDisplayMode(.inline)
        .sheet(isPresented: Binding(
            get: { viewModel.state.isPasswordFormPresented },
            set: { if !$0 { viewModel.send(.dismissPasswordForm) } }
        )) {
            Group {
                PasswordForm(
                    hasPassword: hasPassword,
                    isSending: viewModel.state.isSending,
                    message: viewModel.state.passwordMessage
                ) { current, new in
                    viewModel.send(.changePassword(current: current, new: new))
                }
                .presentationDetents([.medium, .large])
            }
            .dinizLayer(.transient)
        }
    }
}

private struct PrivacyPage: View {
    @Bindable var viewModel: ProfileViewModel

    var body: some View {
        let isPrivate = viewModel.state.account?.isPrivate ?? false
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                SettingsHeader(title: String(localized: "PROFIL"))
                Toggle(isOn: Binding(get: { isPrivate }, set: { viewModel.send(.setPrivate($0)) })) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("Profil privé")
                            .font(DinizFont.interface(DinizFontSize.bodyLarge))
                            .foregroundStyle(DinizPalette.textPrimary)
                        Text("Seuls tes abonnés acceptés voient tes œuvres, ton atelier et ton palmarès. Tes œuvres en battle restent publiques.")
                            .font(DinizFont.interface(DinizFontSize.caption))
                            .foregroundStyle(DinizPalette.textSecondary)
                    }
                }
                .tint(DinizPalette.textPrimary)
                .padding(.vertical, DinizSpacing.md)
                if let message = viewModel.state.privacyMessage {
                    Text(message)
                        .font(DinizFont.interface(DinizFontSize.body))
                        .foregroundStyle(DinizPalette.auraText)
                }
                if !isPrivate {
                    Text("Si tu repasses en public, les demandes en attente sont acceptées.")
                        .font(DinizFont.interface(DinizFontSize.caption))
                        .foregroundStyle(DinizPalette.textMuted)
                }
                SettingsHeader(title: String(localized: "RÈGLES FIXES"))
                SettingsValue(label: String(localized: "Aura donnée"), value: String(localized: "Publique"))
                SettingsValue(label: String(localized: "Nombre d'abonnés"), value: String(localized: "Visible par toi seul"))
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, DinizSpacing.xl)
        }
        .background(DinizPalette.background)
        .navigationTitle("Confidentialité")
        .navigationBarTitleDisplayMode(.inline)
    }
}

/// Comptes bloqués : les débloquer d'ici.
private struct BlockedPage: View {
    @Bindable var viewModel: ProfileViewModel

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                if viewModel.state.blocked.isEmpty {
                    Text("Tu n'as bloqué personne. Pour bloquer un compte : « … » sur son profil.")
                        .font(DinizFont.interface(DinizFontSize.body))
                        .foregroundStyle(DinizPalette.textSecondary)
                        .padding(.top, DinizSpacing.xl)
                }
                ForEach(viewModel.state.blocked) { account in
                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(account.displayName)
                                .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                                .foregroundStyle(DinizPalette.textPrimary)
                            Text("@\(account.handle)")
                                .font(DinizFont.interface(DinizFontSize.caption))
                                .foregroundStyle(DinizPalette.textSecondary)
                        }
                        Spacer()
                        Button("Débloquer") { viewModel.send(.unblock(handle: account.handle)) }
                            .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                            .foregroundStyle(DinizPalette.textPrimary)
                            .padding(.horizontal, DinizSpacing.md)
                            .frame(height: 32)
                            .overlay(Capsule().strokeBorder(DinizPalette.border, lineWidth: 1))
                            .buttonStyle(.plain)
                    }
                    .padding(.vertical, DinizSpacing.sm)
                    .overlay(alignment: .bottom) { Rectangle().fill(DinizPalette.border).frame(height: 0.5) }
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, DinizSpacing.xl)
        }
        .background(DinizPalette.background)
        .navigationTitle("Bloqués")
        .navigationBarTitleDisplayMode(.inline)
        .onAppear { viewModel.send(.loadBlocked) }
    }
}

/// Artistes masqués de mes fils : revenir sur sa décision d'ici.
private struct MutedPage: View {
    @Bindable var viewModel: ProfileViewModel

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                Text("Leurs œuvres n'apparaissent plus dans tes fils. Leur profil reste ouvert, et ils n'en savent rien.")
                    .font(DinizFont.interface(DinizFontSize.body))
                    .foregroundStyle(DinizPalette.textSecondary)
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.vertical, DinizSpacing.lg)
                if viewModel.state.muted.isEmpty {
                    Text("Tu n'as masqué personne. Pour masquer un artiste : « ••• » sur une de ses œuvres, puis Masquer cet artiste.")
                        .font(DinizFont.interface(DinizFontSize.body))
                        .foregroundStyle(DinizPalette.textMuted)
                        .fixedSize(horizontal: false, vertical: true)
                }
                ForEach(viewModel.state.muted) { account in
                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(account.displayName)
                                .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                                .foregroundStyle(DinizPalette.textPrimary)
                            Text("@\(account.handle)")
                                .font(DinizFont.interface(DinizFontSize.caption))
                                .foregroundStyle(DinizPalette.textSecondary)
                        }
                        Spacer()
                        Button("Ne plus masquer") { viewModel.send(.unmute(handle: account.handle)) }
                            .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                            .foregroundStyle(DinizPalette.textPrimary)
                            .padding(.horizontal, DinizSpacing.md)
                            .frame(height: 32)
                            .overlay(Capsule().strokeBorder(DinizPalette.border, lineWidth: 1))
                            .buttonStyle(.plain)
                    }
                    .padding(.vertical, DinizSpacing.sm)
                    .overlay(alignment: .bottom) { Rectangle().fill(DinizPalette.border).frame(height: 0.5) }
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, DinizSpacing.xl)
        }
        .background(DinizPalette.background)
        .navigationTitle("Artistes masqués")
        .navigationBarTitleDisplayMode(.inline)
        .onAppear { viewModel.send(.loadMuted) }
    }
}

/// Qui peut me défier en battle.
private struct ChallengesPage: View {
    @Bindable var viewModel: ProfileViewModel

    var body: some View {
        let current = viewModel.state.account?.challengePolicy ?? .everyone
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                SettingsHeader(title: String(localized: "QUI PEUT ME DÉFIER"))
                ForEach(ChallengePolicy.allCases, id: \.self) { policy in
                    Button { viewModel.send(.setChallengePolicy(policy)) } label: {
                        HStack {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(policy.label)
                                    .font(DinizFont.interface(DinizFontSize.bodyLarge))
                                    .foregroundStyle(DinizPalette.textPrimary)
                                Text(detail(policy))
                                    .font(DinizFont.interface(DinizFontSize.caption))
                                    .foregroundStyle(DinizPalette.textSecondary)
                            }
                            .multilineTextAlignment(.leading)
                            Spacer()
                            if policy == current {
                                Image(systemName: "checkmark").foregroundStyle(DinizPalette.textPrimary)
                            }
                        }
                        .padding(.vertical, DinizSpacing.md)
                        .contentShape(Rectangle())
                        .overlay(alignment: .bottom) { Rectangle().fill(DinizPalette.border).frame(height: 0.5) }
                    }
                    .buttonStyle(.plain)
                    .accessibilityAddTraits(policy == current ? .isSelected : [])
                }
                if let message = viewModel.state.privacyMessage {
                    Text(message)
                        .font(DinizFont.interface(DinizFontSize.body))
                        .foregroundStyle(DinizPalette.auraText)
                        .padding(.top, DinizSpacing.md)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, DinizSpacing.xl)
        }
        .background(DinizPalette.background)
        .navigationTitle("Défis")
        .navigationBarTitleDisplayMode(.inline)
    }

    private func detail(_ policy: ChallengePolicy) -> String {
        switch policy {
        case .everyone: String(localized: "N'importe quel créateur peut te lancer une battle")
        case .close: String(localized: "Seulement les comptes abonnés à toi")
        case .nobody: String(localized: "Tu peux toujours défier les autres")
        }
    }
}

/// Règles de DINIZ, telles qu'elles s'appliquent dans l'app.
struct CharterPage: View {
    private let rules: [(String, String)] = [
        (String(localized: "Aucune publicité"), String(localized: "Diniz n'affiche pas de pub et ne vend pas ton attention.")),
        (String(localized: "L'aura plutôt que le like"), String(localized: "On reconnaît une œuvre en lui donnant de l'aura : jusqu'à 5 points par œuvre, sans budget à surveiller.")),
        (String(localized: "L'aura donnée est publique"), String(localized: "Chacun voit à qui il donne de l'aura : on assume ce qu'on soutient.")),
        (String(localized: "Pas de commentaires"), String(localized: "On répond à une œuvre avec de l'aura, positive ou négative.")),
        (String(localized: "Pas de compteur public"), String(localized: "Ton nombre d'abonnés n'est visible que par toi, dans tes statistiques.")),
        (String(localized: "Pas de contenu sponsorisé"), String(localized: "Placements de produit, partenariats payés, codes promo et liens d'affiliation n'ont pas leur place : une œuvre ne vend rien.")),
        (String(localized: "Des crédits confirmés"), String(localized: "Un nom ne compte sur une œuvre qu'une fois que la personne créditée l'a confirmé.")),
    ]

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: DinizSpacing.xl) {
                ForEach(rules, id: \.0) { rule in
                    VStack(alignment: .leading, spacing: DinizSpacing.xs) {
                        Text(rule.0)
                            .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                            .foregroundStyle(DinizPalette.textPrimary)
                        Text(rule.1)
                            .font(DinizFont.interface(DinizFontSize.body))
                            .foregroundStyle(DinizPalette.textSecondary)
                    }
                    .accessibilityElement(children: .combine)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, DinizSpacing.xl)
            .padding(.vertical, DinizSpacing.xl)
        }
        .background(DinizPalette.background)
        .navigationTitle("Charte")
        .navigationBarTitleDisplayMode(.inline)
    }
}

/// Mes appareils connectés : celui-ci, puis les autres, chacun avec « Déconnecter ».
private struct DevicesSection: View {
    let security: SecurityViewModel

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            SettingsHeader(title: String(localized: "APPAREILS CONNECTÉS"))
            switch security.loadState {
            case .failed:
                DinizLoadFailure(String(localized: "Impossible de charger tes appareils")) { Task { await security.loadSessions() } }
                    .frame(height: 160)
            case .loaded:
                ForEach(security.sessions) { session in row(session) }
            default:
                ProgressView().tint(DinizPalette.textSecondary).frame(maxWidth: .infinity, minHeight: 80)
            }
            if let message = security.devicesMessage {
                Text(message)
                    .font(DinizFont.interface(DinizFontSize.caption))
                    .foregroundStyle(DinizPalette.auraText)
                    .padding(.top, DinizSpacing.sm)
            }
        }
        .task { await security.loadSessions() }
    }

    private func row(_ session: DeviceSession) -> some View {
        HStack(spacing: DinizSpacing.md) {
            Image(systemName: session.device.hasPrefix("iPad") ? "ipad" : "iphone")
                .font(.system(size: 18))
                .foregroundStyle(DinizPalette.textPrimary)
                .frame(width: 24)
            VStack(alignment: .leading, spacing: 2) {
                Text(session.device.isEmpty ? String(localized: "Appareil inconnu") : session.device)
                    .font(DinizFont.interface(DinizFontSize.bodyLarge))
                    .foregroundStyle(DinizPalette.textPrimary)
                Text(session.isCurrent
                     ? String(localized: "Cet appareil")
                     : String(localized: "Actif \(session.lastUsedAt.formatted(.relative(presentation: .named)))"))
                    .font(DinizFont.interface(DinizFontSize.caption))
                    .foregroundStyle(DinizPalette.textSecondary)
            }
            Spacer(minLength: DinizSpacing.sm)
            if !session.isCurrent {
                Button(String(localized: "Déconnecter")) { Task { await security.end(session.id) } }
                    .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                    .foregroundStyle(DinizPalette.textPrimary)
                    .padding(.horizontal, DinizSpacing.md)
                    .frame(height: 32)
                    .overlay(Capsule().strokeBorder(DinizPalette.border, lineWidth: 1))
                    .buttonStyle(.plain)
            }
        }
        .padding(.vertical, DinizSpacing.md)
        .overlay(alignment: .bottom) { Rectangle().fill(DinizPalette.border).frame(height: 0.5) }
    }
}

/// L'adresse e-mail du compte : l'ajouter ou la changer, vérifiée par un code à 6 chiffres. Elle reste privée.
private struct EmailPage: View {
    let security: SecurityViewModel
    let current: String
    @Environment(\.dismiss) private var dismiss
    @State private var address = ""
    @State private var code = ""
    @FocusState private var focused: Bool

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: DinizSpacing.lg) {
                Text("Elle te permet de retrouver ton compte si tu oublies ton mot de passe. Personne d'autre ne la voit.")
                    .font(DinizFont.interface(DinizFontSize.body))
                    .foregroundStyle(DinizPalette.textSecondary)
                    .fixedSize(horizontal: false, vertical: true)
                if let pending = security.pendingEmail {
                    Text("Tape le code à 6 chiffres envoyé à \(pending). Il est valable 15 minutes.")
                        .font(DinizFont.interface(DinizFontSize.body))
                        .foregroundStyle(DinizPalette.textPrimary)
                        .fixedSize(horizontal: false, vertical: true)
                    DinizLineField("123456", text: $code, kind: .oneTimeCode, focus: $focused)
                    fullButton(
                        security.isSending ? String(localized: "Vérification…") : String(localized: "Confirmer"),
                        isEnabled: SessionViewModel.codeDigits(code).count == 6 && !security.isSending
                    ) {
                        Task { if await security.confirmEmail(code: code) { dismiss() } }
                    }
                    Button(String(localized: "Changer d'adresse")) {
                        code = ""
                        security.cancelEmailChange()
                    }
                    .font(DinizFont.interface(DinizFontSize.body, weight: .medium))
                    .foregroundStyle(DinizPalette.textSecondary)
                    .frame(minHeight: 44)
                } else {
                    DinizLineField(String(localized: "adresse@exemple.fr"), text: $address, kind: .email, focus: $focused)
                    fullButton(
                        security.isSending ? String(localized: "Envoi…") : String(localized: "Recevoir le code"),
                        isEnabled: address.contains("@") && address.contains(".") && !security.isSending
                    ) { Task { await security.sendEmailCode(to: address) } }
                }
                if let message = security.emailMessage {
                    Text(message)
                        .font(DinizFont.interface(DinizFontSize.caption))
                        .foregroundStyle(DinizPalette.auraText)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, DinizSpacing.xl)
            .padding(.vertical, DinizSpacing.lg)
        }
        .scrollDismissesKeyboard(.interactively)
        .background(DinizPalette.background)
        .navigationTitle(current.isEmpty ? String(localized: "Ajouter une adresse") : String(localized: "Changer d'adresse"))
        .navigationBarTitleDisplayMode(.inline)
        .onAppear {
            address = current
            focused = true
        }
    }

    private func fullButton(_ title: String, isEnabled: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title)
                .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                .foregroundStyle(DinizPalette.onPrimary)
                .frame(maxWidth: .infinity, minHeight: 52)
                .background(Capsule().fill(DinizPalette.textPrimary))
                .opacity(isEnabled ? 1 : 0.35)
        }
        .buttonStyle(.plain)
        .disabled(!isEnabled)
    }
}

/// Codes de secours : à quoi ils servent, et en créer de nouveaux (montrés une seule fois).
private struct RecoveryCodesPage: View {
    let security: SecurityViewModel
    /// Le compte : de nouveaux codes ôtent l'alerte des codes de l'inscription jamais notés.
    let accountID: String?
    @State private var copied = false

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: DinizSpacing.lg) {
                Text("Si tu oublies ton mot de passe, un code de secours te permet d'en choisir un nouveau, depuis l'écran de connexion. Chacun ne sert qu'une fois. Garde-les hors de l'app : une note, une photo, un papier.")
                    .font(DinizFont.interface(DinizFontSize.body))
                    .foregroundStyle(DinizPalette.textSecondary)
                    .fixedSize(horizontal: false, vertical: true)
                if let codes = security.newCodes {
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
                    fullButton(String(localized: "C'est noté"), isEnabled: true) { security.codesSeen() }
                } else {
                    Text("Créer de nouveaux codes remplace les anciens : ils ne marcheront plus.")
                        .font(DinizFont.interface(DinizFontSize.caption))
                        .foregroundStyle(DinizPalette.textMuted)
                    fullButton(
                        security.isSending ? String(localized: "Création…") : String(localized: "Créer de nouveaux codes"),
                        isEnabled: !security.isSending
                    ) { Task { await security.makeCodes(accountID: accountID) } }
                }
                if let message = security.codesMessage {
                    Text(message)
                        .font(DinizFont.interface(DinizFontSize.caption))
                        .foregroundStyle(DinizPalette.auraText)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, DinizSpacing.xl)
            .padding(.vertical, DinizSpacing.lg)
        }
        .background(DinizPalette.background)
        .navigationTitle("Codes de secours")
        .navigationBarTitleDisplayMode(.inline)
        .onDisappear { security.codesSeen() }
    }

    private func fullButton(_ title: String, isEnabled: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title)
                .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                .foregroundStyle(DinizPalette.onPrimary)
                .frame(maxWidth: .infinity, minHeight: 52)
                .background(Capsule().fill(DinizPalette.textPrimary))
                .opacity(isEnabled ? 1 : 0.35)
        }
        .buttonStyle(.plain)
        .disabled(!isEnabled)
    }
}

// MARK: - Les pièces de la page (piste A)

/// Un groupe : son titre en petites capitales, puis une carte à peine relevée.
struct SettingsGroup<Content: View>: View {
    let title: String
    @ViewBuilder let content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(title)
                .font(DinizFont.interface(DinizFontSize.label, weight: .medium))
                .dinizTracking(1.6)
                .foregroundStyle(DinizPalette.textMuted)
                .padding(.horizontal, DinizSpacing.md)
                .padding(.top, DinizSpacing.lg)
                .padding(.bottom, DinizSpacing.xs)
                .accessibilityAddTraits(.isHeader)
            VStack(alignment: .leading, spacing: 0) { content }
                .background(RoundedRectangle(cornerRadius: 14).fill(DinizPalette.surface))
        }
    }
}

/// Une ligne de réglage : le titre à gauche, la valeur en retrait à droite, sur une seule ligne.
struct SettingsLine: View {
    let title: String
    var value: String?
    var alert = false
    var isStrong = false
    var isLast = false

    var body: some View {
        HStack(spacing: DinizSpacing.sm) {
            Text(title)
                .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: isStrong ? .semibold : .regular))
                .foregroundStyle(DinizPalette.textPrimary)
                .lineLimit(1)
            Spacer(minLength: DinizSpacing.sm)
            if let value {
                Text(value)
                    .font(DinizFont.interface(DinizFontSize.body))
                    .foregroundStyle(alert ? DinizPalette.auraText : DinizPalette.textSecondary)
                    .lineLimit(1)
            }
            Image(systemName: "chevron.forward")
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(DinizPalette.textMuted)
        }
        .padding(.horizontal, DinizSpacing.md)
        .frame(minHeight: 44)
        .contentShape(Rectangle())
        .overlay(alignment: .bottom) {
            if !isLast { Rectangle().fill(DinizPalette.border).frame(height: 0.5).padding(.leading, DinizSpacing.md) }
        }
        .accessibilityElement(children: .combine)
    }
}


/// Mentions légales, conditions d'utilisation, politique de confidentialité.
private struct LegalTextsPage: View {
    let support: SupportViewModel

    var body: some View {
        SettingsPage(title: String(localized: "Mentions légales")) {
            // Plus rien ne se vend depuis le 27 nov. 2026 : les conditions de vente ne sont plus listées.
            ForEach(LegalPage.allCases.filter { $0 != .vente }) { page in
                NavigationLink { LegalTextPage(support: support, page: page) } label: {
                    SettingsRow(icon: "doc.text", title: page.title, detail: nil)
                }
                .buttonStyle(.plain)
            }
            SettingsNote(String(localized: "Les mêmes textes qu'à l'inscription et sur l'App Store."))
        }
    }
}

/// Un texte légal, lu sur le serveur : titres, listes et gras du Markdown.
private struct LegalTextPage: View {
    let support: SupportViewModel
    let page: LegalPage
    @State private var text: LegalText?
    @State private var failed = false

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: DinizSpacing.sm) {
                if let text {
                    ForEach(Array(text.markdown.components(separatedBy: "\n\n").enumerated()), id: \.offset) { _, block in
                        LegalBlock(block: block)
                    }
                } else if failed {
                    Text("Le serveur est injoignable. Réessaie dans un instant.")
                        .font(DinizFont.interface(DinizFontSize.body))
                        .foregroundStyle(DinizPalette.textSecondary)
                } else {
                    ProgressView().tint(DinizPalette.textSecondary).frame(maxWidth: .infinity).padding(.top, DinizSpacing.xl)
                }
            }
            .padding(.horizontal, DinizSpacing.xl)
            .padding(.vertical, DinizSpacing.lg)
        }
        .background(DinizPalette.background)
        .navigationTitle(page.title)
        .navigationBarTitleDisplayMode(.inline)
        .task {
            text = await support.legalText(page)
            failed = text == nil
        }
    }
}

/// Un paragraphe d'un texte légal : un titre (« ## »), une liste (« - ») ou du texte, le gras compris.
private struct LegalBlock: View {
    let block: String

    var body: some View {
        if block.hasPrefix("## ") {
            Text(String(block.dropFirst(3)))
                .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                .foregroundStyle(DinizPalette.textPrimary)
                .padding(.top, DinizSpacing.md)
                .accessibilityAddTraits(.isHeader)
        } else if block.hasPrefix("- ") {
            VStack(alignment: .leading, spacing: DinizSpacing.xs) {
                ForEach(Array(block.components(separatedBy: "\n").enumerated()), id: \.offset) { _, line in
                    HStack(alignment: .firstTextBaseline, spacing: DinizSpacing.sm) {
                        Text("•").foregroundStyle(DinizPalette.textSecondary)
                        Text(Self.rich(String(line.dropFirst(2))))
                    }
                }
            }
            .font(DinizFont.interface(DinizFontSize.body))
            .foregroundStyle(DinizPalette.textPrimary)
        } else {
            Text(Self.rich(block))
                .font(DinizFont.interface(DinizFontSize.body))
                .foregroundStyle(DinizPalette.textPrimary)
        }
    }

    static func rich(_ text: String) -> AttributedString {
        (try? AttributedString(markdown: text, options: .init(interpretedSyntax: .inlineOnlyPreservingWhitespace)))
            ?? AttributedString(text)
    }
}

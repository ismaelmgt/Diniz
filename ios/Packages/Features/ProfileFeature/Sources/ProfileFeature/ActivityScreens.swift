import SwiftUI
import UIKit
import DinizDomain
import DinizUIKit

/// Cloche du Profil : un simple point quand il y a du nouveau, jamais de chiffre.
struct ActivityBell: View {
    let hasUnread: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Image(systemName: "bell")
                .font(.system(size: 20, weight: .regular))
                .foregroundStyle(DinizPalette.textPrimary)
                .overlay(alignment: .topTrailing) {
                    if hasUnread {
                        Circle().fill(DinizPalette.textPrimary).frame(width: 8, height: 8).offset(x: 3, y: -1)
                    }
                }
                .frame(width: 44, height: 44)
        }
        .buttonStyle(.plain)
        .accessibilityLabel(hasUnread ? String(localized: "Activité, du nouveau") : String(localized: "Activité"))
    }
}

/// Mon activité : aujourd'hui, puis cette semaine, puis plus ancien.
struct ActivityScreen: View {
    @Bindable var viewModel: NotificationsViewModel
    let onOpenProfile: (String) -> Void
    /// Une demande d'abonnement touchée : la liste des demandes, pour répondre.
    var onOpenRequests: (() -> Void)?
    /// Un défi, un duel, un résultat touché : la battle, dans l'onglet Battles.
    var onOpenBattle: ((String) -> Void)?
    let onClose: () -> Void
    @State private var readingNotice: NoticeRef?

    var body: some View {
        NavigationStack {
            // La liste d'iOS : son glissé de ligne (`swipeActions`) est celui de Mail et de Messages, fiable sur toutes
            // les versions d'iOS et sans conflit avec le défilement. Glisser une ligne vers la droite l'efface, sans
            // confirmation ; ses boutons (Répondre, Voir, Lire) restent actifs.
            List {
                if viewModel.loadState == .failed {
                    DinizLoadFailure(String(localized: "Impossible de charger ton activité")) { Task { await viewModel.open() } }
                        .padding(.top, DinizSpacing.xl)
                        .activityListRow()
                } else if viewModel.items.isEmpty, viewModel.loadState == .loaded {
                    Text("Rien de nouveau pour l'instant. L'aura reçue, les défis et les demandes arriveront ici.")
                        .font(DinizFont.interface(DinizFontSize.body))
                        .foregroundStyle(DinizPalette.textSecondary)
                        .padding(.top, DinizSpacing.xl)
                        .activityListRow()
                }
                ForEach(sections, id: \.0) { section in
                    Text(section.0)
                        .font(DinizFont.interface(DinizFontSize.label, weight: .medium))
                        .dinizTracking(2)
                        .foregroundStyle(DinizPalette.textMuted)
                        .padding(.top, DinizSpacing.xl)
                        .padding(.bottom, DinizSpacing.xs)
                        .accessibilityAddTraits(.isHeader)
                        .activityListRow()
                    ForEach(section.1) { item in
                        ActivityRow(item: item, action: action(for: item))
                            .activityListRow()
                            .swipeActions(edge: .leading, allowsFullSwipe: true) {
                                Button(role: .destructive) {
                                    Task { await viewModel.remove(item) }
                                } label: {
                                    Label("Effacer", systemImage: "trash")
                                }
                                .tint(DinizPalette.live)
                            }
                    }
                }
            }
            .listStyle(.plain)
            .scrollContentBackground(.hidden)
            .environment(\.defaultMinListRowHeight, 0)
            .contentMargins(.bottom, DinizSpacing.xxl, for: .scrollContent)
            .background(DinizPalette.background)
            .navigationTitle("Activité")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) { DinizCloseButton(action: onClose) }
                    .dinizPlain()
            }
        }
        .task { await viewModel.open() }
        .sheet(item: $readingNotice) { ref in
            ModerationNoticeSheet(viewModel: viewModel, decisionID: ref.id)
        }
    }

    /// Le bouton au bout de la ligne : répondre à une demande d'abonnement, voir le compte qui a accepté la mienne,
    /// une battle, une décision de modération.
    private func action(for item: ActivityItem) -> ActivityRow.Action? {
        switch item.kind {
        case .followRequest where onOpenRequests != nil:
            return .init(title: String(localized: "Répondre")) { onOpenRequests?() }
        case .challenge, .duelStarted, .duelWithdrawn, .battleResult:
            guard let onOpenBattle, !item.ref.isEmpty else { return nil }
            return .init(title: String(localized: "Voir")) { onOpenBattle(item.ref) }
        case .followAccepted where !item.actorHandle.isEmpty:
            return .init(title: String(localized: "Voir")) { onOpenProfile(item.actorHandle) }
        case .moderationDecision, .reportOutcome, .appealOutcome:
            return .init(title: String(localized: "Lire")) { readingNotice = NoticeRef(id: item.ref) }
        default:
            return nil
        }
    }

    private var sections: [(String, [ActivityItem])] {
        let calendar = Calendar.current
        let weekAgo = calendar.date(byAdding: .day, value: -7, to: .now) ?? .now
        let today = viewModel.items.filter { calendar.isDateInToday($0.createdAt) }
        let week = viewModel.items.filter { !calendar.isDateInToday($0.createdAt) && $0.createdAt >= weekAgo }
        let older = viewModel.items.filter { $0.createdAt < weekAgo }
        return [(String(localized: "AUJOURD'HUI"), today), (String(localized: "CETTE SEMAINE"), week), (String(localized: "PLUS ANCIEN"), older)].filter { !$0.1.isEmpty }
    }
}

/// Une ligne d'activité de modération ouverte : la décision qu'elle désigne.
private struct NoticeRef: Identifiable {
    let id: String
}

private struct ActivityRow: View {
    struct Action {
        let title: String
        let run: () -> Void
    }

    let item: ActivityItem
    var action: Action?

    var body: some View {
        HStack(alignment: action == nil ? .top : .center, spacing: DinizSpacing.md) {
            HStack(alignment: .top, spacing: DinizSpacing.md) {
                badge
                VStack(alignment: .leading, spacing: 2) {
                    Text(sentence)
                        .font(DinizFont.interface(DinizFontSize.bodyLarge))
                        .foregroundStyle(DinizPalette.textPrimary)
                    Text(item.createdAt.formatted(.relative(presentation: .named)))
                        .font(DinizFont.interface(DinizFontSize.caption))
                        .foregroundStyle(DinizPalette.textSecondary)
                }
            }
            .accessibilityElement(children: .combine)
            Spacer(minLength: DinizSpacing.sm)
            if let action {
                Button(action: action.run) {
                    Text(action.title)
                        .font(DinizFont.interface(DinizFontSize.caption + 1, weight: .semibold))
                        .foregroundStyle(DinizPalette.textPrimary)
                        .padding(.horizontal, DinizSpacing.md)
                        .frame(height: 30)
                        .overlay(Capsule().strokeBorder(DinizPalette.border, lineWidth: 1))
                        .frame(minHeight: 44)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            } else if item.isUnread {
                Circle().fill(DinizPalette.textPrimary).frame(width: 7, height: 7).padding(.top, 8)
                    .accessibilityLabel("Nouveau")
            }
        }
        .padding(.vertical, DinizSpacing.sm)
        .overlay(alignment: .bottom) { Rectangle().fill(DinizPalette.border).frame(height: 0.5) }
    }

    @ViewBuilder
    private var badge: some View {
        if item.actorName.isEmpty {
            Image(systemName: icon)
                .font(.system(size: 14, weight: .medium))
                .foregroundStyle(DinizPalette.textPrimary)
                .frame(width: 34, height: 34)
                .background(Circle().fill(DinizPalette.surface))
        } else {
            DinizAvatar(url: item.actorAvatarURL, name: item.actorName, size: 34)
        }
    }

    private var icon: String {
        switch item.kind {
        case .battleResult: "flag.checkered"
        case .newLogin: "lock.shield"
        case .moderationDecision: "shield"
        case .reportOutcome: "flag"
        case .appealOutcome: "scalemass"
        default: "bell"
        }
    }

    /// Le nom de qui a agi, en gras, suivi de « et 2 autres » s'il n'est pas seul : la phrase entière, avec ses
    /// accords, vient du catalogue.
    private var who: AttributedString {
        var name = AttributedString(item.actorName)
        name.font = DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold)
        guard item.othersCount > 0 else { return name }
        return AttributedString(localized: "\(name) et \(item.othersCount) autres")
    }

    private var points: String {
        let value = abs(item.points).formatted(.number.precision(.fractionLength(0...1)))
        return (item.points >= 0 ? "+" : "−") + value
    }

    /// Le nom entre guillemets : une œuvre publiée sans texte est « Sans titre », un duel de l'arène (sans thème) est
    /// « Arène ».
    private var titleText: String {
        guard item.title.isEmpty else { return item.title }
        return item.kind == .battleResult ? String(localized: "Arène") : String(localized: "Sans titre")
    }

    private var sentence: AttributedString {
        // Le titre et les points entrent tels quels, sans être lus comme du Markdown.
        let title = AttributedString(titleText)
        switch item.kind {
        case .auraReceived, .auraNegative:
            let points = AttributedString(self.points)
            return item.othersCount > 0
                ? AttributedString(localized: "\(who) ont donné \(points) à « \(title) »")
                : AttributedString(localized: "\(who) a donné \(points) à « \(title) »")
        case .challenge:
            return AttributedString(localized: "\(who) te défie : « \(title) »")
        case .duelStarted:
            // L'arène : DINIZ a mis mon œuvre en duel, sans nom d'en face (il tombe au résultat).
            if item.actorHandle.isEmpty {
                return AttributedString(String(localized: "Ton œuvre « \(titleText) » entre en battle"))
            }
            return AttributedString(localized: "\(who) commence un duel avec toi : « \(title) »")
        case .duelWithdrawn:
            return item.rank == 1
                ? AttributedString(localized: "\(who) se retire : tu gagnes « \(title) » par forfait")
                : AttributedString(localized: "\(who) se retire du duel « \(title) »")
        case .battleResult:
            return AttributedString(String(localized: "Battle « \(titleText) » terminée : tu es \(ordinal(item.rank))"))
        case .followRequest:
            return AttributedString(localized: "\(who) demande à s'abonner")
        case .followAccepted:
            return AttributedString(localized: "\(who) a accepté ta demande d'abonnement")
        case .newWork:
            return AttributedString(localized: "\(who) a publié « \(title) »")
        case .moderationDecision:
            return AttributedString(String(localized: "Décision de modération : « \(titleText) »"))
        case .reportOutcome:
            return AttributedString(String(localized: "Ton signalement a été examiné : « \(titleText) »"))
        case .appealOutcome:
            return AttributedString(String(localized: "Ton recours a été examiné : « \(titleText) »"))
        case .newLogin:
            // Une connexion à mon compte : si ce n'était pas moi, Paramètres → Sécurité pour déconnecter l'appareil.
            if item.ref == "recovery" {
                return AttributedString(String(localized: "Mot de passe changé avec un code de secours, sur \(deviceName)"))
            }
            return AttributedString(String(localized: "Nouvelle connexion à ton compte, sur \(deviceName)"))
        }
    }

    /// « 1er », « 2e », « 1st », « 2.º » : le rang, à la manière de la langue de l'app.
    private func ordinal(_ rank: Int) -> String {
        NumberFormatter.localizedString(from: NSNumber(value: rank), number: .ordinal)
    }

    /// L'appareil d'une connexion, ou « un appareil » pour une ancienne connexion sans nom.
    private var deviceName: String { item.title.isEmpty ? String(localized: "un appareil") : item.title }
}

/// Paramètres → Notifications : sur ce téléphone (l'autorisation d'iOS, demandée aussi après la connexion), puis un
/// interrupteur par type.
struct NotificationSettingsPage: View {
    @Bindable var viewModel: NotificationsViewModel
    @State private var phone: DinizPushPermission.Status?
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.openURL) private var openURL

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                if let phone { phoneSection(phone) }
                if viewModel.settings != nil {
                    header(String(localized: "AURA"))
                    toggle(String(localized: "Aura reçue"), String(localized: "Regroupée : une ligne par œuvre et par heure"), \.auraReceived)
                    toggle(String(localized: "Aura négative reçue"), nil, \.auraNegative)
                    header(String(localized: "BATTLES"))
                    toggle(String(localized: "Défis reçus"), nil, \.challenge)
                    toggle(String(localized: "Résultats et podiums"), nil, \.results)
                    header(String(localized: "ABONNEMENTS"))
                    toggle(String(localized: "Demandes d'abonnement"), nil, \.followRequest)
                    toggle(String(localized: "Nouvelle œuvre d'un créateur suivi"), nil, \.newWork)
                    header(String(localized: "E-MAIL"))
                    toggle(
                        String(localized: "Résumé de la semaine"),
                        String(localized: "Le dimanche, l'aura reçue et les œuvres de tes artistes, à ton adresse vérifiée"),
                        \.weeklyMail
                    )
                    if let message = viewModel.message {
                        Text(message)
                            .font(DinizFont.interface(DinizFontSize.body))
                            .foregroundStyle(DinizPalette.auraText)
                            .padding(.top, DinizSpacing.md)
                    }
                    Text("Diniz ne t'envoie jamais de relance pour te faire revenir, ni d'alerte sur tes abonnés.")
                        .font(DinizFont.interface(DinizFontSize.caption))
                        .foregroundStyle(DinizPalette.textMuted)
                        .padding(.top, DinizSpacing.xl)
                } else {
                    ProgressView().tint(DinizPalette.textSecondary).frame(maxWidth: .infinity, minHeight: 240)
                }
            }
            .padding(.horizontal, DinizSpacing.xl)
            .padding(.bottom, DinizSpacing.xxl)
        }
        .background(DinizPalette.background)
        .navigationTitle("Notifications")
        .navigationBarTitleDisplayMode(.inline)
        .task { await viewModel.loadSettings() }
        .task { phone = await DinizPushPermission.status() }
        // De retour des Réglages de l'iPhone : l'état a pu changer.
        .onChange(of: scenePhase) { _, phase in
            if phase == .active { Task { phone = await DinizPushPermission.status() } }
        }
    }

    /// Les nouveaux messages et les appels manqués, même app fermée : l'autorisation d'iOS, puis son état.
    private func phoneSection(_ status: DinizPushPermission.Status) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            header(String(localized: "SUR CET APPAREIL"))
            HStack(spacing: DinizSpacing.md) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(phoneTitle(status))
                        .font(DinizFont.interface(DinizFontSize.bodyLarge))
                        .foregroundStyle(DinizPalette.textPrimary)
                    Text(status == .refused
                         ? String(localized: "Elles se rallument dans les Réglages de ton appareil.")
                         : String(localized: "Les messages et ton activité, même app fermée."))
                        .font(DinizFont.interface(DinizFontSize.caption))
                        .foregroundStyle(DinizPalette.textSecondary)
                }
                .multilineTextAlignment(.leading)
                Spacer(minLength: DinizSpacing.sm)
                switch status {
                case .undecided:
                    DinizBarWord(verbatim: String(localized: "Activer"), isBold: true) {
                        Task { phone = await DinizPushPermission.request() }
                    }
                case .refused:
                    // Sa propre clé : « Réglages » seul nomme aussi l'outil qui ajuste une photo (« Adjust » en anglais).
                    DinizBarWord(verbatim: String(localized: "notifications.reglages", defaultValue: "Réglages")) {
                        if let url = URL(string: UIApplication.openSettingsURLString) { openURL(url) }
                    }
                case .allowed:
                    EmptyView()
                }
            }
            .padding(.vertical, DinizSpacing.sm)
            .overlay(alignment: .bottom) { Rectangle().fill(DinizPalette.border).frame(height: 0.5) }
        }
    }

    private func phoneTitle(_ status: DinizPushPermission.Status) -> String {
        switch status {
        case .undecided: String(localized: "Recevoir les notifications")
        case .allowed: String(localized: "Notifications activées")
        case .refused: String(localized: "Notifications coupées")
        }
    }

    private func header(_ title: String) -> some View {
        Text(title)
            .font(DinizFont.interface(DinizFontSize.label, weight: .medium))
            .dinizTracking(2)
            .foregroundStyle(DinizPalette.textMuted)
            .padding(.top, DinizSpacing.xl)
            .padding(.bottom, DinizSpacing.xs)
            .accessibilityAddTraits(.isHeader)
    }

    private func toggle(_ title: String, _ detail: String?, _ key: WritableKeyPath<NotificationSettings, Bool>) -> some View {
        Toggle(isOn: Binding(
            get: { viewModel.settings?[keyPath: key] ?? false },
            set: { value in Task { await viewModel.set(key, value) } }
        )) {
            VStack(alignment: .leading, spacing: 2) {
                Text(title)
                    .font(DinizFont.interface(DinizFontSize.bodyLarge))
                    .foregroundStyle(DinizPalette.textPrimary)
                if let detail {
                    Text(detail)
                        .font(DinizFont.interface(DinizFontSize.caption))
                        .foregroundStyle(DinizPalette.textSecondary)
                }
            }
        }
        .tint(DinizPalette.textPrimary)
        .padding(.vertical, DinizSpacing.sm)
        .overlay(alignment: .bottom) { Rectangle().fill(DinizPalette.border).frame(height: 0.5) }
    }
}

private extension View {
    /// Une ligne de l'activité dans la liste d'iOS : les marges et le fond de la page, sans le trait d'iOS (chaque ligne
    /// trace le sien).
    func activityListRow() -> some View {
        listRowInsets(EdgeInsets(top: 0, leading: DinizSpacing.xl, bottom: 0, trailing: DinizSpacing.xl))
            .listRowSeparator(.hidden)
            .listRowBackground(DinizPalette.background)
    }
}

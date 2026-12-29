import SwiftUI
import UIKit
import DinizDomain
import DinizUIKit

enum MessagesRoute: Hashable {
    case conversation(String)
    case settings
    case details(String)
    case shared(String, ChatShared)
    case search(String)
    /// « Qui écrit » : le réglage d'un groupe par son créateur, ceux qui écrivent, les demandes.
    case writers(String)
}

/// L'onglet Messages : la boîte, les groupes, les demandes, les conversations.
public struct MessagesScreen: View {
    private let center: MessagesCenter
    private let onOpenProfile: (String) -> Void
    private let opensRequestedConversations: Bool
    @State private var path: [MessagesRoute]
    /// iPad, deux colonnes : la conversation ouverte à droite, et ce qui s'empile au-dessus d'elle.
    @State private var opened: String?
    @State private var detailPath: [MessagesRoute] = []
    @State private var width: CGFloat = 0
    @Environment(\.horizontalSizeClass) private var sizeClass
    /// iPad : la capsule d'onglets, posée sur la messagerie.
    @Environment(\.dinizTabBarVisibility) private var tabBar

    /// - Parameters:
    ///   - startWith: une conversation à ouvrir tout de suite (« Écrire » depuis un profil).
    ///   - onOpenProfile: ouvre ce profil.
    ///   - opensRequestedConversations: la messagerie principale de l'app ouvre la conversation demandée par le
    ///     toucher d'une notification (`MessagesCenter.show(conversationID:)`).
    public init(
        center: MessagesCenter, startWith: String? = nil, onOpenProfile: @escaping (String) -> Void,
        opensRequestedConversations: Bool = false
    ) {
        self.center = center
        self.onOpenProfile = onOpenProfile
        self.opensRequestedConversations = opensRequestedConversations
        // La messagerie principale reprend où elle en était : plier ou déplier l'iPhone Duo recrée son écran.
        _path = State(initialValue: startWith.map { [.conversation($0)] } ?? (opensRequestedConversations ? center.place : []))
    }

    public var body: some View {
        Group {
            if isSplit { split } else { stack }
        }
        .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
        // La fenêtre change de largeur (Split View, rotation) : la conversation ouverte reste ouverte, d'une
        // disposition à l'autre.
        .onChange(of: isSplit) { _, split in
            if split {
                if case .conversation(let id) = path.first {
                    opened = id
                    detailPath = Array(path.dropFirst())
                } else {
                    detailPath = path
                }
                path = []
            } else {
                path = (opened.map { [MessagesRoute.conversation($0)] } ?? []) + detailPath
                opened = nil
                detailPath = []
            }
        }
        .onChange(of: place) { _, place in
            if opensRequestedConversations { center.place = place }
        }
        .tint(DinizPalette.textPrimary)
        // L'onglet touché alors qu'on y est déjà (la capsule de l'iPad) : retour à la boîte ; à deux colonnes, elle est
        // là, la conversation ouverte reste et ce qui la recouvre se referme.
        .onDinizReselect(DinizTabName.messages) {
            guard opensRequestedConversations else { return }
            path.removeAll()
            detailPath.removeAll()
        }
        // Un quart d'heure dehors : retour à la boîte, sauf si un message écrit attend d'être envoyé.
        .onDinizResume(atLeast: .reading) {
            let writing = (path + (opened.map { [MessagesRoute.conversation($0)] } ?? [])).contains { route in
                if case .conversation(let id) = route { center.hasUnsentText(id) } else { false }
            }
            if !writing {
                path.removeAll()
                opened = nil
                detailPath.removeAll()
            }
        }
        // Une notification touchée : sa conversation, posée sur la boîte (Retour y ramène).
        .onChange(of: center.requestedConversation, initial: true) { _, requested in
            guard opensRequestedConversations, let requested else { return }
            if isSplit {
                opened = requested
                detailPath = []
            } else {
                path = [.conversation(requested)]
            }
            center.requestHandled()
        }
        .environment(\.messagesCenter, center)
        .environment(\.messagesPath, isSplit ? splitPath : MessagesPath { route in path.append(route) } pop: { path.removeLast(min(1, path.count)) } reset: {
            path.removeAll()
        })
    }

    /// Où l'on en est, quelle que soit la disposition : la conversation ouverte, puis ce qui s'empile dessus (une seule
    /// des deux formes est remplie à la fois).
    private var place: [MessagesRoute] {
        path + (opened.map { [MessagesRoute.conversation($0)] } ?? []) + detailPath
    }

    /// iPad assez large : la boîte et la conversation ouverte côte à côte.
    private var isSplit: Bool { sizeClass == .regular && width >= Self.splitMinWidth }

    /// En dessous, la boîte serait trop étroite à côté d'une conversation : une seule colonne, comme sur iPhone.
    private static let splitMinWidth: CGFloat = 700

    /// Une seule pile : la boîte, puis ce qu'on y ouvre (iPhone, et iPad étroit).
    private var stack: some View {
        NavigationStack(path: $path) {
            InboxView(center: center)
                .navigationDestination(for: MessagesRoute.self) { route in
                    // Tout ce qui s'ouvre par-dessus la boîte cache la barre d'onglets, pas seulement la conversation :
                    // en revenant vite en arrière, elle réapparaissait sur les détails.
                    destination(route).dinizHidesTabBar()
                }
        }
    }

    /// Deux colonnes : la boîte à gauche, à droite la conversation ouverte et ce qu'on ouvre depuis elle (ses détails,
    /// ses médias, la recherche).
    private var split: some View {
        HStack(spacing: 0) {
            NavigationStack {
                InboxView(center: center)
                    // La boîte ne touche pas le bord droit de l'écran : la marge de ce bord (la barre d'état verticale
                    // de l'iPhone Duo ouvert) ne la concerne pas, la pile de navigation la lui transmettait quand même.
                    .ignoresSafeArea(.container, edges: .trailing)
            }
            .environment(\.messagesSelection, opened)
            .frame(width: DinizTablet.sideWidth)
            Rectangle().fill(DinizPalette.border).frame(width: 0.5).ignoresSafeArea()
            NavigationStack(path: $detailPath) {
                Group {
                    if let opened {
                        ConversationScreen(model: center.model(for: opened), center: center, onOpenProfile: onOpenProfile)
                            .id(opened)
                    } else {
                        DinizEmptyState(systemImage: "bubble.left.and.bubble.right", message: String(localized: "Choisis une conversation"))
                            .frame(maxWidth: .infinity, maxHeight: .infinity)
                            .background(DinizPalette.background)
                    }
                }
                .safeAreaInset(edge: .bottom, spacing: 0) { tabBarRoom }
                .navigationDestination(for: MessagesRoute.self) { route in
                    destination(route).safeAreaInset(edge: .bottom, spacing: 0) { tabBarRoom }
                }
            }
            // La boîte reste à côté : la capsule d'onglets reste là pour changer d'onglet ; le champ d'écriture
            // remonte au-dessus d'elle au lieu de la faire disparaître (comme sur iPhone, où l'on revient en arrière).
            .environment(\.dinizTabBarVisibility, nil)
        }
        .background(DinizPalette.background)
    }

    /// La place de la capsule d'onglets de l'iPad, sous chaque écran de la colonne de droite.
    private var tabBarRoom: some View {
        Color.clear.frame(height: tabBar == nil ? 0 : DinizTablet.tabBarClearance).allowsHitTesting(false)
    }

    /// Deux colonnes : ouvrir une conversation la pose à droite ; le reste s'empile au-dessus d'elle.
    private var splitPath: MessagesPath {
        MessagesPath { route in
            if case .conversation(let id) = route {
                opened = id
                detailPath = []
            } else {
                detailPath.append(route)
            }
        } pop: {
            if detailPath.isEmpty { opened = nil } else { detailPath.removeLast() }
        } reset: {
            opened = nil
            detailPath.removeAll()
        }
    }

    @ViewBuilder
    private func destination(_ route: MessagesRoute) -> some View {
        switch route {
        case .conversation(let id):
            ConversationScreen(model: center.model(for: id), center: center, onOpenProfile: onOpenProfile)
        case .settings:
            ChatSettingsScreen(center: center)
        case .details(let id):
            ConversationDetailsScreen(model: center.model(for: id), center: center, onOpenProfile: onOpenProfile)
        case .shared(let id, let what):
            SharedScreen(model: center.model(for: id), what: what)
        case .search(let id):
            ChatSearchScreen(model: center.model(for: id))
        case .writers(let id):
            GroupWritersScreen(model: center.model(for: id), onOpenProfile: onOpenProfile)
        }
    }
}

/// Naviguer dans la messagerie depuis ses écrans.
struct MessagesPath {
    let push: (MessagesRoute) -> Void
    let pop: () -> Void
    let reset: () -> Void

    init(push: @escaping (MessagesRoute) -> Void = { _ in }, pop: @escaping () -> Void = {}, reset: @escaping () -> Void = {}) {
        self.push = push
        self.pop = pop
        self.reset = reset
    }
}

extension EnvironmentValues {
    @Entry var messagesPath = MessagesPath()
    /// iPad, deux colonnes : la conversation ouverte à droite, que sa ligne de la boîte montre.
    @Entry var messagesSelection: String?
}

// MARK: - Boîte de réception

private struct InboxView: View {
    let center: MessagesCenter
    @Environment(\.messagesPath) private var path
    /// iPad, deux colonnes : la conversation ouverte à droite.
    @Environment(\.messagesSelection) private var selection
    @State private var folder: ChatFolder = .all
    @State private var query = ""
    @State private var isComposing = false
    /// La conversation glissée vers la droite : sa suppression attend la confirmation.
    @State private var removing: ChatConversation?
    /// La conversation tenue appuyée : l'épingler, ou retirer l'épingle.
    @State private var pinning: ChatConversation?
    /// La Genèse : la rangée des fragments, en haut de la messagerie.
    @Environment(\.dinizGenesis) private var genesis

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: DinizSpacing.lg) {
                Text("Messages")
                    .font(DinizFont.interface(32, weight: .bold))
                    .dinizTracking(-0.8)
                    .foregroundStyle(DinizPalette.textPrimary)
                    .padding(.horizontal, DinizSpacing.xl)
                if let genesis { GenesisRail(center: genesis) }
                ChatSearchField(placeholder: String(localized: "Rechercher"), text: $query)
                    .padding(.horizontal, DinizSpacing.xl)
                    .accessibilityLabel("Rechercher une conversation")
                // Tout · Groupes · Demandes : les onglets soulignés de l'app, le nombre de demandes en clair, sans pastille.
                DinizTabs([ChatFolder.all, .groups, .requests], selection: $folder, inset: DinizSpacing.xl) { option in
                    switch option {
                    case .all: String(localized: "Tout")
                    case .groups: String(localized: "Groupes")
                    case .requests:
                        center.summary.requests > 0
                            ? "\(String(localized: "Demandes")) \(center.summary.requests)"
                            : String(localized: "Demandes")
                    }
                }
                if let notice = center.inboxNotice {
                    Text(notice)
                        .font(DinizFont.interface(DinizFontSize.body))
                        .foregroundStyle(DinizPalette.auraText)
                        .padding(.horizontal, DinizSpacing.xl)
                }
                if folder == .requests {
                    Text("Des personnes que tu ne suis pas t'écrivent ici. Ouvre une demande pour tout lire : la personne ne sait pas que tu as lu tant que tu n'as pas accepté.")
                        .font(DinizFont.interface(DinizFontSize.body + 1))
                        .foregroundStyle(DinizPalette.textSecondary)
                        .padding(.horizontal, DinizSpacing.xl)
                    list
                } else {
                    list
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.top, DinizSpacing.sm)
        }
        .scrollDismissesKeyboard(.interactively)
        .background(DinizPalette.background)
        .refreshable {
            await center.load(folder, query: query)
            await genesis?.loadRail()
        }
        .task(id: "\(folder.rawValue)|\(query)") {
            if !query.isEmpty { try? await Task.sleep(for: .milliseconds(250)) }
            await center.load(folder, query: query)
        }
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button { isComposing = true } label: {
                    Image(systemName: "square.and.pencil").font(.system(size: 18, weight: .medium))
                        .frame(width: 44, height: 44)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Écrire ou créer un groupe")
            }
            .dinizPlain()
        }
        .toolbarBackground(.hidden, for: .navigationBar)
        .sheet(item: $pinning) { conversation in
            Group {
            DinizConfirmSheet(
                title: conversation.title,
                lines: conversation.pinned
                    ? [("pin.slash", String(localized: "Elle reprend sa place dans ta boîte, selon la date de son dernier message."))]
                    : [("pin", String(localized: "Elle reste en haut de ta boîte, trois au plus. Les autres n'en savent rien."))],
                action: conversation.pinned ? String(localized: "Retirer l'épingle") : String(localized: "Épingler")
            ) {
                Task { await center.pin(conversation, pinned: !conversation.pinned) }
            } header: {
                ConversationAvatar(conversation: conversation, size: 56)
            }
            }
            .dinizLayer(.transient)
        }
        // La conversation glissée : ce qui part, et ce que cela change, avant de supprimer.
        .sheet(item: $removing) { conversation in
            Group {
            DinizConfirmSheet(
                title: removalTitle(conversation), lines: removalConsequences(conversation),
                action: String(localized: "Supprimer"), isDestructive: true
            ) {
                // iPad, deux colonnes : ouverte à droite, elle s'y ferme aussi.
                if selection == conversation.id { path.reset() }
                Task { await center.remove(conversation) }
            } header: {
                ConversationAvatar(conversation: conversation, size: 56)
            }
            }
            .dinizLayer(.transient)
        }
        .sheet(isPresented: $isComposing) {
            Group {
                NewConversationSheet(center: center) { conversation in path.push(.conversation(conversation.id)) }
            }
            .dinizLayer(.work)
        }
    }

    @ViewBuilder
    private var list: some View {
        let conversations = center.conversations(folder)
        if conversations.isEmpty {
            switch center.state(folder) {
            case .failed:
                DinizLoadFailure(String(localized: "Impossible de charger tes messages")) { Task { await center.load(folder) } }
                    .frame(height: 320)
            case .loaded:
                emptyState
            default:
                ProgressView().tint(DinizPalette.textSecondary).frame(maxWidth: .infinity, minHeight: 200)
            }
        } else {
            LazyVStack(spacing: 0) {
                ForEach(conversations) { conversation in
                    // Appui long : l'épingler en haut de la boîte (une demande s'accepte d'abord).
                    DinizSwipeToRemove {
                        path.push(.conversation(conversation.id))
                    } onLongPress: {
                        if !conversation.isRequest { pinning = conversation }
                    } onRemove: {
                        removing = conversation
                    } content: {
                        ConversationRow(conversation: conversation)
                            .background(selection == conversation.id ? DinizPalette.surfaceRaised : .clear)
                    }
                    .accessibilityAction(named: Text("Supprimer la conversation")) { removing = conversation }
                }
            }
        }
    }

    /// Ce que l'on s'apprête à supprimer.
    private func removalTitle(_ conversation: ChatConversation) -> String {
        if conversation.isRequest { return String(localized: "Supprimer la demande de \(conversation.title) ?") }
        switch conversation.kind {
        case .direct: return String(localized: "Supprimer la conversation avec \(conversation.title) ?")
        case .group: return String(localized: "Supprimer le groupe « \(conversation.title) » de ta boîte ?")
        case .project: return String(localized: "Supprimer la conversation du projet « \(conversation.title) » ?")
        }
    }

    /// Et ce que cela change, pour moi et pour les autres, une conséquence par ligne.
    private func removalConsequences(_ conversation: ChatConversation) -> [(icon: String, text: String)] {
        let name = conversation.title
        if conversation.isRequest {
            return [
                ("tray", String(localized: "Elle disparaît de tes demandes.")),
                ("eye.slash", String(localized: "\(name) n'en sait rien et ne voit pas que tu l'as lue.")),
            ]
        }
        switch conversation.kind {
        case .direct:
            return [
                ("tray", String(localized: "Elle disparaît de ta boîte avec tous ses messages, de ton côté seulement.")),
                ("person", String(localized: "\(name) garde la sienne et n'en sait rien.")),
                ("arrow.uturn.backward", String(localized: "Si cette personne t'écrit de nouveau, la conversation revient, vide.")),
            ]
        case .group:
            return [
                ("tray", String(localized: "Ses messages disparaissent de ton côté seulement.")),
                ("person.2", String(localized: "Tu restes membre : le prochain message le fera revenir.")),
                ("rectangle.portrait.and.arrow.right", String(localized: "Pour ne plus rien recevoir, quitte le groupe depuis ses détails.")),
            ]
        case .project:
            return [
                ("tray", String(localized: "Ses messages disparaissent de ton côté seulement.")),
                ("person.3", String(localized: "L'équipe garde les siens.")),
                ("arrow.uturn.backward", String(localized: "Tu restes dans l'équipe : le prochain message la fera revenir.")),
            ]
        }
    }

    @ViewBuilder
    private var emptyState: some View {
        switch folder {
        case .requests:
            DinizEmptyState(systemImage: "tray", message: String(localized: "Aucune demande pour l'instant"))
                .frame(height: 220)
        case .groups:
            DinizEmptyState(systemImage: "person.2", message: String(localized: "Crée un groupe avec le crayon, en haut"))
                .frame(height: 320)
        case .all:
            DinizEmptyState(systemImage: "paperplane", message: String(localized: "Écris à quelqu'un avec le crayon, en haut"))
                .frame(height: 320)
        }
    }
}

// MARK: - Une ligne de la boîte

struct ConversationRow: View {
    let conversation: ChatConversation

    var body: some View {
        let unread = conversation.unread > 0
        HStack(spacing: DinizSpacing.md) {
            ConversationAvatar(conversation: conversation, size: 52)
            VStack(alignment: .leading, spacing: 2) {
                HStack(alignment: .firstTextBaseline, spacing: DinizSpacing.sm) {
                    title(unread: unread)
                    Spacer(minLength: DinizSpacing.sm)
                    Text(ChatFormat.inboxDate(conversation.lastAt))
                        .font(DinizFont.interface(DinizFontSize.caption))
                        .foregroundStyle(DinizPalette.textMuted)
                }
                // Un groupe : qui y écrit et combien ils sont, sous son nom.
                if conversation.kind == .group {
                    Text(ChatFormat.groupLine(conversation))
                        .font(DinizFont.interface(DinizFontSize.caption))
                        .foregroundStyle(DinizPalette.textMuted)
                        .lineLimit(1)
                }
                HStack(spacing: DinizSpacing.sm) {
                    Text(conversation.lastText)
                        .font(DinizFont.interface(DinizFontSize.body + 1))
                        .foregroundStyle(unread ? DinizPalette.textPrimary : DinizPalette.textSecondary)
                        .lineLimit(1)
                    Spacer(minLength: DinizSpacing.sm)
                    if conversation.muted {
                        Image(systemName: "bell.slash").font(.system(size: 12)).foregroundStyle(DinizPalette.textMuted)
                    }
                    if conversation.pinned {
                        Image(systemName: "pin.fill").font(.system(size: 11)).foregroundStyle(DinizPalette.textMuted)
                            .accessibilityLabel("Épinglée")
                    }
                    if unread { CountBadge(count: conversation.unread) }
                }
            }
        }
        .padding(.horizontal, DinizSpacing.xl)
        .padding(.vertical, 11)
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
        .accessibilityHint(unread ? String(localized: "\(conversation.unread) non lus") : "")
    }

    @ViewBuilder
    private func title(unread: Bool) -> some View {
        if conversation.kind == .project {
            Text(conversation.title)
                .font(DinizFont.oeuvre(21))
                .foregroundStyle(DinizPalette.textPrimary)
                .lineLimit(1)
        } else {
            Text(conversation.title)
                .font(DinizFont.interface(16, weight: unread ? .semibold : .medium))
                .foregroundStyle(DinizPalette.textPrimary)
                .lineLimit(1)
        }
    }
}

/// La photo d'une conversation : la personne en rond ; un groupe en carré arrondi (sa photo, sinon ses initiales) ; la
/// couverture d'un ancien projet.
struct ConversationAvatar: View {
    let conversation: ChatConversation
    let size: CGFloat

    var body: some View {
        switch conversation.kind {
        case .project:
            // La couverture du projet ; tant qu'elle n'est pas là (ou s'il n'en a pas), un pictogramme.
            DinizPalette.surfaceRaised
                .overlay { Image(systemName: "film").foregroundStyle(DinizPalette.textSecondary) }
                .overlay {
                    if let cover = conversation.project?.coverURL { DinizCachedImage(url: cover, fills: true) }
                }
                .frame(width: size, height: size)
                .clipShape(RoundedRectangle(cornerRadius: size * 0.27))
                .accessibilityHidden(true)
        case .group:
            GroupAvatar(title: conversation.title, photoURL: conversation.photoURL, size: size)
        case .direct:
            let person = conversation.avatars.first
            DinizAvatar(url: person?.avatarURL, name: person?.displayName ?? conversation.title, size: size)
                .accessibilityHidden(true)
        }
    }
}

/// La photo d'un groupe : un carré arrondi (un rond dit « une personne ») ; sans photo, les initiales de son nom.
struct GroupAvatar: View {
    let title: String
    let photoURL: URL?
    let size: CGFloat

    var body: some View {
        DinizPalette.surfaceRaised
            .overlay {
                Text(initials)
                    .font(DinizFont.interface(max(size * 0.31, 11), weight: .semibold))
                    .foregroundStyle(DinizPalette.textSecondary)
            }
            .overlay {
                if let photoURL { DinizCachedImage(url: photoURL, fills: true) }
            }
            .frame(width: size, height: size)
            .clipShape(RoundedRectangle(cornerRadius: size * 0.27))
            .accessibilityHidden(true)
    }

    private var initials: String {
        let words = title.split(separator: " ")
        let letters = [words.first, words.count > 1 ? words.last : nil].compactMap { $0?.first }
        return letters.isEmpty ? "·" : String(letters).uppercased()
    }
}

/// Le nombre de non-lus, en pastille pleine.
struct CountBadge: View {
    let count: Int

    var body: some View {
        Text(count > 99 ? "99+" : "\(count)")
            .font(DinizFont.interface(DinizFontSize.caption, weight: .bold))
            .foregroundStyle(DinizPalette.onAura)
            .padding(.horizontal, 6)
            .frame(minWidth: 20, minHeight: 20)
            .background(Capsule().fill(DinizPalette.aura))
    }
}

/// Le champ de recherche de la messagerie.
struct ChatSearchField: View {
    let placeholder: String
    @Binding var text: String

    var body: some View {
        HStack(spacing: DinizSpacing.sm) {
            Image(systemName: "magnifyingglass").foregroundStyle(DinizPalette.textSecondary)
            TextField(placeholder, text: $text)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                .submitLabel(.search)
            if !text.isEmpty {
                Button { text = "" } label: { Image(systemName: "xmark.circle.fill").foregroundStyle(DinizPalette.textMuted) }
                    .buttonStyle(.plain)
                    .accessibilityLabel("Effacer")
            }
        }
        .font(DinizFont.interface(DinizFontSize.bodyLarge))
        .foregroundStyle(DinizPalette.textPrimary)
        .padding(.horizontal, DinizSpacing.md)
        .frame(height: 38)
        .background(RoundedRectangle(cornerRadius: 12).fill(DinizPalette.surface))
    }
}

extension WhoCanWrite {
    var label: String {
        switch self {
        case .everyone: String(localized: "Tout le monde")
        case .following: String(localized: "Les comptes que je suis")
        case .nobody: String(localized: "Personne")
        }
    }

    var detail: String {
        switch self {
        case .everyone: String(localized: "Ceux que tu ne suis pas arrivent dans Demandes")
        case .following: String(localized: "Les autres ne peuvent pas t'écrire")
        case .nobody: String(localized: "Tu peux toujours écrire aux autres")
        }
    }
}

/// Une œuvre partagée, ouverte en plein écran (avec sa suite dans l'infini).
struct OpenedWork: Identifiable {
    let id: String
}

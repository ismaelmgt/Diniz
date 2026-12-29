import SwiftUI
import DinizDomain
import DinizUIKit

public struct ProfileScreen: View {
    @State private var viewModel: ProfileViewModel
    /// Signaler l'œuvre d'une mention.
    private let reporter: Reporter?
    /// Ouvre une battle de l'activité dans l'onglet Battles (navigation assemblée par l'app, comme pour une
    /// notification) ; sans elle, les lignes de battle restent sans bouton.
    private let onOpenBattle: ((String) -> Void)?
    /// Mes Mentions (moi seul) : le point sur le profil, la liste.
    @State private var mentions: MentionsModel?
    /// Onglet affiché : Public, Infinite, Mentions, ou mes Enregistrés (visibles par moi seul).
    @State private var face = OwnFace.publicFace
    @State private var isEditingProfile = false
    /// Le « + » : choisir ce qu'on crée (une publication, une story), puis l'ouvrir une fois le choix refermé.
    @State private var isChoosingCreation = false
    @State private var creation: Creation?
    @State private var isComposingStory = false
    @State private var isStartingLive = false
    @Environment(\.dinizLive) private var liveScreens
    @Environment(\.dinizGenesis) private var genesis
    @State private var isShowingAura = false
    @AppStorage(DinizPreferences.auraHintDismissedKey) private var isAuraHintDismissed = false
    @Environment(\.dinizSaves) private var saves
    @Environment(\.dinizOpenProfile) private var openProfile
    @Environment(\.publicationCenter) private var publicationCenter

    private enum OwnFace: Hashable { case publicFace, echoes, mentions, saved }
    fileprivate enum Creation { case publication, story, live }

    /// Les demandes d'abonnement : accepter, refuser, ou toucher un nom pour voir son profil.
    private var requestsSheet: some View {
        FollowRequestsList(
            requests: viewModel.state.followRequests,
            onAnswer: { handle, accept in viewModel.send(.answerRequest(handle: handle, accept: accept)) },
            onOpen: { handle in
                viewModel.send(.dismissRequests)
                if viewModel.state.isActivityPresented { viewModel.send(.dismissActivity) }
                openProfile(handle)
            }
        )
        .presentationDetents([.medium, .large])
        .dinizLayer(.transient)
    }

    public init(
        viewModel: ProfileViewModel, reporter: Reporter? = nil,
        onOpenBattle: ((String) -> Void)? = nil
    ) {
        _viewModel = State(initialValue: viewModel)
        self.reporter = reporter
        self.onOpenBattle = onOpenBattle
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: DinizSpacing.lg) {
            VStack(alignment: .leading, spacing: 0) {
            if viewModel.state.account != nil {
                // Publier : un « + » en haut à gauche, comme sur Instagram ; notifications et réglages à droite.
                HStack(spacing: DinizSpacing.sm) {
                    Button {
                        if genesis == nil { viewModel.send(.openPublishForm) } else { isChoosingCreation = true }
                    } label: {
                        Image(systemName: "plus")
                            .font(.system(size: 24, weight: .regular))
                            .foregroundStyle(DinizPalette.textPrimary)
                            .frame(width: 44, height: 44, alignment: .leading)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel("Créer")
                    Spacer()
                    // La messagerie : une icône simple, sans pastille ni chiffre.
                    ActivityBell(hasUnread: viewModel.notifications.hasUnread) { viewModel.send(.openActivity) }
                    Button {
                        viewModel.send(.openSettings)
                    } label: {
                        Image(systemName: "gearshape")
                            .font(.system(size: 20, weight: .regular))
                            .foregroundStyle(DinizPalette.textPrimary)
                            .frame(width: 44, height: 44)
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel("Paramètres")
                }
                .dinizFixedLayout()
                .padding(.horizontal, DinizSpacing.xl)
            }
            }
            if let account = viewModel.state.account {
                signedIn(account)
            } else {
                ProgressView().tint(DinizPalette.textSecondary).frame(maxWidth: .infinity, maxHeight: .infinity)
            }
            Spacer(minLength: 0)
        }
        // iPad : le profil dans une colonne de page ; sa grille y prend plus de colonnes.
        .dinizTabletColumn(DinizTablet.pageWidth)
        .background(DinizPalette.background)
        .onAppear { viewModel.send(.load) }
        // Les demandes d'abonnement ; ouvertes depuis l'activité, elles passent par-dessus elle (plus bas).
        .sheet(isPresented: Binding(
            get: { viewModel.state.isRequestsPresented && !viewModel.state.isActivityPresented },
            set: { if !$0 { viewModel.send(.dismissRequests) } }
        )) {
            requestsSheet
        }
        .sheet(isPresented: Binding(
            get: { viewModel.state.isFollowingPresented },
            set: { if !$0 { viewModel.send(.dismissFollowing) } }
        )) {
            Group {
                FollowingList(
                    following: viewModel.state.following,
                    onToggle: { viewModel.send(.toggleFollowing(handle: $0)) },
                    onOpen: { handle in
                        viewModel.send(.dismissFollowing)
                        openProfile(handle)
                    }
                )
                .presentationDetents([.medium, .large])
            }
            .dinizLayer(.transient)
        }
        .sheet(isPresented: Binding(
            get: { viewModel.state.isFollowersPresented },
            set: { if !$0 { viewModel.send(.dismissFollowers) } }
        )) {
            Group {
                FollowersList(
                    followers: viewModel.state.followers,
                    onRemove: { viewModel.send(.removeFollower(handle: $0)) },
                    onOpen: { handle in
                        viewModel.send(.dismissFollowers)
                        openProfile(handle)
                    }
                )
                .presentationDetents([.medium, .large])
            }
            .dinizLayer(.transient)
        }
        .sheet(isPresented: Binding(
            get: { viewModel.state.statsWorkID != nil },
            set: { if !$0 { viewModel.send(.dismissWorkStats) } }
        )) {
            Group {
                if let id = viewModel.state.statsWorkID {
                    NavigationStack { WorkStatsPage(stats: viewModel.stats, workID: id) }
                        .tint(DinizPalette.textPrimary)
                        .presentationDetents([.large])
                }
            }
            .dinizLayer(.transient)
        }
        .sheet(isPresented: Binding(
            get: { viewModel.state.isActivityPresented },
            set: { if !$0 { viewModel.send(.dismissActivity) } }
        )) {
            Group {
                ActivityScreen(
                    viewModel: viewModel.notifications,
                    onOpenProfile: { handle in
                        viewModel.send(.dismissActivity)
                        openProfile(handle)
                    },
                    // Comme une notification de demande touchée : les demandes relues, puis leur liste.
                    onOpenRequests: {
                        viewModel.send(.load)
                        viewModel.send(.openRequests)
                    },
                    onOpenBattle: onOpenBattle.map { open in
                        { battleID in
                            viewModel.send(.dismissActivity)
                            open(battleID)
                        }
                    },
                    onClose: { viewModel.send(.dismissActivity) }
                )
                    .presentationDetents([.large])
                    .sheet(isPresented: Binding(
                        get: { viewModel.state.isRequestsPresented },
                        set: { if !$0 { viewModel.send(.dismissRequests) } }
                    )) {
                        requestsSheet
                    }
            }
            .dinizLayer(.transient)
        }
        .fullScreenCover(isPresented: Binding(
            get: { viewModel.state.isSettingsPresented },
            set: { if !$0 { viewModel.send(.dismissSettings) } }
        )) {
            Group {
                SettingsScreen(viewModel: viewModel)
                    // iPad : les réglages dans une colonne de lecture.
                    .dinizTabletColumn()
                    .background(DinizPalette.background.ignoresSafeArea())
            }
            .dinizLayer(.reading)
        }
        .sheet(isPresented: $isChoosingCreation, onDismiss: {
            switch creation {
            case .publication: viewModel.send(.openPublishForm)
            case .story: isComposingStory = true
            case .live: isStartingLive = true
            case nil: break
            }
            creation = nil
        }) {
            Group {
                CreateSheet(showsLive: liveScreens != nil) { creation = $0 }
            }
            .dinizLayer(.transient)
        }
        .fullScreenCover(isPresented: $isStartingLive) {
            Group { liveScreens?.host { isStartingLive = false } }
                .dinizLayer(.work)
        }
        .fullScreenCover(isPresented: $isComposingStory) {
            Group {
                if let genesis { StoryCreator(center: genesis) { isComposingStory = false } }
            }
            .dinizLayer(.work)
        }
        .fullScreenCover(isPresented: Binding(
            get: { viewModel.state.isPublishFormPresented },
            set: { if !$0 { viewModel.send(.dismissPublishForm) } }
        )) {
            Group {
                if let publicationCenter {
                    // La création repensée : brouillons gardés sur le serveur, envoi en fond, retouches en réglages.
                    PublicationStudio(center: publicationCenter, domains: viewModel.state.openDomains) {
                        viewModel.send(.dismissPublishForm)
                    }
                } else {
                    WorkSubmissionForm(
                        heading: String(localized: "Publier une œuvre"),
                        domains: viewModel.state.openDomains,
                        actionTitle: String(localized: "Publier"),
                        isSending: viewModel.state.isSending,
                        message: viewModel.state.message,
                        maxMedia: 10
                    ) { domain, title, media, credits in
                        viewModel.send(.publish(domain: domain, title: title, media: media, credits: credits))
                    }
                    .presentationDetents([.large])
                }
            }
            .dinizLayer(.work)
        }
    }

    private func signedIn(_ account: Account) -> some View {
        ScrollView {
        VStack(alignment: .leading, spacing: DinizSpacing.xl) {
            header(account)
            faceSwitch
            if face == .saved {
                DinizSavedTab()
            }
            if face == .echoes {
                EchoProfileSection(handle: account.handle, isMine: true, pinned: account.pinnedThreads) { id in
                    Task { await viewModel.togglePin(id, in: .infinite) }
                }
            }
            if face == .mentions, let mentions {
                MentionsSection(model: mentions, reporter: reporter)
            }
            if face == .publicFace {
            if !viewModel.state.followRequests.isEmpty {
                FollowRequestsBanner(requests: viewModel.state.followRequests) { viewModel.send(.openRequests) }
            }
            // Sans aura : comment allumer le premier cran (visible par moi seul, refermable jusqu'à la connexion suivante).
            if viewModel.state.auras.isEmpty && !isAuraHintDismissed {
                HStack(alignment: .top, spacing: DinizSpacing.sm) {
                    AuraSparkleShape().fill(DinizPalette.auraText).frame(width: 13, height: 13).padding(.top, 2)
                    (Text("Visible seulement par toi : ") + Text("ton aura naît des dons reçus sur tes œuvres").fontWeight(.semibold).foregroundStyle(DinizPalette.textPrimary)
                        + Text(". Choisis un domaine en publiant pour allumer le premier cran."))
                        .font(DinizFont.interface(DinizFontSize.caption + 1))
                        .foregroundStyle(DinizPalette.textSecondary)
                        .fixedSize(horizontal: false, vertical: true)
                    Spacer(minLength: 0)
                    Button { withAnimation { isAuraHintDismissed = true } } label: {
                        Image(systemName: "xmark")
                            .font(.system(size: 12, weight: .semibold))
                            .foregroundStyle(DinizPalette.textMuted)
                            .frame(width: 28, height: 28)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel("Fermer")
                }
                .padding(DinizSpacing.md)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(RoundedRectangle(cornerRadius: 16).fill(DinizPalette.surface))
                .overlay(RoundedRectangle(cornerRadius: 16).strokeBorder(DinizPalette.border, lineWidth: 1))
            }
        }
        }
        .padding(.horizontal, DinizSpacing.xl)
            if face == .publicFace, let showcase = viewModel.showcase {
                // Appui long sur une de mes œuvres : l'épingler en tête de l'atelier (3 au plus).
                CreatorShowcase(viewModel: showcase, onPin: { work in Task { await viewModel.togglePin(work.id) } })
                    .padding(.top, DinizSpacing.xl)
            }
        }
        .sheet(isPresented: $isEditingProfile) {
            Group {
                ProfileEditorSheet(account: account, viewModel: viewModel)
            }
            .dinizLayer(.work)
        }
        .sheet(isPresented: $isShowingAura) {
            Group {
                DinizAuraSheet(name: account.displayName, url: account.avatarURL, auras: viewModel.state.auras, isMine: true)
                    .dinizFittedSheet()
            }
            .dinizLayer(.transient)
        }
    }

    /// Ma photo à côté de mon nom (ma story en cours, ou la photo en grand ; un appui long modifie le profil), ma
    /// présentation, mes liens.
    private func header(_ account: Account) -> some View {
        VStack(alignment: .leading, spacing: DinizSpacing.md) {
            HStack(spacing: DinizSpacing.md + 2) {
                // L'anneau d'aura : douze crans autour de la photo, un par palier ; ma story en cours l'entoure.
                DinizProfileAvatar(
                    handle: account.handle, url: account.avatarURL, name: account.displayName, size: 72,
                    palier: DinizAuraScale.best(viewModel.state.auras)?.palier ?? 0
                ) { isEditingProfile = true }
                VStack(alignment: .leading, spacing: DinizSpacing.xs) {
                    Text(account.displayName)
                        .font(DinizFont.interface(30, weight: .bold))
                        .dinizTracking(-0.8)
                        .lineLimit(2)
                        .minimumScaleFactor(0.7)
                        .foregroundStyle(DinizPalette.textPrimary)
                        .accessibilityAddTraits(.isHeader)
                    handleLine(account)
                    Button { isShowingAura = true } label: { DinizAuraLine(auras: viewModel.state.auras) }
                        .buttonStyle(.plain)
                }
            }
            if !account.bio.isEmpty {
                Text(account.bio)
                    .font(DinizFont.interface(DinizFontSize.bodyLarge))
                    .foregroundStyle(DinizPalette.textPrimary)
                    .fixedSize(horizontal: false, vertical: true)
                    // La bio s'aligne du côté où elle commence (à droite si elle est en arabe), sans rien déplacer autour.
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .dinizParagraph(account.bio)
            }
            DinizProfileLinks(links: account.links)
        }
    }

    /// « @identifiant · N abonnés · N abonnements », sur une seule ligne : quand elle est trop longue (iPhone Duo fermé,
    /// langue aux mots longs), toute la ligne réduit sa police ensemble avant que rien soit coupé.
    private func handleLine(_ account: Account) -> some View {
        ViewThatFits(in: .horizontal) {
            handleLine(account, scale: 1)
            handleLine(account, scale: 0.92)
            handleLine(account, scale: 0.85)
            handleLine(account, scale: 0.78)
        }
        .task { if viewModel.stats.stats == nil { await viewModel.stats.load() } }
    }

    private func handleLine(_ account: Account, scale: CGFloat) -> some View {
        HStack(spacing: 6) {
            Text("@\(account.handle)").foregroundStyle(DinizPalette.textSecondary)
            // Mes abonnés : visibles par moi seul, sur mon propre profil ; le toucher ouvre leur liste.
            if let followers = viewModel.stats.stats?.followersCount {
                Text("·").foregroundStyle(DinizPalette.textMuted).accessibilityHidden(true)
                FollowersIndicator(count: followers) { viewModel.send(.openFollowers) }.layoutPriority(1)
            }
            // Mes abonnements, à côté, écrits comme les abonnés.
            Text("·").foregroundStyle(DinizPalette.textMuted).accessibilityHidden(true)
            FollowingIndicator(following: viewModel.state.following) { viewModel.send(.openFollowing) }.layoutPriority(1)
        }
        .font(DinizFont.interface(DinizFontSize.body * scale))
        .lineLimit(1)
    }

    /// Public (aura, œuvres), Infinite (mes fils), Mentions, et mes Enregistrés (visibles par moi seul) : le signet,
    /// tout à droite.
    private var faceSwitch: some View {
        let faces: [OwnFace] = [.publicFace, .echoes] + (mentions != nil ? [.mentions] : [])
        return DinizTabs(
            faces, selection: $face,
            iconTab: saves != nil ? .init(.saved, systemImage: "bookmark", label: String(localized: "Enregistrés")) : nil
        ) { face in
            switch face {
            case .publicFace: String(localized: "Public")
            case .echoes: String(localized: "Infinite")
            // Mes Mentions (moi seul) : un point quand il y a du nouveau.
            case .mentions: (mentions?.unseen ?? 0) > 0 ? String(localized: "Mentions •") : String(localized: "Mentions")
            case .saved: String(localized: "Enregistrés")
            }
        }
        .task {
            if mentions == nil, let publicationCenter {
                mentions = MentionsModel(repository: publicationCenter.repository)
            }
            await mentions?.load()
        }
    }

}

/// Définir ou changer son mot de passe. La confirmation évite une faute de frappe.
struct PasswordForm: View {
    let hasPassword: Bool
    let isSending: Bool
    let message: String?
    let onSave: (String, String) -> Void

    @State private var current = ""
    @State private var new = ""
    @State private var confirmation = ""

    private var mismatch: Bool { !confirmation.isEmpty && confirmation != new }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: DinizSpacing.md) {
                Text(hasPassword ? "Changer le mot de passe" : "Définir un mot de passe")
                    .font(DinizFont.interface(DinizFontSize.title, weight: .bold))
                    .foregroundStyle(DinizPalette.textPrimary)
                Text("Tes autres appareils seront déconnectés ; celui-ci reste connecté.")
                    .font(DinizFont.interface(DinizFontSize.body))
                    .foregroundStyle(DinizPalette.textSecondary)
                if hasPassword {
                    DinizTextField(String(localized: "Mot de passe actuel"), text: $current, kind: .password)
                }
                DinizTextField(String(localized: "Nouveau mot de passe (10 caractères au moins)"), text: $new, kind: .newPassword)
                DinizTextField(String(localized: "Confirme le nouveau mot de passe"), text: $confirmation, kind: .newPassword)
                if mismatch {
                    Text("Les deux mots de passe ne sont pas identiques.")
                        .font(DinizFont.interface(DinizFontSize.body))
                        .foregroundStyle(DinizPalette.auraText)
                } else if let message {
                    Text(message).font(DinizFont.interface(DinizFontSize.body)).foregroundStyle(DinizPalette.auraText)
                }
                Button {
                    onSave(current, new)
                } label: {
                    Group {
                        if isSending { ProgressView().tint(DinizPalette.onPrimary) } else { Text("Enregistrer") }
                    }
                    .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                    .foregroundStyle(DinizPalette.onPrimary)
                    .frame(maxWidth: .infinity, minHeight: 48)
                    .background(Capsule().fill(DinizPalette.textPrimary))
                }
                .buttonStyle(.plain)
                .disabled(isSending || new.count < 10 || new != confirmation || (hasPassword && current.isEmpty))
                .opacity(new.count < 10 || new != confirmation ? 0.5 : 1)
            }
            .padding(DinizSpacing.xl)
        }
        .background(DinizPalette.background)
    }
}

/// « Créer », comme sur la maquette : un titre, deux lignes (Une publication · Une story) dans une carte, Annuler.
private struct CreateSheet: View {
    /// « Un direct » : seulement quand les directs sont allumés dans cette version de l'app.
    let showsLive: Bool
    let onPick: (ProfileScreen.Creation) -> Void
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        VStack(alignment: .leading, spacing: DinizSpacing.md + 2) {
            Text("Créer")
                .font(DinizFont.interface(22, weight: .bold))
                .accessibilityAddTraits(.isHeader)
            VStack(spacing: 0) {
                row(icon: AnyView(GridIcon()), title: String(localized: "Une publication"),
                    detail: String(localized: "Une œuvre sur ton profil et dans les fils"), divided: false) { onPick(.publication) }
                row(icon: AnyView(Circle().stroke(DinizPalette.textSecondary, style: StrokeStyle(lineWidth: 1.8, dash: [3, 2.6])).padding(3)),
                    title: String(localized: "Une story"),
                    detail: String(localized: "Visible 24 h par tes abonnés, en haut de leurs Messages"), divided: true) { onPick(.story) }
                if showsLive {
                    row(icon: AnyView(LiveIcon()), title: String(localized: "Un direct"),
                        detail: String(localized: "Filme ton atelier en direct pour tes abonnés"), divided: true) { onPick(.live) }
                }
            }
            .background(RoundedRectangle(cornerRadius: 14).fill(DinizPalette.surface))
            .overlay(RoundedRectangle(cornerRadius: 14).strokeBorder(DinizPalette.border, lineWidth: 1))
            .clipShape(RoundedRectangle(cornerRadius: 14))
            Button { dismiss() } label: {
                Text("Annuler")
                    .font(DinizFont.interface(16, weight: .medium))
                    .frame(maxWidth: .infinity, minHeight: 48)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
        }
        .foregroundStyle(DinizPalette.textPrimary)
        .padding(.horizontal, DinizSpacing.xl)
        .padding(.top, DinizSpacing.xl)
        .background(DinizPalette.background)
        .dinizFittedSheet()
    }

    private func row(icon: AnyView, title: String, detail: String, divided: Bool, action: @escaping () -> Void) -> some View {
        Button {
            dismiss()
            action()
        } label: {
            HStack(spacing: 14) {
                icon.frame(width: 20, height: 20).accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).font(DinizFont.interface(16))
                    Text(detail).font(DinizFont.interface(12)).foregroundStyle(DinizPalette.textSecondary)
                }
                Spacer(minLength: 0)
            }
            .padding(.horizontal, DinizSpacing.lg)
            .padding(.vertical, DinizSpacing.sm)
            .frame(minHeight: 64)
            .contentShape(Rectangle())
            .overlay(alignment: .top) {
                if divided { Rectangle().fill(DinizPalette.border).frame(height: 1).padding(.leading, DinizSpacing.lg) }
            }
        }
        .buttonStyle(.plain)
    }

    /// Un point rouge et ses ondes : un direct.
    private struct LiveIcon: View {
        var body: some View {
            ZStack {
                Circle().fill(DinizPalette.live).frame(width: 5.5, height: 5.5)
                ForEach([0.5, 0.95], id: \.self) { scale in
                    // Une onde à gauche, la même tournée à droite.
                    ForEach([0.0, 180.0], id: \.self) { angle in
                        Circle().trim(from: 0.375, to: 0.625)
                            .stroke(DinizPalette.live, style: StrokeStyle(lineWidth: 1.8, lineCap: .round))
                            .scaleEffect(scale)
                            .rotationEffect(.degrees(angle))
                    }
                }
            }
        }
    }

    /// Quatre carrés arrondis : une publication (la grille du profil).
    private struct GridIcon: View {
        var body: some View {
            Grid(horizontalSpacing: 2.5, verticalSpacing: 2.5) {
                GridRow { cell; cell }
                GridRow { cell; cell }
            }
            .padding(2.5)
        }

        private var cell: some View {
            RoundedRectangle(cornerRadius: 1.8).stroke(DinizPalette.textSecondary, lineWidth: 1.8)
        }
    }
}

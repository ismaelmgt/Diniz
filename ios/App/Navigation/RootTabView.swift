import SwiftUI
import DinizUIKit
import FeedFeature
import EchoFeature
import BattlesFeature
import MessagesFeature
#if DINIZ_CALLS
import VoiceFeature
#endif
import ProfileFeature

/// Barre d'onglets : Général · Infinite · Battles · Messages · Profil.
struct RootTabView: View {
    let container: AppContainer
    @State private var tab: RootTab = .general
    /// Comptes visités, d'où qu'on vienne : chaque page se pose sur l'onglet (la barre reste), Retour revient d'une page.
    @State private var visits: [CreatorProfileViewModel] = []
    /// Glissé depuis le bord gauche de la page visitée : elle suit le doigt, puis se referme ou revient.
    @State private var backDrag: CGFloat = 0

    /// iPad (taille horizontale « regular ») : les mêmes onglets, en capsule flottante en bas.
    @Environment(\.horizontalSizeClass) private var sizeClass
    private var isTablet: Bool { sizeClass == .regular }
    /// iPad : la capsule d'onglets se retire dans une conversation ou un duel, comme la barre de l'iPhone.
    @State private var tabBarVisibility = DinizTabBarVisibility()

    private enum RootTab: Hashable {
        case general, echo, battles, messages, profil

        /// Les onglets, dans l'ordre de la barre (le même sur iPhone et sur iPad).
        static let all: [Self] = [.general, .echo, .battles, .messages, .profil]

        var name: String {
            switch self {
            case .general: DinizTabName.general
            case .echo: DinizTabName.echo
            case .battles: DinizTabName.battles
            case .messages: DinizTabName.messages
            case .profil: DinizTabName.profil
            }
        }
    }

    /// Un appel en cours (les vidéos du fil se taisent) ; toujours faux tant que les appels sont éteints.
    private var isInCall: Bool {
        #if DINIZ_CALLS
        container.voiceCalls?.isInCall == true
        #else
        false
        #endif
    }

    /// Le bouton d'appel des conversations ; `nil` (pas de bouton) tant que les appels sont éteints.
    private var voiceCaller: DinizVoiceCaller? {
        #if DINIZ_CALLS
        container.voiceCalls.map { calls in DinizVoiceCaller { calls.call($0) } }
        #else
        nil
        #endif
    }

    /// Mon identifiant : ma propre Genèse ne se suit pas et ne reçoit pas mon aura.
    private var myHandle: String {
        if case .signedIn(let account) = container.session.status { return account.handle }
        return ""
    }

    var body: some View {
        // Barre d'onglets : des icônes seules, en trait (jamais pleines), sans texte dessous (les noms restent lus par
        // les lecteurs d'écran).
        // Toucher l'onglet où l'on est déjà : il revient à son début (une seule geste pour « j'ai oublié ce que je
        // faisais »).
        Group {
            if isTablet { tabletLayout } else { phoneTabs }
        }
        // De droite à gauche, la barre d'onglets garde son ordre (l'identité de DINIZ) ; chaque onglet suit la langue.
        .dinizFixedLayout()
        // La publication qui part : une barre discrète en haut, d'un onglet à l'autre.
        .overlay(alignment: .top) { PublicationBanner().padding(.top, 4) }
        // Partout : glisser vers le bas referme le clavier.
        .scrollDismissesKeyboard(.interactively)
        .tint(DinizPalette.textPrimary)
        // Une page visitée par-dessus, ou un appel en cours : les vidéos du fil se taisent.
        .environment(\.dinizVideosSuspended, !visits.isEmpty || isInCall)
        // Changer d'onglet referme les pages visitées.
        .onChange(of: tab) { visits.removeAll() }
        // Un quart d'heure dehors : les pages visitées se referment ; le lendemain, on repart du Général.
        .onDinizResume(atLeast: .reading) { visits.removeAll() }
        .onDinizResume(atLeast: .fresh) { tab = .general }
        // Un seul chemin pour visiter un compte, d'où qu'on vienne.
        .environment(\.dinizOpenProfile, DinizProfileOpener { handle, face in open(handle, face) })
        // La Genèse : la rangée de Messages, « voir la naissance » sous une œuvre, le panneau de mes œuvres.
        .environment(\.dinizGenesis, container.genesisCenter)
        .environment(\.dinizMyHandle, myHandle)
        // Le « ••• » d'une story des autres : signaler ou bloquer son auteur, comme depuis son profil.
        .environment(\.dinizAccountSafety, DinizAccountSafety(block: { [block = container.blockCreator] handle in
            (try? await block(handle: handle)) != nil
        }) { handle, name in
            AccountReportSheet(handle: handle, name: name, reporter: container.reporter)
        })
        // Les directs : la rangée de Messages, les photos de profil, « Un direct » dans le « + » du profil.
        .environment(\.dinizStreams, container.streamCenter)
        .environment(\.dinizLive, container.liveScreens)
        // Les Paramètres (Qui voit quoi → Messages) ouvrent les réglages de la messagerie.
        .environment(\.dinizMessagesSettings, DinizMessagesSettings { ChatSettingsScreen(center: container.messagesCenter) })
        // Appeler quelqu'un depuis sa conversation (iOS 26 et après) ; sans appels, pas de bouton.
        .environment(\.dinizVoiceCaller, voiceCaller)
        // Une notification de message touchée : l'onglet Messages, qui s'ouvre sur sa conversation.
        .onChange(of: container.messagesCenter.requestedConversation, initial: true) { _, requested in
            guard requested != nil else { return }
            visits.removeAll()
            tab = .messages
        }
        // Une notification de l'activité touchée (même au lancement de l'app par elle) : ce qu'elle désigne.
        .onChange(of: container.pushRouter.requested, initial: true) { _, route in
            guard let route else { return }
            container.pushRouter.requested = nil
            open(route)
        }
        // « Partager » une œuvre : elle part dans la messagerie.
        .environment(\.dinizWorkShare, DinizWorkShare { work, done in ShareWorkSheet(center: container.messagesCenter, work: work, onDone: done) })
    }

    /// La pastille de l'onglet Messages sur iPhone : les non-lus en chiffre ; sans non-lu, un point s'il y a une demande.
    private var messagesBadge: Text? {
        let summary = container.messagesCenter.summary
        if summary.unread > 0 { return Text(verbatim: summary.unread > 99 ? "99+" : "\(summary.unread)") }
        return summary.requests > 0 ? Text(verbatim: " ") : nil
    }

    /// Toucher un onglet ; toucher celui où l'on est déjà le ramène à son début.
    private var selection: Binding<RootTab> {
        Binding(get: { tab }, set: { touched in
            if touched == tab {
                visits.removeAll()
                container.resumeClock.reselect(touched.name)
            } else {
                tab = touched
            }
        })
    }

    /// iPhone : la barre d'onglets du bas.
    private var phoneTabs: some View {
        TabView(selection: selection) {
            FeedScreen(viewModel: container.feedViewModel) { open($0, .publicFace) }
                .overlay { visitPage(on: .general) }
                .tabItem { Image(systemName: "house").environment(\.symbolVariants, .none).accessibilityLabel("Général") }
                .tag(RootTab.general)
            EchoScreen(viewModel: container.echoViewModel)
                .overlay { visitPage(on: .echo) }
                .tabItem { Image(uiImage: InfiniteIcon.tabImage()).accessibilityLabel("Infinite") }
                .tag(RootTab.echo)
            BattlesScreen(viewModel: container.battlesViewModel)
                .overlay { visitPage(on: .battles) }
                .tabItem {
                    Image(uiImage: AuraSparkle.tabBubble()).renderingMode(.original)
                        .accessibilityLabel("Battles")
                }
                .tag(RootTab.battles)
            MessagesScreen(center: container.messagesCenter, onOpenProfile: { open($0, .publicFace) }, opensRequestedConversations: true)
                .overlay { visitPage(on: .messages) }
                .tabItem { Image(systemName: "bubble.left").environment(\.symbolVariants, .none).accessibilityLabel("Messages") }
                // Ce qui attend dans la messagerie : le nombre de non-lus ; sinon, un point pour une demande.
                .badge(messagesBadge)
                .tag(RootTab.messages)
            ProfileScreen(viewModel: container.profileViewModel, reporter: container.reporter, onOpenBattle: { open(.battle($0)) })
                .overlay { visitPage(on: .profil) }
                .tabItem { Image(systemName: "person").environment(\.symbolVariants, .none).accessibilityLabel("Profil") }
                .tag(RootTab.profil)
        }
    }

    // MARK: - iPad

    /// iPad : l'onglet affiché sur toute la largeur, la barre d'onglets en capsule flottante en bas ; sur un écran
    /// assez large, le compte visité s'ouvre en colonne à droite, à côté de ce qu'on regardait (un talent, une œuvre du
    /// fil), au lieu de le couvrir.
    private var tabletLayout: some View {
        GeometryReader { window in
            let sideBySide = window.size.width >= DinizTablet.sideBySideMinWidth
            HStack(spacing: 0) {
                tabletTabs(overlaysVisits: !sideBySide)
                    .frame(maxWidth: .infinity)
                if sideBySide, let visit = visits.last {
                    HStack(spacing: 0) {
                        hairline
                        CreatorProfileScreen(viewModel: visit, onBack: back)
                            .frame(width: DinizTablet.sideWidth + 40)
                            // Les vidéos de l'onglet à côté se taisent ; celles du compte visité jouent.
                            .environment(\.dinizVideosSuspended, false)
                    }
                    .id(visit.handle)
                    .transition(.move(edge: .trailing))
                }
            }
            .overlay(alignment: .bottom) {
                if !tabBarVisibility.isHidden {
                    TabletTabBar(items: tabBarItems, selection: tab.name) { name in
                        if let touched = RootTab.all.first(where: { $0.name == name }) { selection.wrappedValue = touched }
                    }
                    .padding(.bottom, TabletTabBar.bottomGap)
                    .transition(.move(edge: .bottom).combined(with: .opacity))
                }
            }
            .animation(.snappy(duration: 0.25), value: tabBarVisibility.isHidden)
        }
        .environment(\.dinizTabBarVisibility, tabBarVisibility)
        .background(DinizPalette.background.ignoresSafeArea())
    }

    /// Un trait fin entre deux colonnes.
    private var hairline: some View {
        Rectangle().fill(DinizPalette.border).frame(width: 0.5).ignoresSafeArea()
    }

    private var tabBarItems: [TabletTabBar.Item] {
        let summary = container.messagesCenter.summary
        return [
            .init(id: RootTab.general.name, label: String(localized: "Général"), image: Image(systemName: "house")),
            .init(id: RootTab.echo.name, label: String(localized: "Infinite"), image: Image(uiImage: InfiniteIcon.tabImage())),
            .init(id: RootTab.battles.name, label: String(localized: "Battles"), image: Image(uiImage: AuraSparkle.tabBubble()).renderingMode(.original)),
            .init(
                id: RootTab.messages.name, label: String(localized: "Messages"), image: Image(systemName: "bubble.left"),
                hasNews: summary.unread + summary.requests > 0
            ),
            .init(id: RootTab.profil.name, label: String(localized: "Profil"), image: Image(systemName: "person")),
        ]
    }

    /// Les écrans des onglets sur iPad : les mêmes que sur iPhone, la barre du bas cachée (la capsule la remplace) ; la
    /// messagerie s'y ouvre en deux colonnes. Le fil et l'Infinite posent leurs œuvres sur une scène
    /// au format portrait ; les pages de lecture se centrent dans une colonne.
    private func tabletTabs(overlaysVisits: Bool) -> some View {
        TabView(selection: selection) {
            FeedScreen(viewModel: container.feedViewModel) { open($0, .publicFace) }
                .modifier(TabletTab(overlay: overlaysVisits ? visitPage(on: .general) : nil))
                .tag(RootTab.general)
            EchoScreen(viewModel: container.echoViewModel)
                .modifier(TabletTab(overlay: overlaysVisits ? visitPage(on: .echo) : nil))
                .tag(RootTab.echo)
            BattlesScreen(viewModel: container.battlesViewModel)
                .modifier(TabletTab(overlay: overlaysVisits ? visitPage(on: .battles) : nil))
                .tag(RootTab.battles)
            MessagesScreen(center: container.messagesCenter, onOpenProfile: { open($0, .publicFace) }, opensRequestedConversations: true)
                .modifier(TabletTab(overlay: overlaysVisits ? visitPage(on: .messages) : nil))
                .tag(RootTab.messages)
            ProfileScreen(viewModel: container.profileViewModel, reporter: container.reporter, onOpenBattle: { open(.battle($0)) })
                .modifier(TabletTab(overlay: overlaysVisits ? visitPage(on: .profil) : nil))
                .tag(RootTab.profil)
        }
    }

    /// Son propre nom ouvre l'onglet Profil ; un autre ouvre sa page (Public ou Infinite).
    private func open(_ handle: String, _ face: ProfileFace) {
        let clean = handle.lowercased().trimmingCharacters(in: CharacterSet(charactersIn: "@ "))
        if clean == container.profileViewModel.state.account?.handle {
            visits.removeAll()
            tab = .profil
        } else if visits.last?.handle != clean {
            let profile = container.makeCreatorProfile(clean, face)
            withAnimation(.snappy(duration: 0.3)) { visits.append(profile) }
        }
    }

    /// Une notification touchée : le duel dans Battles, les demandes d'abonnement ou l'activité dans le Profil, un
    /// compte sur l'onglet affiché.
    private func open(_ route: PushRoute) {
        visits.removeAll()
        switch route {
        case .battle(let battleID):
            container.battlesViewModel.send(.open(battleID: battleID))
            tab = .battles
        case .followRequests:
            tab = .profil
            container.profileViewModel.send(.load)
            container.profileViewModel.send(.openRequests)
        case .profile(let handle):
            open(handle, .publicFace)
        case .activity:
            tab = .profil
            container.profileViewModel.send(.openActivity)
        }
    }

    private func back() {
        withAnimation(.snappy(duration: 0.3)) {
            _ = visits.popLast()
            backDrag = 0
        }
    }

    /// La page du dernier compte visité, posée sur l'onglet affiché : elle arrive de la droite et se referme d'un glissé
    /// depuis le bord gauche, dans toutes les langues (de droite à gauche, rien ne bouge).
    private func visitPage(on owner: RootTab) -> some View {
        ZStack {
            if tab == owner, let visit = visits.last {
                GeometryReader { proxy in
                    let width = proxy.size.width
                    CreatorProfileScreen(viewModel: visit, onBack: back)
                        // Une bande le long du bord prend le glissé pour elle seule : le doigt qui y part ne touche pas
                        // aussi ce qu'il y a dessous sur la page (une œuvre, un nom), qui s'ouvrait en même temps.
                        .overlay(alignment: .leading) {
                            Color.clear
                                .frame(width: Self.backEdge)
                                .contentShape(Rectangle())
                                .gesture(
                                    DragGesture(minimumDistance: 4, coordinateSpace: .global)
                                        .onChanged { drag in
                                            backDrag = max(0, drag.translation.width)
                                        }
                                        .onEnded { drag in
                                            let moved = drag.translation.width
                                            let thrown = drag.predictedEndTranslation.width
                                            if moved > width / 3 || thrown > width / 2 {
                                                back()
                                            } else {
                                                withAnimation(.snappy(duration: 0.25)) { backDrag = 0 }
                                            }
                                        }
                                )
                                .accessibilityHidden(true)
                                // Le haut reste libre : le bouton Retour de la page y est, il doit réagir partout.
                                .padding(.top, Self.backEdgeTop)
                        }
                        .offset(x: backDrag)
                }
                .id(visit.handle)
                .transition(.move(edge: .trailing))
                // Les vidéos de l'onglet dessous se taisent ; celles de la page visitée jouent.
                .environment(\.dinizVideosSuspended, false)
            }
        }
        .dinizFixedLayout()
    }

    /// La largeur de la bande du bord d'où part le geste de retour : le gauche en français, le droit en arabe.
    private static let backEdge: CGFloat = 28
    /// Le haut de la page, sous la barre d'état, laissé à la page (son bouton Retour).
    private static let backEdgeTop: CGFloat = 120
}

/// Un onglet de l'iPad : la barre du système cachée (la capsule de l'iPad la remplace), sa place gardée en bas, et, sur
/// un écran étroit, le compte visité posé par-dessus comme sur iPhone.
private struct TabletTab<Overlay: View>: ViewModifier {
    let overlay: Overlay?
    @Environment(\.dinizTabBarVisibility) private var tabBar

    func body(content: Content) -> some View {
        content
            // Sans un geste UIKit au-dessus d'eux, les
            // gestes SwiftUI des pages d'œuvres (le bouton Aura : toucher, appui long et glissé) ne recevaient plus le
            // doigt dans les onglets de l'iPad (constaté sous iPadOS 27). Le même geste, éteint, leur rend la main.
            .gesture(DinizScreenEdgePan(edge: .left, isEnabled: false, changed: { _ in }, ended: { _, _ in }))
            .overlay { overlay }
            .toolbar(.hidden, for: .tabBar)
            // La place de la capsule d'onglets, en bas : les pages s'arrêtent au-dessus ; les œuvres (qui ignorent la
            // marge du bas) passent dessous, et leur texte remonte au-dessus, comme sur iPhone.
            .safeAreaInset(edge: .bottom, spacing: 0) {
                Color.clear
                    .frame(height: tabBar?.isHidden == true ? 0 : TabletTabBar.height + TabletTabBar.bottomGap)
                    .allowsHitTesting(false)
            }
    }
}

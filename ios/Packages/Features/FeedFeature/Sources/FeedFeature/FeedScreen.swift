import SwiftUI
import DinizDomain
import DinizUIKit

public struct FeedScreen: View {
    @State private var viewModel: FeedViewModel
    private let onOpenCreator: (String) -> Void
    @AppStorage(DinizPreferences.autoScrollKey) private var autoScroll = false
    @AppStorage(DinizPreferences.autoScrollPhotoKey) private var photoSeconds = 8
    /// Le défilement automatique mis en pause d'un toucher, jusqu'à l'œuvre suivante.
    @State private var autoPaused = false
    /// La vidéo dont la fin a déjà fait passer à la suivante (une vidéo qui reboucle ne compte qu'une fois).
    @State private var advancedFrom: String?
    @Environment(\.dinizVideosSuspended) private var suspended

    /// - Parameter onOpenCreator: ouvre le profil public d'un créateur (assemblé par l'app).
    public init(viewModel: FeedViewModel, onOpenCreator: @escaping (String) -> Void = { _ in }) {
        _viewModel = State(initialValue: viewModel)
        self.onOpenCreator = onOpenCreator
    }

    public var body: some View {
        ZStack(alignment: .top) {
            content
            VStack(spacing: DinizSpacing.sm) {
                modeSelector
                    .frame(maxWidth: .infinity)
                AuraUndoBanner(session: viewModel.gifts)
            }
        }
        .background(Color.black)
        .onAppear {
            viewModel.send(.load)
            viewModel.send(.show(workID: viewModel.state.currentWorkID))
        }
        // Défilement automatique : une photo (ou un texte) reste le temps choisi ; une vidéo, jusqu'au bout (voir
        // onProgress). Rien ne bouge quand le fil est caché (messagerie, profil visité) ou mis en pause d'un toucher.
        .task(id: AutoScrollKey(work: viewModel.state.currentWorkID, on: autoScroll, paused: autoPaused || suspended)) {
            guard autoScroll, !autoPaused, !suspended, let work = currentWork, work.media.kind != .video else { return }
            try? await Task.sleep(for: .seconds(Double(photoSeconds) * Double(min(work.gallery.count, 3))))
            if !Task.isCancelled { advance(from: work.id) }
        }
        .onChange(of: viewModel.state.currentWorkID) { autoPaused = false }
        // Mon don sur l'œuvre affichée (les cinq crans du bouton Aura).
        .task(id: viewModel.state.currentWorkID) {
            if let id = viewModel.state.currentWorkID { await viewModel.gifts.refresh(workID: id) }
        }
        .onDisappear { viewModel.send(.leave) }
        // Œuvre modifiée ou supprimée depuis sa fiche : le fil se recharge.
        .onReceive(NotificationCenter.default.publisher(for: .dinizWorkChanged)) { note in
            viewModel.send(.load)
            if let id = note.object as? String { Task { await viewModel.gifts.refresh(workID: id) } }
        }
    }

    /// L'avion en papier : la messagerie, à gauche du fil, et ses conversations non lues. Blanc ombré sur une œuvre,
    /// de la couleur du texte sur un fil vide (fond clair ou sombre selon le thème).
    @ViewBuilder
    private var content: some View {
        if viewModel.state.works.isEmpty {
            Group {
                switch viewModel.state.loadState {
                case .failed: DinizLoadFailure(String(localized: "Impossible de charger le fil")) { viewModel.send(.load) }
                case .loaded: DinizEmptyState(systemImage: emptySymbol, message: emptyMessage)
                default: ProgressView().tint(DinizPalette.textSecondary).frame(maxWidth: .infinity, maxHeight: .infinity)
                }
            }
            .background(DinizPalette.background)
        } else {
            // Les œuvres passent sous la barre d'onglets, comme sous la barre d'état ; la hauteur de la barre
            // (zone sûre du bas) remonte le texte, la barre de lecture et les points du carrousel au-dessus.
            GeometryReader { screen in
                ScrollView(.vertical, showsIndicators: false) {
                    LazyVStack(spacing: 0) {
                        ForEach(viewModel.state.works) { work in
                            WorkPage(
                                work: work,
                                isActive: viewModel.state.currentWorkID == work.id,
                                mine: viewModel.gifts.given(on: work.id),
                                why: work.feedWhy ?? Self.defaultWhy(viewModel.state.mode),
                                onProgress: { ratio in
                                    viewModel.send(.progress(workID: work.id, ratio: ratio))
                                    // Une vidéo arrivée au bout : la suivante, une seule fois.
                                    if autoScroll, !autoPaused, !suspended, ratio >= 0.985, advancedFrom != work.id,
                                       work.id == viewModel.state.currentWorkID {
                                        advancedFrom = work.id
                                        advance(from: work.id)
                                    }
                                },
                                onGive: { viewModel.gifts.stage(work: work, points: $0, watchedRatio: viewModel.state.watched[work.id] ?? 0) },
                                onFull: { viewModel.gifts.remindFull($0) },
                                onCreator: work.creatorHandle.isEmpty ? nil : { onOpenCreator(work.creatorHandle) },
                                follow: followAction(for: work)
                            )
                            .containerRelativeFrame([.horizontal, .vertical])
                            .id(work.id)
                        }
                    }
                    .scrollTargetLayout()
                }
                .scrollTargetBehavior(.paging)
                .scrollPosition(id: Binding(
                    get: { viewModel.state.currentWorkID },
                    set: { viewModel.send(.show(workID: $0)) }
                ))
                .ignoresSafeArea(edges: [.top, .bottom])
                .refreshable { viewModel.send(.load) }
                // Défilement automatique : toucher l'écran met en pause (jusqu'à l'œuvre suivante).
                .simultaneousGesture(TapGesture().onEnded { if autoScroll { autoPaused.toggle() } })
                // Le lendemain, ou Général touché à nouveau : en haut du fil, rechargé.
                .onDinizResume(atLeast: .fresh) { viewModel.send(.backToTop) }
                .onDinizReselect(DinizTabName.general) { viewModel.send(.backToTop) }
                .environment(\.dinizPageBarInset, screen.safeAreaInsets.bottom)
            }
            // iPad : les œuvres sur une scène au format portrait, centrée sur le noir (rien ne change sur iPhone).
            .dinizTabletStage()
        }
    }

    private var currentWork: Work? {
        viewModel.state.works.first { $0.id == viewModel.state.currentWorkID }
    }

    /// L'œuvre suivante du fil, si l'on est toujours sur celle-ci.
    private func advance(from workID: String) {
        let works = viewModel.state.works
        guard workID == viewModel.state.currentWorkID, let index = works.firstIndex(where: { $0.id == workID }),
              index + 1 < works.count else { return }
        withAnimation(.easeInOut(duration: 0.45)) { viewModel.send(.show(workID: works[index + 1].id)) }
    }

    /// Bouton « Suivre » sur une œuvre du fil, sauf sur les miennes et les participations anonymes.
    private func followAction(for work: Work) -> FollowAction? {
        guard !work.creatorHandle.isEmpty, work.creatorHandle != viewModel.state.myHandle else { return nil }
        return FollowAction(isFollowing: work.isFollowing, isRequested: work.isRequested) { viewModel.send(.toggleFollow(workID: work.id)) }
    }

    private var onMedia: Bool { !viewModel.state.works.isEmpty }

    /// Un fil vide : ce qui manque, dit simplement.
    private var emptyMessage: String {
        switch viewModel.state.mode {
        case .pourToi: String(localized: "Rien de nouveau à te proposer pour l'instant")
        case .abonnements: String(localized: "Les œuvres des artistes que tu suis arriveront ici")
        case .recent: String(localized: "Aucune œuvre publiée pour l'instant")
        }
    }

    private var emptySymbol: String {
        switch viewModel.state.mode {
        case .pourToi: "sparkle"
        case .abonnements: "person.2"
        case .recent: "play.rectangle"
        }
    }

    /// Le « Pourquoi » quand le serveur n'en a pas donné (il en donne un pour chaque œuvre des fils).
    private static func defaultWhy(_ mode: FeedMode) -> String {
        switch mode {
        case .pourToi: String(localized: "Fil Pour toi : les œuvres auxquelles tu donnerais de l'aura, en + comme en −.")
        case .abonnements: String(localized: "Fil Abonnements : les artistes que tu suis.")
        case .recent: String(localized: "Fil Récent : les plus récentes d'abord, le même ordre pour tout le monde.")
        }
    }

    private var modeSelector: some View {
        DinizModeTabs(selected: viewModel.state.mode, onMedia: onMedia) { viewModel.send(.selectMode($0)) }
    }
}

/// Ce qui relance l'attente du défilement automatique : l'œuvre, le réglage, la pause.
private struct AutoScrollKey: Equatable {
    let work: String?
    let on: Bool
    let paused: Bool
}

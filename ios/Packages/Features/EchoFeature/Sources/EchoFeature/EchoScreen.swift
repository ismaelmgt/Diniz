import SwiftUI
import DinizDomain
import DinizUIKit

/// Infinite : des œuvres qui se continuent d'un art à l'autre. On entre par la galerie des piles (Pour toi,
/// Abonnements, Récent, comme Général) ; une pile ouvre les œuvres de départ du fil choisi en plein écran, qui
/// défilent de bas en haut ; en bas de chacune, son portefeuille (ses suites) ; toucher une suite y entre, toucher le
/// départ y revient ; ‹ ou un glissé vers la droite ramènent à la galerie.
public struct EchoScreen: View {
    @State private var viewModel: EchoViewModel
    @Environment(\.horizontalSizeClass) private var sizeClass

    public init(viewModel: EchoViewModel) {
        _viewModel = State(initialValue: viewModel)
    }

    public var body: some View {
        ZStack {
            gallery
            if viewModel.state.isOpen {
                pager
                    // Comme une œuvre ouverte depuis un profil : un glissé vers la droite ramène à la galerie, qui
                    // réapparaît derrière. Dans un fil, le bord gauche remonte d'abord à l'œuvre d'avant.
                    .shrinkToClose(canStart: { point in
                        guard let id = viewModel.state.currentID, let chain = viewModel.chains[id] else { return true }
                        return chain.closes(fromX: point.x)
                    }) { viewModel.send(.close) }
                    .transition(.opacity.combined(with: .scale(scale: 0.96)))
            }
        }
        .animation(.snappy(duration: 0.3), value: viewModel.state.isOpen)
        .onAppear { viewModel.send(.load) }
        // Une réponse vient d'être publiée (ici ou depuis la page d'une œuvre) : l'écho se recharge.
        .onReceive(NotificationCenter.default.publisher(for: .dinizEchoChanged)) { _ in viewModel.send(.load) }
    }

    // MARK: - La galerie

    /// En tête, les trois fils de Général ; dessous, les piles du fil choisi, trois par ligne.
    private var gallery: some View {
        VStack(spacing: 0) {
            DinizModeTabs(selected: viewModel.state.mode) { mode in
                withAnimation(.snappy(duration: 0.25)) { viewModel.send(.selectMode(mode)) }
            }
            piles
        }
        .background(DinizPalette.background)
    }

    @ViewBuilder
    private var piles: some View {
        if viewModel.state.visible.isEmpty {
            Group {
                switch viewModel.state.loadState {
                case .failed where viewModel.state.gallery.isEmpty:
                    DinizLoadFailure(String(localized: "Impossible de charger Infinite")) { viewModel.send(.load) }
                case .loaded, .failed:
                    DinizEmptyState(systemImage: "infinity", message: emptyMessage)
                default:
                    ProgressView().tint(DinizPalette.textSecondary)
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        } else {
            ScrollView {
                // Les piles d'une ligne se calent en haut, quelle que soit la longueur de leur légende.
                LazyVGrid(
                    // iPad : autant de piles par ligne que la largeur en accueille ; iPhone : trois.
                    columns: sizeClass == .regular
                        ? [GridItem(.adaptive(minimum: 190), spacing: DinizSpacing.xl, alignment: .top)]
                        : Array(repeating: GridItem(.flexible(), spacing: DinizSpacing.md, alignment: .top), count: 3),
                    alignment: .leading,
                    spacing: DinizSpacing.xl
                ) {
                    ForEach(viewModel.state.visible) { item in
                        Button { viewModel.send(.open(workID: item.id)) } label: { EchoFanPileView(item: item) }
                            .buttonStyle(.plain)
                    }
                }
                .padding(.horizontal, DinizSpacing.lg)
                .padding(.top, DinizSpacing.md)
                .padding(.bottom, DinizSpacing.xl)
            }
            .refreshable { viewModel.send(.load) }
        }
    }

    private var emptyMessage: String {
        viewModel.state.mode == .abonnements
            ? String(localized: "Les artistes que tu suis n'ont pas encore de fil.")
            : String(localized: "Aucun fil pour l'instant. Ouvre une de tes œuvres depuis ton profil et touche Continuer : ton fil arrivera ici.")
    }

    // MARK: - Les mères en plein écran

    private var pager: some View {
        ZStack(alignment: .topLeading) {
            Color.black.ignoresSafeArea()
            // Comme le fil : les œuvres passent sous la barre d'onglets ; sa hauteur remonte le portefeuille.
            GeometryReader { screen in
                ScrollViewReader { proxy in
                ScrollView(.vertical, showsIndicators: false) {
                    LazyVStack(spacing: 0) {
                        ForEach(viewModel.state.visibleMothers) { mother in
                            if let chain = viewModel.chains[mother.id] {
                                EchoChainView(
                                    model: chain,
                                    isActive: viewModel.state.currentID == mother.id,
                                    barInset: screen.safeAreaInsets.bottom,
                                    topInset: screen.safeAreaInsets.top,
                                    onChainEnd: { nextThread(after: mother.id) }
                                )
                                .containerRelativeFrame([.horizontal, .vertical])
                                .id(mother.id)
                            }
                        }
                    }
                    .scrollTargetLayout()
                }
                .scrollTargetBehavior(.paging)
                .scrollPosition(id: Binding(
                    get: { viewModel.state.currentID },
                    set: { viewModel.send(.show(workID: $0)) }
                ))
                .ignoresSafeArea(edges: [.top, .bottom])
                // Le plein écran s'ouvre sur la pile touchée : la position du défilement n'est pas toujours appliquée
                // à son apparition (il montrerait la première), on l'y amène donc explicitement.
                .onAppear {
                    guard let opened = viewModel.state.openedID else { return }
                    proxy.scrollTo(opened, anchor: .top)
                    viewModel.send(.show(workID: opened))
                }
                }
            }
            VStack(alignment: .leading, spacing: DinizSpacing.sm) {
                Button { viewModel.send(.close) } label: {
                    Image(systemName: "chevron.left")
                        .font(.system(size: 20, weight: .semibold))
                        .foregroundStyle(.white)
                        .shadow(color: .black.opacity(0.5), radius: 4)
                        .frame(width: 44, height: 44)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Revenir à la galerie")
                .padding(.leading, DinizSpacing.sm)
                AuraUndoBanner(session: viewModel.center.gifts)
                    .frame(maxWidth: .infinity)
            }
        }
        // iPad : les œuvres sur une scène au format portrait, centrée sur le noir (rien ne change sur iPhone).
        .dinizTabletStage()
    }
}

extension EchoScreen {
    /// Défilement automatique : le fil suivant, dans l'ordre de l'onglet.
    func nextThread(after id: String) {
        let mothers = viewModel.state.visibleMothers
        guard let index = mothers.firstIndex(where: { $0.id == id }), index + 1 < mothers.count else { return }
        withAnimation(.easeInOut(duration: 0.45)) { viewModel.send(.show(workID: mothers[index + 1].id)) }
    }
}

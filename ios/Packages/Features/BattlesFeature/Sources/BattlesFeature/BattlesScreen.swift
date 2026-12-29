import SwiftUI
import DinizDomain
import DinizUIKit

/// Onglet Battles : l'arène. DINIZ monte les duels entre des œuvres ouvertes aux battles, le public les juge avec son
/// aura. Un duel ouvert depuis une notification (ou une battle d'avant) s'ouvre par-dessus.
public struct BattlesScreen: View {
    @State private var viewModel: BattlesViewModel

    public init(viewModel: BattlesViewModel) {
        _viewModel = State(initialValue: viewModel)
    }

    /// La page posée sur l'onglet : le duel (ou la battle) ouvert.
    private enum Route: Hashable {
        case battle
    }

    public var body: some View {
        NavigationStack(path: path) {
            ArenaView(viewModel: viewModel)
                .toolbar(.hidden, for: .navigationBar)
                // Un quart d'heure dehors, ou l'onglet touché à nouveau : on revient à l'accueil des Battles.
                .onDinizResume(atLeast: .reading) { path.wrappedValue = [] }
                .onDinizReselect(DinizTabName.battles) { path.wrappedValue = [] }
                .navigationDestination(for: Route.self) { route in
                    switch route {
                    case .battle:
                        if viewModel.state.detail?.isDuel == true {
                            DuelScreen(viewModel: viewModel)
                        } else {
                            BattleDetailScreen(viewModel: viewModel)
                        }
                    }
                }
        }
        // Mon œuvre entre en battle : je la laisse, ou je la retire avant le vote.
        .sheet(isPresented: Binding(
            get: { viewModel.state.announced != nil },
            set: { if !$0 { viewModel.send(.keepAnnounced) } }
        )) {
            Group {
                if let battle = viewModel.state.announced { ArenaAnnouncedSheet(viewModel: viewModel, battle: battle) }
            }
            .dinizLayer(.transient)
        }
        // Se désister d'un duel d'avant l'arène : une confirmation d'abord.
        .sheet(isPresented: Binding(
            get: { viewModel.state.pending == .withdraw },
            set: { if !$0 { viewModel.send(.cancelPending) } }
        )) {
            Group {
                if let pending = viewModel.state.pending {
                    DuelConfirmPanel(viewModel: viewModel, pending: pending).dinizFittedSheet()
                }
            }
            .dinizLayer(.transient)
        }

    }

    /// Le chemin suit l'état : un duel ouvert (ou qui s'ouvre).
    private var path: Binding<[Route]> {
        Binding(
            get: { viewModel.state.detailLoadState != .idle ? [.battle] : [] },
            set: { routes in
                if !routes.contains(.battle), viewModel.state.detailLoadState != .idle { viewModel.send(.closeDetail) }
            }
        )
    }
}

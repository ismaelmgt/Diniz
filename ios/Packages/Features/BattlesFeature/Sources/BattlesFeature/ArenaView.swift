import SwiftUI
import DinizDomain
import DinizUIKit

/// L'arène, en flash : les duels que DINIZ a montés, en plein écran, sans fin. On touche une œuvre pour la voir en grand
/// et lui donner son aura ; l'écran se partage selon la tendance du public, puis le duel suivant monte tout seul (un glissé
/// le fait venir plus tôt). En haut : le salon et le compteur ⚡ ; tous les dix duels, un petit bilan passe.
struct ArenaView: View {
    let viewModel: BattlesViewModel
    @State private var current: String?
    /// Une œuvre est ouverte en grand : rien ne se pose par-dessus.
    @State private var isExpanded = false

    private var state: BattlesState { viewModel.state }

    /// Les marges de l'écran (barre d'état, caméra de l'iPhone Duo fermé), mesurées avant que l'arène ne pose ses duels
    /// bord à bord.
    @State private var insets = EdgeInsets()
    /// L'arène à l'écran : la fenêtre passe en sombre (barre d'état claire sur le noir). Hors de l'écran (un autre
    /// onglet), elle rend la main au thème choisi : l'onglet reste chargé, son sombre débordait sur toute l'app.
    @State private var isOnScreen = false

    init(viewModel: BattlesViewModel) {
        self.viewModel = viewModel
        // L'arène recréée (un iPhone Duo qu'on déplie, une fenêtre d'iPad qu'on élargit) : elle rouvre sur le même duel.
        _current = State(initialValue: viewModel.arenaPlace)
    }

    var body: some View {
        ZStack(alignment: .top) {
            Color.black.ignoresSafeArea()
            if state.arena.isEmpty {
                empty
            } else {
                pager
            }
            if !isExpanded {
                ArenaHeader(viewModel: viewModel)
                    .transition(.opacity)
            }
        }
        .environment(\.colorScheme, .dark)
        .preferredColorScheme(isOnScreen ? .dark : nil)
        .onAppear { isOnScreen = true }
        .onDisappear { isOnScreen = false }
        .onGeometryChange(for: EdgeInsets.self) { $0.safeAreaInsets } action: { insets = $0 }
        // Une œuvre ouverte en grand prend tout l'écran : la barre d'onglets laisse la place.
        .dinizHidesTabBar(isExpanded)
        .onAppear { viewModel.send(.loadArena) }
        // Dès l'arrivée aussi : recréée sur des duels déjà chargés, l'arène n'en voyait changer aucun, et restait figée.
        .onChange(of: state.arena.map(\.id), initial: true) { _, ids in
            if current == nil || !ids.contains(current ?? "") { current = ids.first }
        }
        .onChange(of: current) { _, id in viewModel.arenaPlace = id }
        // Toujours un duel à l'écran : à deux duels de la fin, l'arène se recharge.
        .onChange(of: current) { _, id in
            guard let id, let index = state.arena.firstIndex(where: { $0.id == id }), index >= state.arena.count - 2 else { return }
            viewModel.refillArena()
        }
        // Au bout de l'arène : DINIZ prépare d'autres duels à mon rythme ; on redemande chaque minute tant que j'y suis.
        .task(id: atEnd) {
            guard atEnd else { return }
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(60))
                guard !Task.isCancelled else { return }
                viewModel.refillArena()
            }
        }
        .task(id: current) { await viewModel.prepareVotes(from: current) }
        // Le flash : le duel que je viens de juger montre sa tendance un instant, puis le suivant monte.
        .task(id: flashKey) { await advanceAfterTendency() }
    }

    /// Le dernier duel de l'arène est à l'écran.
    private var atEnd: Bool {
        guard let current, let last = state.arena.last else { return false }
        return last.id == current
    }

    /// Ce qui relance le passage au suivant : le duel à l'écran, sa tendance quand elle arrive, mes votes encore en route, et
    /// le retour aux deux œuvres (on vote depuis l'œuvre ouverte en grand ; le flash attend qu'on revienne voir l'écran se
    /// partager).
    private var flashKey: String {
        guard let battle = state.arena.first(where: { $0.id == current }) else { return "" }
        return battle.id + battle.entries.map { "\($0.livePercent)" }.joined(separator: ",")
            + "|\(isExpanded)|\(viewModel.isWaitingForVotes(in: battle))"
    }

    private func advanceAfterTendency() async {
        guard !isExpanded, let battle = state.arena.first(where: { $0.id == current }), viewModel.judgedInFlash(battle),
              !viewModel.isWaitingForVotes(in: battle), battle.entries.contains(where: { $0.livePercent > 0 }) else { return }
        try? await Task.sleep(for: .seconds(2.2))
        guard !Task.isCancelled, !isExpanded, current == battle.id,
              let index = state.arena.firstIndex(where: { $0.id == battle.id }) else { return }
        // Le suivant que je n'ai pas encore jugé ; sinon le suivant tout court.
        let rest = state.arena[(index + 1)...]
        guard let next = rest.first(where: { !viewModel.hasJudged($0) }) ?? rest.first else {
            viewModel.refillArena()
            return
        }
        withAnimation(.easeInOut(duration: 0.45)) { current = next.id }
    }

    /// Un duel par page, glissé vers le haut pour le suivant. Seul le duel à l'écran joue ses œuvres ; les autres
    /// montrent leurs couvertures, le temps du glissé.
    private var pager: some View {
        ScrollView(.vertical) {
            LazyVStack(spacing: 0) {
                ForEach(state.arena) { battle in
                    Group {
                        if battle.id == current {
                            ArenaPage(viewModel: viewModel, battle: battle, isExpanded: $isExpanded, insets: insets)
                        } else {
                            ArenaStill(battle: battle)
                        }
                    }
                    .containerRelativeFrame([.horizontal, .vertical])
                    .id(battle.id)
                }
            }
            .scrollTargetLayout()
        }
        .scrollTargetBehavior(.paging)
        .scrollPosition(id: $current)
        .scrollIndicators(.hidden)
        .scrollDisabled(isExpanded)
        .ignoresSafeArea()
    }

    @ViewBuilder
    private var empty: some View {
        VStack(spacing: DinizSpacing.md) {
            if state.arenaLoadState == .loading {
                ProgressView().tint(.white)
            } else {
                Image(systemName: "square.split.1x2")
                    .font(.system(size: 30, weight: .light))
                    .foregroundStyle(.white.opacity(0.7))
                    .accessibilityHidden(true)
                Text(state.arenaLoadState == .failed
                     ? String(localized: "L'arène ne répond pas. Réessaie dans un instant.")
                     : String(localized: "Aucun duel au vote ici pour l'instant. Diniz en monte de nouveaux chaque heure."))
                    .font(DinizFont.interface(DinizFontSize.bodyLarge))
                    .foregroundStyle(.white.opacity(0.8))
                    .multilineTextAlignment(.center)
                if state.arenaDomain != nil {
                    Button(String(localized: "Voir tous les domaines")) { viewModel.send(.selectArenaDomain(nil)) }
                        .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                        .foregroundStyle(.white)
                        .frame(minHeight: 44)
                        .buttonStyle(.plain)
                }
            }
        }
        .padding(.horizontal, DinizSpacing.xxl)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }
}

/// Un duel de l'arène : les deux œuvres, sans rien par-dessus ; après mon choix, l'écran se partage selon la tendance.
struct ArenaPage: View {
    let viewModel: BattlesViewModel
    let battle: Battle
    @Binding var isExpanded: Bool
    var insets = EdgeInsets()

    /// La tendance, une fois mon aura donnée (le serveur ne la montre qu'à qui a jugé).
    private var split: ArenaSplit? {
        let entries = Array(battle.entries.prefix(2))
        guard entries.count == 2, entries.contains(where: { $0.livePercent > 0 }) else { return nil }
        let total = entries[0].livePercent + entries[1].livePercent
        return ArenaSplit(percentA: total > 0 ? entries[0].livePercent * 100 / total : 50, mine: viewModel.myChoice(in: battle))
    }

    var body: some View {
        DuelVoteView(viewModel: viewModel, battle: battle, showsHeading: false, onExpand: { expanded in
            withAnimation(.easeOut(duration: 0.2)) { isExpanded = expanded }
        }, chromeInsets: insets, tendency: split)
    }
}

/// Un duel qui n'est pas à l'écran : ses deux couvertures, sans lecture.
private struct ArenaStill: View {
    let battle: Battle
    @Environment(\.horizontalSizeClass) private var sizeClass

    var body: some View {
        GeometryReader { proxy in
            // Les mêmes moitiés que le duel à l'écran : côte à côte sur un grand écran en paysage.
            let halves = sizeClass == .regular && proxy.size.width > proxy.size.height
                ? AnyLayout(HStackLayout(spacing: 4)) : AnyLayout(VStackLayout(spacing: 4))
            halves {
                ForEach(battle.entries.prefix(2)) { entry in
                    EntryCover(work: entry.work)
                }
            }
            .dinizFixedLayout()
        }
        .background(Color.black)
        .accessibilityHidden(true)
    }
}

/// En haut de l'arène : son nom, le salon et le compteur ⚡ du flash ; tous les dix duels, le bilan passe dessous.
private struct ArenaHeader: View {
    let viewModel: BattlesViewModel

    private var state: BattlesState { viewModel.state }

    var body: some View {
        VStack(alignment: .leading, spacing: DinizSpacing.sm) {
            HStack(spacing: DinizSpacing.sm) {
                Text("Arène")
                    .font(DinizFont.interface(26, weight: .bold))
                    .dinizTracking(-0.5)
                    .lineLimit(1)
                    .minimumScaleFactor(0.7)
                    .accessibilityAddTraits(.isHeader)
                Spacer(minLength: 0)
                domainMenu
                if state.flash.judged > 0 {
                    Label {
                        Text(verbatim: "\(state.flash.judged)").monospacedDigit().contentTransition(.numericText())
                    } icon: {
                        Image(systemName: "bolt.fill")
                    }
                    .font(DinizFont.interface(DinizFontSize.body, weight: .bold))
                    .padding(.horizontal, DinizSpacing.md)
                    .frame(minHeight: 36)
                    .background(Capsule().fill(.black.opacity(0.45)))
                    .animation(.snappy, value: state.flash.judged)
                    .accessibilityElement(children: .ignore)
                    .accessibilityLabel(String(localized: "\(state.flash.judged) duels jugés"))
                }
            }
            if let withPublic = state.flash.recap {
                Label(
                    String(localized: "\(Flash.recapEvery) duels · \(withPublic) dans le sens du public"),
                    systemImage: "bolt.fill"
                )
                .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                .padding(.horizontal, DinizSpacing.md)
                .frame(minHeight: 36)
                .background(Capsule().fill(LinearGradient(colors: DinizGradient.aubeTexte, startPoint: .leading, endPoint: .trailing)))
                .transition(.move(edge: .top).combined(with: .opacity))
                .task {
                    try? await Task.sleep(for: .seconds(3))
                    withAnimation(.easeOut(duration: 0.3)) { viewModel.send(.recapShown) }
                }
            }
            // Le vote part en revenant aux deux œuvres : s'il échoue, c'est ici qu'il faut le dire.
            AuraUndoBanner(session: viewModel.gifts, onlyMessages: true)
                .frame(maxWidth: .infinity)
                .allowsHitTesting(false)
        }
        .foregroundStyle(.white)
        .padding(.horizontal, DinizSpacing.lg)
        .padding(.top, DinizSpacing.xs)
        .animation(.spring(duration: 0.4), value: state.flash.recap)
    }

    private var domainMenu: some View {
        Menu {
            Button(String(localized: "Tous les domaines")) { viewModel.send(.selectArenaDomain(nil)) }
            ForEach(ArtDomain.allCases, id: \.self) { domain in
                Button(domain.label) { viewModel.send(.selectArenaDomain(domain)) }
            }
        } label: {
            HStack(spacing: 6) {
                Text(state.arenaDomain?.label ?? String(localized: "Tous les domaines"))
                    .lineLimit(1)
                Image(systemName: "chevron.down").font(.system(size: 11, weight: .bold))
            }
            .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
            .padding(.horizontal, DinizSpacing.md)
            .frame(minHeight: 36)
            .background(Capsule().fill(.black.opacity(0.45)))
        }
        .accessibilityLabel("Domaine de l'arène")
    }
}

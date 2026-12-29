import SwiftUI
import DinizDomain
import DinizUIKit

/// Le vote (D3) : les deux œuvres, sans nom, l'une au-dessus de l'autre, rien que les images. Un toucher ouvre une œuvre
/// en grand (sa lecture, sa barre, son aura), un autre revient aux deux. Le public a 5 points d'aura à partager entre
/// les deux œuvres (sans négatif), donnés depuis l'œuvre en grand ; les joueurs regardent, sans voter.
struct DuelVoteView: View {
    let viewModel: BattlesViewModel
    let battle: Battle
    /// L'arène pose son propre bandeau par-dessus : celui du duel s'efface.
    var showsHeading = true
    /// Une œuvre s'ouvre en grand (vrai) ou revient aux deux moitiés (faux) : l'arène cache alors ce qu'elle pose dessus.
    var onExpand: ((Bool) -> Void)?
    /// Les marges de l'écran, quand le vote est posé bord à bord (l'arène) : la bannière s'y tient, sous la barre d'état
    /// et à côté de la caméra de l'iPhone Duo fermé.
    var chromeInsets = EdgeInsets()
    /// L'arène, une fois mon aura donnée : la part de l'écran de chaque œuvre suit la tendance (celle qui mène prend
    /// plus de place), avec son pourcentage dessus. `nil` : deux moitiés égales.
    var tendency: ArenaSplit?

    /// L'œuvre ouverte en grand ; `nil` : les deux moitiés.
    @State private var expanded: String?
    @Environment(\.horizontalSizeClass) private var sizeClass

    private var entries: [BattleEntry] { Array(battle.entries.prefix(2)) }
    private var isPlayer: Bool { battle.myRole == .participant }

    var body: some View {
        ZStack(alignment: .top) {
            GeometryReader { screen in
                let bottom = max(screen.safeAreaInsets.bottom, DinizSpacing.lg)
                GeometryReader { proxy in
                    // iPad en paysage : A et B côte à côte, chacune dans sa moitié portrait.
                    if sizeClass == .regular, proxy.size.width > proxy.size.height {
                        sideBySide(proxy.size)
                    } else {
                        stage(height: proxy.size.height)
                    }
                }
                .ignoresSafeArea()
                .environment(\.dinizPageBottomInset, bottom)
            }
            chrome
        }
        .onAppear(perform: markStillsSeen)
        .onDisappear { if expanded != nil { viewModel.send(.shown(workID: nil)) } }
    }

    /// Les deux moitiés, et par-dessus la page de chaque œuvre : montée dès l'arrivée, en attente tant qu'elle est
    /// cachée, elle reprend là où on l'a laissée (en lecture ou en pause). Ouverte, elle part de sa moitié.
    private func stage(height: CGFloat) -> some View {
        let room = height - 4
        // La part de A : la moitié, ou la tendance (bornée, pour que l'autre œuvre reste toujours visible).
        let shareA = entries.count > 1 ? (tendency?.shownShareA ?? 0.5) : 1
        let heights = entries.count > 1 ? [room * shareA, room * (1 - shareA)] : [height]
        return ZStack(alignment: .top) {
            VStack(spacing: 4) {
                ForEach(Array(entries.enumerated()), id: \.element.id) { index, entry in
                    VoteHalf(
                        entry: entry, isFirst: index == 0, onOpen: { open(entry.id) },
                        percent: tendency.map { index == 0 ? $0.percentA : 100 - $0.percentA },
                        isMine: tendency?.mine == entry.id
                    )
                    .dinizFixedLayout()
                    .frame(height: heights[index])
                }
            }
            .overlay(alignment: .top) {
                // Le × se tient sur la ligne entre les deux œuvres, où qu'elle glisse.
                if entries.count > 1 { VersusMark(size: 60).offset(y: heights[0] + 2 - 30) }
            }
            .animation(.spring(duration: 0.9, bounce: 0.18), value: shareA)
            ForEach(Array(entries.enumerated()), id: \.element.id) { index, entry in
                let shown = expanded == entry.id
                WorkPage(
                    work: entry.work,
                    isActive: true,
                    mine: aura(for: entry),
                    why: String(localized: "Participation à une battle : anonyme jusqu'à la clôture, dans un ordre différent pour chaque personne."),
                    onProgress: { viewModel.send(.progress(workID: entry.id, ratio: $0)) },
                    onGive: { points in viewModel.vote(for: entry, points: points, in: entries) },
                    onFull: { viewModel.gifts.remindFull($0) },
                    tap: WorkPageTap(label: String(localized: "Revenir aux deux œuvres"), perform: close),
                    isHeld: !shown
                )
                .frame(height: height)
                .mask(alignment: index == 0 ? .top : .bottom) {
                    Rectangle().frame(height: shown ? height : heights[min(index, heights.count - 1)])
                }
                .opacity(shown ? 1 : 0)
                .allowsHitTesting(shown)
                .accessibilityHidden(!shown)
            }
        }
    }

    /// iPad en paysage : les deux moitiés côte à côte, A à gauche, B à droite (dans toutes les langues, comme l'affiche).
    /// Ouverte, l'œuvre part de sa moitié et se pose sur la scène portrait du milieu, le noir autour.
    private func sideBySide(_ size: CGSize) -> some View {
        let room = size.width - 4
        // Comme en portrait : la moitié, ou la tendance de l'arène une fois mon aura donnée.
        let shareA = entries.count > 1 ? (tendency?.shownShareA ?? 0.5) : 1
        let widths = entries.count > 1 ? [room * shareA, room * (1 - shareA)] : [size.width]
        return ZStack(alignment: .leading) {
            HStack(spacing: 4) {
                ForEach(Array(entries.enumerated()), id: \.element.id) { index, entry in
                    VoteHalf(
                        entry: entry, isFirst: index == 0, isSideBySide: true, onOpen: { open(entry.id) },
                        percent: tendency.map { index == 0 ? $0.percentA : 100 - $0.percentA },
                        isMine: tendency?.mine == entry.id
                    )
                    .dinizFixedLayout()
                    .frame(width: widths[index])
                }
            }
            .overlay(alignment: .leading) {
                // Le × se tient sur la ligne entre les deux œuvres, où qu'elle glisse.
                if entries.count > 1 { VersusMark(size: 72).offset(x: widths[0] + 2 - 36) }
            }
            .animation(.spring(duration: 0.9, bounce: 0.18), value: shareA)
            ForEach(Array(entries.enumerated()), id: \.element.id) { index, entry in
                let shown = expanded == entry.id
                page(for: entry, shown: shown)
                    .dinizTabletStage()
                    .frame(width: size.width, height: size.height)
                    .mask(alignment: index == 0 ? .leading : .trailing) {
                        Rectangle().frame(width: shown ? size.width : widths[min(index, widths.count - 1)])
                    }
                    .opacity(shown ? 1 : 0)
                    .allowsHitTesting(shown)
                    .accessibilityHidden(!shown)
            }
        }
        .dinizFixedLayout()
    }

    /// La page d'une œuvre du duel, ouverte en grand : sa lecture, sa barre, son aura.
    private func page(for entry: BattleEntry, shown: Bool) -> some View {
        WorkPage(
            work: entry.work,
            isActive: true,
            mine: aura(for: entry),
            why: String(localized: "Participation à une battle : anonyme jusqu'à la clôture, dans un ordre différent pour chaque personne."),
            onProgress: { viewModel.send(.progress(workID: entry.id, ratio: $0)) },
            onGive: { points in viewModel.vote(for: entry, points: points, in: entries) },
            onFull: { viewModel.gifts.remindFull($0) },
            tap: WorkPageTap(label: String(localized: "Revenir aux deux œuvres"), perform: close),
            isHeld: !shown
        )
    }

    /// En haut le bandeau et « Laquelle ? », rien d'autre sur les images ; ouverte en grand, l'œuvre prend toute la place.
    private var chrome: some View {
        VStack(spacing: 0) {
            if expanded == nil {
                if showsHeading {
                    heading.allowsHitTesting(false)
                    // Le vote part en revenant aux deux œuvres : s'il échoue, c'est ici qu'il faut le dire.
                    AuraUndoBanner(session: viewModel.gifts, onlyMessages: true)
                        .padding(.horizontal, DinizSpacing.xl)
                        .padding(.top, DinizSpacing.sm)
                        .allowsHitTesting(false)
                }
            } else {
                AuraUndoBanner(session: viewModel.gifts)
                    .padding(.top, DinizSpacing.sm + chromeInsets.top)
                    .padding(.leading, chromeInsets.leading)
                    .padding(.trailing, chromeInsets.trailing)
            }
            Spacer(minLength: 0)
        }
        .transition(.opacity)
    }

    /// « DUEL À LA UNE · LA NUIT · 9 H », puis « Laquelle ? ».
    private var heading: some View {
        VStack(spacing: DinizSpacing.sm) {
            HStack(spacing: DinizSpacing.sm) {
                AuraSparkleShape()
                    .fill(.white)
                    .frame(width: 10, height: 10)
                    .frame(width: 22, height: 22)
                    .background(Circle().fill(VersusMark.ring))
                Text(banner)
                    .font(DinizFont.interface(DinizFontSize.label, weight: .bold))
                    .dinizTracking(1)
                    .lineLimit(1)
                    .minimumScaleFactor(0.7)
            }
            .foregroundStyle(.white)
            .padding(.leading, DinizSpacing.xs)
            .padding(.trailing, DinizSpacing.md)
            .frame(height: 30)
            .background(Capsule().fill(.black.opacity(0.45)))
            .overlay(Capsule().strokeBorder(.white.opacity(0.18), lineWidth: 0.5))
            Text(isPlayer ? String(localized: "Le vote est ouvert") : String(localized: "Laquelle ?"))
                .font(DinizFont.oeuvre(42))
                .foregroundStyle(.white)
                .shadow(color: .black.opacity(0.5), radius: 8)
                .accessibilityAddTraits(.isHeader)
        }
        .padding(.horizontal, DinizSpacing.xl)
        .padding(.top, DinizSpacing.xs)
    }

    private var banner: String {
        let left = BattleBanner.remaining(until: battle.endsAt)
        let featured = battle.featured || viewModel.state.home?.featured?.id == battle.id
        // Un duel de l'arène n'a pas de thème : « DUEL · 19 H ».
        if battle.theme.isEmpty { return String(localized: "Duel · \(left)").uppercased() }
        let text = featured
            ? String(localized: "Duel à la une · \(battle.theme) · \(left)")
            : String(localized: "Duel · \(battle.theme) · \(left)")
        return text.uppercased()
    }

    /// Mon don sur cette œuvre, plafonné par ce que l'autre m'a laissé des 5 points. Les joueurs ne votent pas : leur
    /// bouton est éteint.
    private func aura(for entry: BattleEntry) -> MyWorkAura? {
        if isPlayer { return MyWorkAura(points: 0, cap: 0, isOwn: true) }
        return viewModel.gifts.given(on: entry.id, sharingWith: entries.map(\.id), live: [:])
    }

    private func open(_ id: String) {
        withAnimation(.spring(duration: 0.42, bounce: 0.1)) { expanded = id }
        onExpand?(true)
        viewModel.send(.shown(workID: id))
    }

    private func close() {
        withAnimation(.spring(duration: 0.36)) { expanded = nil }
        onExpand?(false)
        viewModel.send(.shown(workID: nil))
        viewModel.settleVotes(in: entries)
    }

    /// Une photo seule se voit entière ici : elle compte comme regardée (une vidéo, un carrousel se regardent en grand).
    private func markStillsSeen() {
        for entry in entries where entry.work.media.kind == .image && entry.work.gallery.count <= 1 {
            viewModel.send(.progress(workID: entry.id, ratio: 1))
        }
    }
}

/// Une moitié du vote : l'œuvre (un toucher l'ouvre en grand) et sa lettre, rien d'autre.
private struct VoteHalf: View {
    let entry: BattleEntry
    let isFirst: Bool
    /// iPad en paysage : les moitiés côte à côte ; le voile et la lettre passent en bas de chacune.
    var isSideBySide = false
    let onOpen: () -> Void
    /// L'arène, mon aura donnée : sa part du public, en grand à côté de sa lettre ; `nil` avant.
    var percent: Double?
    /// L'œuvre que j'ai choisie : « comme toi » sous son pourcentage.
    var isMine = false

    var body: some View {
        ZStack {
            Button(action: onOpen) {
                EntryCover(work: entry.work)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(Text(isFirst ? String(localized: "Œuvre A") : String(localized: "Œuvre B")))
            .accessibilityHint(Text("Voir en grand"))
            LinearGradient(
                colors: [.black.opacity(0.72), .clear],
                startPoint: isFirst && !isSideBySide ? .top : .bottom,
                endPoint: UnitPoint(x: 0.5, y: isFirst && !isSideBySide ? 0.48 : 0.5)
            )
            .allowsHitTesting(false)
            HStack(alignment: .firstTextBaseline, spacing: DinizSpacing.md) {
                Text(verbatim: isFirst ? "A" : "B")
                    .font(DinizFont.oeuvre(58))
                    .foregroundStyle(.white.opacity(0.92))
                if let percent {
                    VStack(alignment: .leading, spacing: 0) {
                        Text(verbatim: "\(Int(percent.rounded())) %")
                            .font(DinizFont.interface(34, weight: .bold))
                            .monospacedDigit()
                            .contentTransition(.numericText())
                        if isMine {
                            Text("comme toi")
                                .font(DinizFont.interface(DinizFontSize.caption, weight: .semibold))
                                .foregroundStyle(DinizPalette.auraTextOnMedia)
                        }
                    }
                    .foregroundStyle(.white)
                    .shadow(color: .black.opacity(0.5), radius: 6)
                    .transition(.opacity.combined(with: .scale(scale: 0.8, anchor: .leading)))
                }
            }
            // Côte à côte (iPad en paysage), B se cale en bas à droite : au milieu, la capsule d'onglets la cacherait.
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: isSideBySide ? (isFirst ? .bottomLeading : .bottomTrailing) : (isFirst ? .bottomLeading : .topLeading))
            .padding(.horizontal, DinizSpacing.xl)
            .padding(.vertical, DinizSpacing.sm)
            .allowsHitTesting(false)
            .accessibilityElement(children: .combine)
            .accessibilityLabel(percent.map { String(localized: "\(Int($0.rounded())) % du public") + (isMine ? String(localized: ", comme toi") : "") } ?? "")
            .accessibilityHidden(percent == nil)
        }
        .clipped()
        .contentShape(Rectangle())
    }
}

/// La tendance d'un duel de l'arène, telle que l'écran la montre : la part de A, et l'œuvre que j'ai choisie.
struct ArenaSplit: Equatable {
    /// La part du public pour A, en pour cent.
    let percentA: Double
    /// L'œuvre que j'ai le plus soutenue ; `nil` si aucune.
    let mine: String?

    /// La part de l'écran donnée à A : la tendance, bornée entre 28 % et 72 % (l'autre œuvre reste toujours visible).
    var shownShareA: Double { min(0.72, max(0.28, percentA / 100)) }
}

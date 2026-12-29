import SwiftUI
import DinizDomain
import DinizUIKit

/// La fin d'un duel pour un joueur (D4) : qui gagne, l'aura reçue pendant le vote, la revanche ou la belle.
struct DuelResultView: View {
    let viewModel: BattlesViewModel
    let battle: Battle

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                ZStack(alignment: .bottomLeading) {
                    ResultHero(battle: battle, height: 432)
                    VStack(alignment: .leading, spacing: 4) {
                        DuelLabel(text: [battle.theme, battle.roundLabel ?? ""].filter { !$0.isEmpty }.joined(separator: " · "),
                                  color: DinizPalette.auraTextOnMedia)
                        ResultHeadline(title: title, suffix: suffix)
                    }
                    .padding(.horizontal, DinizSpacing.xl)
                    .padding(.bottom, 64)
                }
                if !battle.isForfeit {
                    ResultScore(battle: battle, myStake: battle.myEntry?.stake)
                        .padding(.horizontal, DinizSpacing.xl)
                        .padding(.top, DinizSpacing.xl)
                }
                if let rematch = battle.rematch, battle.score.count == 2 {
                    series(rematch)
                        .padding(.horizontal, DinizSpacing.lg)
                        .padding(.top, DinizSpacing.xxl)
                }
                DuelMessageLine(text: viewModel.state.message)
                    .padding(.horizontal, DinizSpacing.xl)
                    .padding(.top, DinizSpacing.lg)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.bottom, DinizSpacing.xl)
        }
        .ignoresSafeArea(edges: .top)
        .scrollBounceBehavior(.basedOnSize)
        .safeAreaInset(edge: .bottom) { buttons }
        .toolbar {
            if battle.outcome == .won {
                ToolbarItem(placement: .topBarTrailing) {
                    HStack(spacing: 6) {
                        Image(systemName: "trophy.fill").font(.system(size: 11, weight: .semibold))
                        Text("Battle gagnée")
                    }
                    .font(DinizFont.interface(DinizFontSize.caption, weight: .bold))
                    .foregroundStyle(DinizPalette.onPrimary)
                    .padding(.horizontal, 11)
                    .frame(height: 28)
                    .background(Capsule().fill(DinizPalette.textPrimary))
                    .environment(\.colorScheme, .dark)
                }
                .dinizPlain()
            }
        }
    }

    private var title: String {
        switch battle.outcome {
        case .won: String(localized: "Tu gagnes")
        case .lost: String(localized: "Tu perds")
        case .draw, nil: String(localized: "Égalité")
        }
    }

    /// « la revanche », « la belle », « la finale » ou « par forfait », en italique à côté du titre.
    private var suffix: String? {
        guard battle.outcome != .draw else { return nil }
        if battle.isForfeit { return String(localized: "par forfait") }
        switch battle.kind {
        case "revenge": return String(localized: "la revanche")
        case "belle": return String(localized: "la belle")
        case "final": return String(localized: "la finale")
        default: return nil
        }
    }

    private var opponentName: String { battle.opponent?.name ?? "" }

    /// « 1 – 1 · La belle » : la série, et ce qu'on peut lancer (même thème ; l'autre doit accepter).
    private func series(_ rematch: DuelRematch) -> some View {
        HStack(spacing: DinizSpacing.lg) {
            Text(verbatim: "\(battle.score[0]) – \(battle.score[1])")
                .font(DinizFont.interface(40, weight: .bold))
                .dinizTracking(-1)
                .fixedSize()
            VStack(alignment: .leading, spacing: 3) {
                Text(rematch == .belle ? String(localized: "La belle") : String(localized: "La revanche"))
                    .font(DinizFont.interface(DinizFontSize.bodyLarge + 1, weight: .bold))
                Text("Même thème · elle commence quand \(opponentName) accepte")
                    .font(DinizFont.interface(DinizFontSize.body))
                    .foregroundStyle(DinizPalette.textSecondary)
                    .fixedSize(horizontal: false, vertical: true)
            }
            Spacer(minLength: 0)
        }
        .foregroundStyle(DinizPalette.textPrimary)
        .padding(.horizontal, 18)
        .padding(.vertical, DinizSpacing.lg)
        .frame(minHeight: 84)
        .background {
            RoundedRectangle(cornerRadius: 22, style: .continuous)
                .fill(DinizPalette.surface)
                .overlay {
                    RadialGradient(
                        colors: [DinizGradient.aube[0].opacity(0.45), .clear],
                        center: .leading, startRadius: 0, endRadius: 200
                    )
                    .clipShape(RoundedRectangle(cornerRadius: 22, style: .continuous))
                }
        }
        .accessibilityElement(children: .combine)
    }

    /// « Partager » mon œuvre, et la revanche ou la belle quand le serveur l'offre (jamais en arène : DINIZ monte les
    /// duels suivants tout seul). Sans rien à proposer, pas de barre.
    @ViewBuilder
    private var buttons: some View {
        if battle.myEntry != nil || battle.rematch != nil {
            GeometryReader { proxy in
                HStack(spacing: 10) {
                    if let mine = battle.myEntry {
                        ShareLink(item: mine.work.media.url, message: Text("Mon œuvre pour le duel « \(battle.spokenTheme) » sur Diniz")) {
                            DuelButtonLabel(title: String(localized: "Partager"), style: .secondary)
                        }
                        .buttonStyle(.plain)
                        .frame(width: battle.rematch == nil ? proxy.size.width : (proxy.size.width - 10) * 0.4)
                    }
                    switch battle.rematch {
                    case .revenge:
                        DuelButton(title: String(localized: "Jouer la revanche"), isSending: viewModel.state.isSending) { viewModel.send(.rematch) }
                    case .belle:
                        DuelButton(title: String(localized: "Jouer la belle"), isSending: viewModel.state.isSending) { viewModel.send(.rematch) }
                    case nil:
                        EmptyView()
                    }
                }
            }
            .frame(height: 56)
            .padding(.horizontal, DinizSpacing.xl)
            .padding(.top, DinizSpacing.sm)
            .padding(.bottom, DinizSpacing.sm)
            .background(DinizPalette.background.opacity(0.92))
        }
    }
}

/// La fin d'un duel pour le public (D6) : qui gagne, la part de chacun, mon flair, le thème de demain.
struct DuelAudienceResultView: View {
    let viewModel: BattlesViewModel
    let battle: Battle

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                ZStack(alignment: .bottomLeading) {
                    ResultHero(battle: battle, height: 384)
                    VStack(alignment: .leading, spacing: 4) {
                        DuelLabel(text: label, color: DinizPalette.auraTextOnMedia)
                        ResultHeadline(title: title, suffix: battle.isForfeit ? String(localized: "par forfait") : nil)
                    }
                    .padding(.horizontal, DinizSpacing.xl)
                    .padding(.bottom, 44)
                }
                if !battle.isForfeit {
                    ResultScore(battle: battle, myStake: nil)
                        .padding(.horizontal, DinizSpacing.xl)
                        .padding(.top, DinizSpacing.xl)
                }
                if battle.myFlair, let winner = battle.winnerEntry {
                    flair(winner.authorName)
                        .padding(.horizontal, DinizSpacing.lg)
                        .padding(.top, DinizSpacing.xxl)
                }
                if let themes = viewModel.state.themes {
                    tomorrow(themes)
                        .padding(.horizontal, DinizSpacing.xl)
                        .padding(.top, DinizSpacing.xxl)
                }
                DuelMessageLine(text: viewModel.state.message)
                    .padding(.horizontal, DinizSpacing.xl)
                    .padding(.top, DinizSpacing.md)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.bottom, DinizSpacing.xl)
        }
        .ignoresSafeArea(edges: .top)
        .scrollBounceBehavior(.basedOnSize)
        .scrollDismissesKeyboard(.interactively)
        .safeAreaInset(edge: .bottom) { buttons }
    }

    private var label: String {
        let featured = battle.featured || viewModel.state.home?.featured?.id == battle.id
        let second = featured ? String(localized: "Duel à la une") : battle.roundLabel ?? ""
        return [battle.theme, second].filter { !$0.isEmpty }.joined(separator: " · ")
    }

    private var title: String {
        guard let winner = battle.winnerEntry else { return String(localized: "Égalité") }
        return String(localized: "\(winner.authorName) gagne")
    }

    /// « +1 · Ton flair monte » : j'avais soutenu l'œuvre gagnante.
    private func flair(_ winnerName: String) -> some View {
        HStack(spacing: DinizSpacing.lg) {
            Text(verbatim: "+1")
                .font(DinizFont.interface(54, weight: .bold))
                .dinizTracking(-2)
                .foregroundStyle(LinearGradient(colors: [DinizPalette.aura, DinizGradient.aube[2]], startPoint: .topLeading, endPoint: .bottomTrailing))
                .fixedSize()
            VStack(alignment: .leading, spacing: 3) {
                Text("Ton flair monte")
                    .font(DinizFont.interface(DinizFontSize.workTitle - 1, weight: .bold))
                    .foregroundStyle(DinizPalette.textPrimary)
                Text("Tu avais soutenu \(winnerName). Le flair, c'est ton œil pour les œuvres qui gagnent.")
                    .font(DinizFont.interface(DinizFontSize.body))
                    .foregroundStyle(DinizPalette.textSecondary)
                    .fixedSize(horizontal: false, vertical: true)
            }
            Spacer(minLength: 0)
        }
        .padding(.horizontal, DinizSpacing.xl)
        .padding(.vertical, DinizSpacing.lg)
        .frame(minHeight: 96)
        .background {
            RoundedRectangle(cornerRadius: 24, style: .continuous)
                .fill(DinizPalette.surface)
                .overlay {
                    RadialGradient(
                        colors: [DinizGradient.aube[1].opacity(0.35), .clear],
                        center: UnitPoint(x: 0.12, y: 0.5), startRadius: 0, endRadius: 190
                    )
                    .clipShape(RoundedRectangle(cornerRadius: 24, style: .continuous))
                }
        }
        .accessibilityElement(children: .combine)
    }

    /// « Le thème de demain, à toi de choisir » : les thèmes proposés par le salon, la coche sur mon vote (changeable
    /// jusqu'à minuit), et ma proposition tant que je n'en ai pas fait.
    private func tomorrow(_ themes: DuelThemes) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            DuelLabel(text: String(localized: "Le thème de demain, à toi de choisir"))
            if themes.candidates.isEmpty {
                Text("Aucune proposition pour l'instant. Sans proposition, demain sera à thème libre.")
                    .font(DinizFont.interface(DinizFontSize.body))
                    .foregroundStyle(DinizPalette.textSecondary)
                    .fixedSize(horizontal: false, vertical: true)
            } else {
                ViewThatFits(in: .horizontal) {
                    HStack(spacing: DinizSpacing.sm) { chips(themes) }
                    VStack(alignment: .leading, spacing: DinizSpacing.sm) { chips(themes) }
                }
            }
            if themes.myProposal.isEmpty {
                ThemeProposalField(isSending: viewModel.state.isSending) { viewModel.send(.proposeTheme($0)) }
            }
        }
    }

    @ViewBuilder
    private func chips(_ themes: DuelThemes) -> some View {
        ForEach(0..<min(themes.keys.count, themes.candidates.count), id: \.self) { index in
            let key = themes.keys[index]
            let candidate = themes.candidates[index]
            let chosen = themes.myVote == key
            Button { viewModel.send(.voteTheme(key: key)) } label: {
                HStack(spacing: 6) {
                    if chosen { Image(systemName: "checkmark").font(.system(size: 13, weight: .bold)) }
                    Text(candidate).font(DinizFont.oeuvre(21)).lineLimit(2).multilineTextAlignment(.leading)
                }
                .foregroundStyle(chosen ? DinizPalette.onPrimary : DinizPalette.textPrimary)
                .padding(.horizontal, 18)
                .padding(.vertical, 8)
                .frame(minHeight: 44)
                .background(RoundedRectangle(cornerRadius: 22, style: .continuous).fill(chosen ? DinizPalette.textPrimary : DinizPalette.surfaceRaised))
            }
            .buttonStyle(.plain)
            .accessibilityAddTraits(chosen ? .isSelected : [])
        }
    }

    /// « Suivre » le gagnant, et un autre duel à voter.
    private var buttons: some View {
        HStack(spacing: 10) {
            if let winner = battle.winnerEntry, !winner.work.creatorHandle.isEmpty {
                DuelButton(title: followTitle(winner), style: .secondary) { viewModel.send(.toggleFollow(workID: winner.id)) }
            }
            DuelButton(title: String(localized: "Autre duel")) { viewModel.send(.nextDuel) }
        }
        .padding(.horizontal, DinizSpacing.xl)
        .padding(.vertical, DinizSpacing.sm)
        .background(DinizPalette.background.opacity(0.92))
    }

    private func followTitle(_ winner: BattleEntry) -> String {
        if winner.work.isFollowing { return String(localized: "Abonné") }
        if winner.work.isRequested { return String(localized: "Demandé") }
        return String(localized: "Suivre \(winner.authorName)")
    }
}

/// « Propose un thème » : une ligne à écrire, envoyée avec la touche Envoyer ou la flèche (un thème par jour).
private struct ThemeProposalField: View {
    let isSending: Bool
    let onPropose: (String) -> Void
    @State private var text = ""

    private var theme: String { text.trimmingCharacters(in: .whitespacesAndNewlines) }

    var body: some View {
        HStack(spacing: DinizSpacing.sm) {
            TextField(String(localized: "Propose un thème"), text: $text)
                .font(DinizFont.oeuvre(21))
                .foregroundStyle(DinizPalette.textPrimary)
                .submitLabel(.send)
                .onSubmit(send)
                .onChange(of: text) { _, new in if new.count > 80 { text = String(new.prefix(80)) } }
            Button(action: send) {
                Image(systemName: "arrow.up")
                    .font(.system(size: 15, weight: .bold))
                    .foregroundStyle(DinizPalette.onPrimary)
                    .frame(width: 32, height: 32)
                    .background(Circle().fill(DinizPalette.textPrimary))
            }
            .buttonStyle(.plain)
            .disabled(theme.count < 2 || isSending)
            .opacity(theme.count < 2 ? 0.3 : 1)
            .accessibilityLabel("Proposer ce thème")
        }
        .padding(.leading, 18)
        .padding(.trailing, 6)
        .frame(minHeight: 44)
        .background(RoundedRectangle(cornerRadius: 22, style: .continuous).strokeBorder(DinizPalette.border, lineWidth: 1))
    }

    private func send() {
        guard theme.count >= 2, !isSending else { return }
        onPropose(theme)
    }
}

// MARK: - Pièces de la fin

/// L'affiche de la fin : l'œuvre gagnante en grand (les deux coupées en biais à égalité, ou pour le public), fondue vers
/// le bas de la page.
private struct ResultHero: View {
    let battle: Battle
    let height: CGFloat

    var body: some View {
        ZStack {
            if battle.myRole == .participant, !battle.isDraw, let winner = battle.winnerEntry {
                EntryCover(work: winner.work)
            } else {
                SplitCovers(entries: battle.entries, veiled: battle.loserEntry?.id)
                if battle.entries.count > 1 {
                    GeometryReader { proxy in
                        VersusMark(size: 52).position(x: proxy.size.width * 0.525, y: proxy.size.height * 0.42)
                    }
                }
            }
            LinearGradient(colors: [.black.opacity(0.6), .clear], startPoint: .top, endPoint: UnitPoint(x: 0.5, y: 0.35))
            LinearGradient(
                colors: [DinizPalette.background, DinizPalette.background.opacity(0.75), .clear],
                startPoint: .bottom, endPoint: UnitPoint(x: 0.5, y: 0.45)
            )
        }
        .frame(height: height)
        .frame(maxWidth: .infinity)
        .clipped()
        .accessibilityHidden(true)
    }
}

/// « Tu gagnes la revanche » : le titre, et sa suite en italique à côté (ou dessous, si la place manque).
private struct ResultHeadline: View {
    let title: String
    let suffix: String?

    var body: some View {
        ViewThatFits(in: .horizontal) {
            HStack(alignment: .firstTextBaseline, spacing: 10) { parts }
            VStack(alignment: .leading, spacing: 2) { parts }
        }
        .foregroundStyle(DinizPalette.textPrimary)
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isHeader)
    }

    @ViewBuilder
    private var parts: some View {
        Text(title)
            .font(DinizFont.interface(52, weight: .bold))
            .dinizTracking(-2)
            .lineLimit(1)
            .minimumScaleFactor(0.6)
        if let suffix {
            Text(suffix).font(DinizFont.oeuvre(34)).lineLimit(1).minimumScaleFactor(0.7)
        }
    }
}

/// L'aura reçue par chaque œuvre pendant le vote : la gagnante à gauche, en grand ; la barre de leurs parts.
private struct ResultScore: View {
    let battle: Battle
    /// Joueur : l'enjeu d'aura gagné ou perdu (« + 3 aura pour toi »).
    let myStake: Double?

    var body: some View {
        let left = battle.winnerEntry ?? battle.myEntry ?? battle.entries.first
        let right = battle.entries.first { $0.id != left?.id }
        VStack(alignment: .leading, spacing: DinizSpacing.md) {
            HStack(alignment: .bottom) {
                // À gauche, qui a gagné ; à égalité, les deux du même poids.
                if let left {
                    side(left, leading: true, emphasized: true)
                }
                Spacer(minLength: DinizSpacing.md)
                if let right {
                    side(right, leading: false, emphasized: battle.isDraw)
                }
            }
            ShareBar(share: (left?.sharePercent ?? 50) / 100)
                .accessibilityHidden(true)
            HStack {
                Text("aura reçue pendant le vote")
                    .foregroundStyle(DinizPalette.textMuted)
                Spacer(minLength: DinizSpacing.sm)
                if let myStake, myStake != 0 {
                    Text("\(DuelFormat.stake(myStake)) aura pour toi")
                        .font(DinizFont.interface(DinizFontSize.caption, weight: .bold))
                        .foregroundStyle(myStake > 0 ? DinizPalette.auraText : DinizPalette.textSecondary)
                }
            }
            .font(DinizFont.interface(DinizFontSize.caption))
            .lineLimit(1)
            .minimumScaleFactor(0.8)
        }
        .accessibilityElement(children: .combine)
    }

    private func side(_ entry: BattleEntry, leading: Bool, emphasized: Bool) -> some View {
        VStack(alignment: leading ? .leading : .trailing, spacing: 2) {
            Text(entry.mine ? String(localized: "Toi") : entry.authorName)
                .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                .foregroundStyle(emphasized ? DinizPalette.textPrimary : DinizPalette.textSecondary)
                .lineLimit(1)
            Text(verbatim: DuelFormat.points(entry.points))
                .font(DinizFont.interface(emphasized ? DinizFontSize.display : DinizFontSize.title, weight: .bold))
                .dinizTracking(emphasized ? -1.5 : -0.8)
                .foregroundStyle(emphasized ? DinizPalette.textPrimary : DinizPalette.textSecondary)
                .monospacedDigit()
        }
    }
}

/// Le message d'un refus (rejouer, suivre, voter), sous la page.
private struct DuelMessageLine: View {
    let text: String?

    var body: some View {
        if let text {
            Text(text)
                .font(DinizFont.interface(DinizFontSize.body))
                .foregroundStyle(DinizPalette.auraText)
        }
    }
}

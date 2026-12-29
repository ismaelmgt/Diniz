import SwiftUI
import DinizDomain
import DinizUIKit

/// Un duel, selon où il en est : recherche ou défi, création (D2), vote (D3), fin (D4 pour les joueurs, D6 pour le
/// public), annulé. Toujours en sombre, comme une salle : les œuvres y prennent toute la place.
struct DuelScreen: View {
    let viewModel: BattlesViewModel
    @Environment(\.publicationCenter) private var publicationCenter

    var body: some View {
        Group {
            if let battle = viewModel.state.detail {
                switch battle.phase {
                case .creating:
                    DuelCreateView(viewModel: viewModel, battle: battle)
                case .voting:
                    DuelVoteView(viewModel: viewModel, battle: battle)
                case .closed:
                    if battle.myRole == .participant {
                        DuelResultView(viewModel: viewModel, battle: battle)
                    } else {
                        DuelAudienceResultView(viewModel: viewModel, battle: battle)
                    }
                case .waiting, .invited, .announced, .cancelled, nil:
                    DuelPendingView(viewModel: viewModel, battle: battle)
                }
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(DinizPalette.background)
        .environment(\.colorScheme, .dark)
        .toolbar(.visible, for: .navigationBar)
        .toolbarBackground(.hidden, for: .navigationBar)
        .toolbarColorScheme(.dark, for: .navigationBar)
        .dinizHidesTabBar()
        .navigationBarTitleDisplayMode(.inline)
        .toolbarRole(.editor)
        .fullScreenCover(isPresented: Binding(
            get: { viewModel.state.isStudioPresented },
            set: { if !$0 { viewModel.send(.studioClosed) } }
        )) {
            Group {
                if let publicationCenter, let battle = viewModel.state.detail {
                    // Ma participation : un brouillon du studio lié au duel, publié sous scellé dans son salon.
                    PublicationStudio(
                        center: publicationCenter,
                        domains: [battle.domain],
                        draft: PublicationDraft(salon: battle.domain, battleID: battle.id)
                    ) { viewModel.send(.studioClosed) }
                }
            }
            .dinizLayer(.work)
        }
        .fullScreenCover(isPresented: Binding(
            get: { viewModel.state.viewerEntryID != nil },
            set: { if !$0 { viewModel.send(.closeViewer) } }
        )) {
            Group {
                EntryViewer(viewModel: viewModel)
            }
            .dinizLayer(.reading)
        }
    }
}

/// « DUEL · MUSIQUE » et le thème, centrés en haut des pages d'avant le vote.
private struct DuelHeading: View {
    let battle: Battle

    var body: some View {
        VStack(spacing: 6) {
            DuelLabel(text: [String(localized: "Duel · \(battle.domain.label)"), battle.roundLabel].compactMap(\.self).joined(separator: " · "),
                      color: DinizPalette.auraTextOnMedia)
            TightTitle(text: battle.theme, size: 66, alignment: .center)
                .foregroundStyle(DinizPalette.textPrimary)
        }
        .padding(.horizontal, DinizSpacing.xl)
    }
}

/// Moi et l'autre, face à face, chacun avec sa pastille.
private struct DuelFaces: View {
    let opponent: DuelFace.Who
    let myPill: DuelPill?
    let theirPill: DuelPill?

    var body: some View {
        HStack(alignment: .top, spacing: 14) {
            VStack(spacing: 10) {
                DuelFace(who: .me, size: 116)
                if let myPill { DuelPillView(pill: myPill) }
            }
            .frame(width: 130)
            VersusMark(size: 58).padding(.top, 30)
            VStack(spacing: 10) {
                DuelFace(who: opponent, size: 116)
                if let theirPill { DuelPillView(pill: theirPill) }
            }
            .frame(width: 130)
        }
        .accessibilityElement(children: .combine)
    }
}

/// Le halo violet derrière les pages d'avant le vote.
private struct DuelGlow: View {
    var body: some View {
        RadialGradient(
            colors: [DinizGradient.aube[1].opacity(0.32), DinizGradient.aube[0].opacity(0.12), .clear],
            center: UnitPoint(x: 0.5, y: 0.33), startRadius: 0, endRadius: 330
        )
        .ignoresSafeArea()
    }
}

/// Le message d'un refus du serveur, sous les boutons.
private struct DuelMessage: View {
    let text: String?

    var body: some View {
        if let text {
            Text(text)
                .font(DinizFont.interface(DinizFontSize.body))
                .foregroundStyle(DinizPalette.auraText)
                .multilineTextAlignment(.center)
                .frame(maxWidth: .infinity)
        }
    }
}

// MARK: - Recherche, défi, annulé

/// Avant que le duel commence (ou s'il n'a pas eu lieu) : on cherche quelqu'un, un défi attend sa réponse, ou il est annulé.
private struct DuelPendingView: View {
    let viewModel: BattlesViewModel
    let battle: Battle

    var body: some View {
        VStack(spacing: 0) {
            DuelHeading(battle: battle).padding(.top, DinizSpacing.sm)
            DuelFaces(opponent: battle.opponent.map { .opponent($0) } ?? .unknown, myPill: nil, theirPill: nil)
                .padding(.top, 34)
            VStack(spacing: DinizSpacing.sm) {
                Text(title)
                    .font(DinizFont.interface(DinizFontSize.workTitle + 3, weight: .bold))
                    .foregroundStyle(DinizPalette.textPrimary)
                Text(detail)
                    .font(DinizFont.interface(DinizFontSize.bodyLarge))
                    .foregroundStyle(DinizPalette.textSecondary)
            }
            .multilineTextAlignment(.center)
            .fixedSize(horizontal: false, vertical: true)
            .padding(.horizontal, DinizSpacing.xxl)
            .padding(.top, DinizSpacing.xxl)
            Spacer(minLength: DinizSpacing.xl)
            actions
            DuelMessage(text: viewModel.state.message).padding(.top, DinizSpacing.md)
        }
        .padding(.horizontal, DinizSpacing.xl)
        .padding(.bottom, DinizSpacing.lg)
        .background(DuelGlow())
    }

    private var name: String { battle.opponent?.name ?? "" }

    private var title: String {
        switch battle.phase {
        case .waiting: String(localized: "On cherche quelqu'un de ton niveau")
        case .announced: String(localized: "Ton œuvre entre en battle")
        case .invited where battle.myRole == .invited: String(localized: "\(name) te défie")
        case .invited: String(localized: "En attente de \(name)")
        default: String(localized: "Duel annulé")
        }
    }

    private var detail: String {
        switch battle.phase {
        case .waiting: String(localized: "Le duel commence dès qu'un adversaire arrive. Sans adversaire en 24 h, il s'annule.")
        case .announced: String(localized: "Diniz l'a mise en duel avec une œuvre de ton niveau. Le vote ouvre dans \(DuelClock.left(until: battle.voteStartsAt ?? .now) ?? String(localized: "un instant")), pour 24 h. Tu peux encore la retirer.")
        case .invited where battle.myRole == .invited: String(localized: "24 h pour créer, puis 24 h de vote, sans nom.")
        case .invited: String(localized: "Sans réponse en 24 h, le défi s'annule.")
        default:
            if battle.isArena {
                battle.withdrawnBy.isEmpty
                    ? String(localized: "L'autre œuvre a été retirée : ce duel n'aura pas lieu.")
                    : String(localized: "Tu as retiré ton œuvre : elle n'entrera plus en battle.")
            } else if battle.withdrawnBy.isEmpty {
                battle.opponent == nil
                    ? String(localized: "Personne n'est venu dans les 24 h.")
                    : String(localized: "Le duel n'a pas eu lieu.")
            } else if battle.withdrawnBy == battle.opponent?.handle {
                String(localized: "\(name) a mis fin au duel.")
            } else {
                battle.opponent == nil ? String(localized: "Tu as arrêté la recherche.") : String(localized: "Tu as mis fin au duel.")
            }
        }
    }

    @ViewBuilder
    private var actions: some View {
        if battle.phase == .invited, battle.myRole == .invited {
            VStack(spacing: 10) {
                DuelButton(title: String(localized: "Relever le défi"), isSending: viewModel.state.isSending) {
                    viewModel.send(.respond(accept: true))
                }
                DuelButton(title: String(localized: "Décliner"), style: .secondary) { viewModel.send(.respond(accept: false)) }
                    .disabled(viewModel.state.isSending)
            }
        } else if battle.phase == .waiting {
            // Rien n'est encore engagé : s'arrêter ne demande pas de confirmation.
            DuelButton(title: String(localized: "Arrêter la recherche"), style: .secondary, isSending: viewModel.state.isSending) {
                viewModel.send(.withdraw)
            }
        } else if battle.phase == .invited, battle.myRole == .participant {
            DuelButton(title: String(localized: "Retirer le défi"), style: .secondary, isSending: viewModel.state.isSending) {
                viewModel.send(.withdraw)
            }
        } else if battle.phase == .announced, battle.myRole == .participant {
            DuelButton(title: String(localized: "Retirer cette œuvre"), style: .secondary, isSending: viewModel.state.isSending) {
                viewModel.send(.withdraw)
            }
        }
    }
}

// MARK: - Création (D2)

/// 24 h pour créer, sous scellé : personne ne voit l'œuvre de l'autre, ni même s'il l'a envoyée.
private struct DuelCreateView: View {
    let viewModel: BattlesViewModel
    let battle: Battle

    private var voteStart: Date { battle.voteStartsAt ?? battle.endsAt }

    var body: some View {
        VStack(spacing: 0) {
            DuelHeading(battle: battle).padding(.top, DinizSpacing.sm)
            DuelFaces(
                opponent: battle.opponent.map { .opponent($0) } ?? .unknown,
                myPill: battle.myEntrySent
                    ? DuelPill(text: String(localized: "Envoyée"), tone: .quiet)
                    : DuelPill(text: String(localized: "À créer"), tone: .action),
                theirPill: battle.opponent.map { DuelPill(text: String(localized: "\($0.name) crée"), tone: .quiet) }
            )
            .padding(.top, 34)
            TimelineView(.everyMinute) { context in
                VStack(spacing: 0) {
                    VStack(spacing: 4) {
                        Text(verbatim: DuelClock.hoursMinutes(until: voteStart, now: context.date))
                            .font(DinizFont.interface(DinizFontSize.figure * 1.5, weight: .bold))
                            .monospacedDigit()
                            .dinizTracking(-3.5)
                            .lineLimit(1)
                            .minimumScaleFactor(0.6)
                            .foregroundStyle(DinizPalette.textPrimary)
                        Text(battle.myEntrySent ? String(localized: "avant le vote") : String(localized: "heures pour créer ton œuvre"))
                            .font(DinizFont.interface(DinizFontSize.bodyLarge))
                            .foregroundStyle(DinizPalette.textSecondary)
                    }
                    .accessibilityElement(children: .combine)
                    .padding(.top, DinizSpacing.xxl)
                    // Mon œuvre est envoyée : le vote commence dès que l'autre envoie la sienne. On relit le duel
                    // chaque minute pour passer au vote sans avoir à rouvrir l'écran.
                    .task(id: context.date) {
                        if battle.myEntrySent { viewModel.send(.refreshDetail) }
                    }
                    timeline(now: context.date)
                        .padding(.horizontal, 30)
                        .padding(.top, DinizSpacing.xxl)
                }
            }
            Spacer(minLength: DinizSpacing.xl)
            if battle.myEntrySent {
                Text("Ton œuvre est sous scellé jusqu'au vote.")
                    .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .medium))
                    .foregroundStyle(DinizPalette.textSecondary)
                    .multilineTextAlignment(.center)
                    .frame(minHeight: 56)
            } else if battle.myRole == .participant {
                DuelButton(title: String(localized: "Créer mon œuvre")) { viewModel.send(.openStudio) }
                // Une battle est publique par nature : même un compte privé y est vu de tous.
                Text("Ta participation est publique : ton œuvre et, à la fin, ton nom sont visibles par tous, même si ton compte est privé.")
                    .font(DinizFont.interface(DinizFontSize.caption))
                    .foregroundStyle(DinizPalette.textSecondary)
                    .multilineTextAlignment(.center)
                    .padding(.top, DinizSpacing.xs)
            }
            if battle.myRole == .participant {
                Button(String(localized: "Me désister")) { viewModel.send(.ask(.withdraw)) }
                    .font(DinizFont.interface(DinizFontSize.body, weight: .medium))
                    .foregroundStyle(DinizPalette.textSecondary)
                    .frame(minHeight: 44)
                    .padding(.top, DinizSpacing.xs)
            }
            DuelMessage(text: viewModel.state.message).padding(.top, DinizSpacing.md)
        }
        .padding(.horizontal, DinizSpacing.xl)
        .padding(.bottom, DinizSpacing.lg)
        .background(DuelGlow())
    }

    /// Les 48 h du duel : création, vote sans nom, résultat.
    private func timeline(now: Date) -> some View {
        VStack(spacing: DinizSpacing.sm) {
            GeometryReader { proxy in
                ZStack(alignment: .leading) {
                    Capsule().fill(DinizPalette.surfaceRaised)
                    Capsule()
                        .fill(LinearGradient(colors: DinizGradient.aube, startPoint: .leading, endPoint: .trailing))
                        .frame(width: max(6, proxy.size.width * DuelClock.progress(voteStartsAt: voteStart, endsAt: battle.endsAt, now: now)))
                }
            }
            .frame(height: 6)
            HStack {
                Text("Création")
                Spacer()
                Text("Vote, sans nom")
                Spacer()
                Text("Résultat")
            }
            .font(DinizFont.interface(DinizFontSize.caption))
            .foregroundStyle(DinizPalette.textMuted)
            .lineLimit(1)
            .minimumScaleFactor(0.7)
        }
        .accessibilityHidden(true)
    }
}

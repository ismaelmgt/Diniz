import SwiftUI
import DinizDomain
import DinizUIKit

/// Détail d'une battle : réponse au défi, envoi de sa participation, participations anonymes
/// (ordre tournant) puis classement révélé à la clôture.
struct BattleDetailScreen: View {
    let viewModel: BattlesViewModel
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        Group {
            if let battle = viewModel.state.detail {
                detail(battle)
            } else if viewModel.state.detailLoadState == .failed {
                DinizLoadFailure(String(localized: "Impossible d'ouvrir la battle")) { dismiss() }
            } else {
                ProgressView().tint(DinizPalette.textSecondary).frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
        .background(DinizPalette.background)
        .toolbar(.visible, for: .navigationBar)
        .navigationBarTitleDisplayMode(.inline)
        .fullScreenCover(isPresented: Binding(
            get: { viewModel.state.isEntryFormPresented },
            set: { if !$0 { viewModel.send(.dismissEntryForm) } }
        )) {
            Group {
                WorkSubmissionForm(
                    heading: String(localized: "Ma participation"),
                    domains: [],
                    actionTitle: String(localized: "Envoyer"),
                    isSending: viewModel.state.isSending,
                    message: viewModel.state.message
                ) { _, title, media in
                    if let first = media.first { viewModel.send(.submitEntry(title: title, media: first)) }
                }
                .presentationDetents([.large])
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

    private func detail(_ battle: Battle) -> some View {
        ScrollView {
            VStack(alignment: .leading, spacing: DinizSpacing.xl) {
                VStack(alignment: .leading, spacing: DinizSpacing.sm) {
                    Text("BATTLE · \(battle.domain.label.uppercased())")
                        .font(DinizFont.interface(DinizFontSize.label, weight: .medium))
                        .dinizTracking(2)
                        .foregroundStyle(DinizPalette.textSecondary)
                    Text(battle.theme)
                        .font(DinizFont.interface(DinizFontSize.title, weight: .bold))
                        .dinizTracking(-1)
                        .foregroundStyle(DinizPalette.textPrimary)
                    Text(String(localized: "Défi lancé par \(battle.challengerName)") + " · " + String(localized: "\(battle.participantsCount) créateurs") + " · " + battle.statusLine)
                        .font(DinizFont.interface(DinizFontSize.body))
                        .foregroundStyle(DinizPalette.textSecondary)
                }
                actions(battle)
                if let message = viewModel.state.message, !viewModel.state.isEntryFormPresented {
                    Text(message).font(DinizFont.interface(DinizFontSize.body)).foregroundStyle(DinizPalette.auraText)
                }
                entries(battle)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, DinizSpacing.xl)
            .padding(.bottom, DinizSpacing.xxl)
        }
    }

    @ViewBuilder
    private func actions(_ battle: Battle) -> some View {
        if battle.myRole == .invited && battle.status == .pending {
            HStack(spacing: DinizSpacing.md) {
                FilledButton(title: String(localized: "Relever le défi"), isSending: viewModel.state.isSending) { viewModel.send(.respond(accept: true)) }
                Button("Décliner") { viewModel.send(.respond(accept: false)) }
                    .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .medium))
                    .foregroundStyle(DinizPalette.textPrimary)
                    .frame(maxWidth: .infinity, minHeight: 48)
                    .overlay(Capsule().strokeBorder(DinizPalette.border, lineWidth: 1))
                    .disabled(viewModel.state.isSending)
            }
        } else if battle.myRole == .participant && battle.status == .active && !battle.myEntrySent {
            FilledButton(title: String(localized: "Envoyer ma participation"), isSending: false) { viewModel.send(.openEntryForm) }
        } else if battle.myRole == .participant && battle.status == .pending {
            Text("Tu as relevé le défi. La battle commence quand tous les créateurs ont répondu.")
                .font(DinizFont.interface(DinizFontSize.body))
                .foregroundStyle(DinizPalette.textSecondary)
        }
    }

    @ViewBuilder
    private func entries(_ battle: Battle) -> some View {
        if battle.entries.isEmpty {
            if battle.status == .active {
                Text("Aucune participation pour l'instant.")
                    .font(DinizFont.interface(DinizFontSize.body))
                    .foregroundStyle(DinizPalette.textMuted)
            }
        } else {
            VStack(alignment: .leading, spacing: 0) {
                Text(battle.status == .closed ? "CLASSEMENT" : "PARTICIPATIONS · ANONYMES JUSQU'À LA CLÔTURE")
                    .font(DinizFont.interface(DinizFontSize.label, weight: .medium))
                    .dinizTracking(2)
                    .foregroundStyle(DinizPalette.textSecondary)
                    .padding(.bottom, DinizSpacing.sm)
                ForEach(battle.entries) { entry in
                    Button {
                        viewModel.send(.view(entryID: entry.id))
                    } label: {
                        EntryRow(entry: entry)
                    }
                    .buttonStyle(.plain)
                }
            }
        }
    }
}

struct FilledButton: View {
    let title: String
    let isSending: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Group {
                if isSending { ProgressView().tint(DinizPalette.onPrimary) } else { Text(title) }
            }
            .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
            .foregroundStyle(DinizPalette.onPrimary)
            .frame(maxWidth: .infinity, minHeight: 48)
            .background(Capsule().fill(DinizPalette.textPrimary))
        }
        .buttonStyle(.plain)
        .disabled(isSending)
    }
}

/// Une participation : vignette, titre, auteur (révélé à la clôture), aura ou part du vote.
private struct EntryRow: View {
    let entry: BattleEntry

    var body: some View {
        HStack(spacing: DinizSpacing.lg) {
            if entry.revealed {
                Text("\(entry.rank)")
                    .font(DinizFont.interface(DinizFontSize.workTitle, weight: .bold))
                    .foregroundStyle(DinizPalette.textPrimary)
                    .frame(width: 24)
            }
            WorkThumbnail(media: entry.work.media)
            VStack(alignment: .leading, spacing: DinizSpacing.xs) {
                Text(entry.work.title)
                    .font(DinizFont.oeuvre(DinizFontSize.workTitle))
                    .foregroundStyle(DinizPalette.textPrimary)
                    .lineLimit(1)
                Text(entry.revealed ? entry.authorName : String(localized: "Participation \(entry.position)"))
                    .font(DinizFont.interface(DinizFontSize.body))
                    .foregroundStyle(DinizPalette.textSecondary)
            }
            Spacer(minLength: 0)
            VStack(alignment: .trailing, spacing: DinizSpacing.xs) {
                if entry.revealed {
                    Text("\(entry.sharePercent.formatted(.number.precision(.fractionLength(0...1)))) %")
                        .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .bold))
                        .foregroundStyle(DinizPalette.textPrimary)
                    Text("+ \(entry.stake.formatted(.number.precision(.fractionLength(0...1)))) aura")
                        .font(DinizFont.interface(DinizFontSize.caption, weight: .medium))
                        .foregroundStyle(DinizPalette.auraText)
                } else {
                    Text("+ \(entry.work.aura.plus)")
                        .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .bold))
                        .foregroundStyle(DinizPalette.textPrimary)
                }
            }
        }
        .padding(.vertical, DinizSpacing.md)
        .contentShape(Rectangle())
        .overlay(alignment: .bottom) {
            Rectangle().fill(DinizPalette.border).frame(height: 1)
        }
        .accessibilityElement(children: .combine)
    }
}

/// Participations en plein écran ; le bouton Aura sert de vote.
struct EntryViewer: View {
    let viewModel: BattlesViewModel

    var body: some View {
        WorkViewer(
            works: viewModel.state.detail?.entries.map(\.work) ?? [],
            startID: viewModel.state.viewerEntryID,
            session: viewModel.gifts,
            watched: { viewModel.state.watched[$0] ?? 0 },
            why: String(localized: "Participation à une battle : anonyme jusqu'à la clôture, dans un ordre différent pour chaque personne."),
            onProgress: { viewModel.send(.progress(workID: $0, ratio: $1)) },
            onClose: { viewModel.send(.closeViewer) },
            onShow: { viewModel.send(.shown(workID: $0)) }
        )
    }
}

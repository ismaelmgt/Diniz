import SwiftUI
import DinizDomain
import DinizUIKit

// MARK: - L'artiste prévenu

/// Mon œuvre entre en battle : je vois l'œuvre d'en face (sans son nom), je la laisse, ou je la retire avant le vote.
struct ArenaAnnouncedSheet: View {
    let viewModel: BattlesViewModel
    let battle: Battle

    private var mine: BattleEntry? { battle.entries.first { $0.mine } }
    private var other: BattleEntry? { battle.entries.first { !$0.mine } }

    var body: some View {
        VStack(alignment: .leading, spacing: DinizSpacing.lg) {
            VStack(alignment: .leading, spacing: 6) {
                Text(battle.domain.label.uppercased())
                    .font(DinizFont.interface(DinizFontSize.caption, weight: .semibold))
                    .dinizTracking(2.4)
                    .foregroundStyle(DinizPalette.textSecondary)
                (Text("Ton œuvre ") + Text(mine?.work.title.isEmpty == false ? (mine?.work.title ?? "") : String(localized: "sans titre")).font(DinizFont.oeuvre(26))
                    + Text(" entre en battle"))
                    .font(DinizFont.interface(24, weight: .bold))
                    .lineLimit(3)
                    .accessibilityAddTraits(.isHeader)
            }
            HStack(alignment: .center, spacing: DinizSpacing.sm) {
                cover(mine, caption: String(localized: "Ton œuvre"))
                Text("contre").font(DinizFont.oeuvre(22)).foregroundStyle(DinizPalette.textSecondary)
                cover(other, caption: String(localized: "Une œuvre de ton niveau"))
            }
            VStack(alignment: .leading, spacing: DinizSpacing.sm) {
                Label(voteLine, systemImage: "clock")
                Label(String(localized: "Une défaite ne s'affiche nulle part. Une victoire s'ajoute à ton profil."), systemImage: "checkmark.shield")
            }
            .font(DinizFont.interface(DinizFontSize.body))
            .padding(DinizSpacing.md)
            .background(RoundedRectangle(cornerRadius: 14).fill(DinizPalette.surfaceRaised))
            VStack(spacing: 4) {
                Button { viewModel.send(.keepAnnounced) } label: {
                    Text("Laisser en battle")
                        .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                        .foregroundStyle(DinizPalette.onPrimary)
                        .frame(maxWidth: .infinity, minHeight: 52)
                        .background(RoundedRectangle(cornerRadius: 14).fill(DinizPalette.textPrimary))
                }
                .buttonStyle(.plain)
                Button { viewModel.send(.withdrawAnnounced) } label: {
                    Text("Retirer cette œuvre")
                        .font(DinizFont.interface(DinizFontSize.bodyLarge))
                        .frame(maxWidth: .infinity, minHeight: 48)
                }
                .buttonStyle(.plain)
                .disabled(viewModel.state.isSending)
            }
        }
        .foregroundStyle(DinizPalette.textPrimary)
        .padding(.horizontal, DinizSpacing.xl)
        .padding(.top, DinizSpacing.xl)
        .padding(.bottom, DinizSpacing.lg)
        .dinizFittedSheet()
    }

    /// « Le vote ouvre dans 58 min, pour 24 h » ; une fois l'heure passée, « Le vote est ouvert ».
    private var voteLine: String {
        guard let left = DuelClock.left(until: battle.voteStartsAt ?? .now) else {
            return String(localized: "Le vote est ouvert, pour 24 h. Les noms restent cachés jusqu'au résultat.")
        }
        return String(localized: "Le vote ouvre dans \(left), pour 24 h. Les noms restent cachés jusqu'au résultat.")
    }

    private func cover(_ entry: BattleEntry?, caption: String) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            Group {
                if let entry { EntryCover(work: entry.work) } else { DinizPalette.surfaceRaised }
            }
            .frame(height: 150)
            .clipShape(RoundedRectangle(cornerRadius: 14))
            Text(caption).font(DinizFont.interface(DinizFontSize.caption, weight: .semibold))
        }
        .frame(maxWidth: .infinity)
    }
}

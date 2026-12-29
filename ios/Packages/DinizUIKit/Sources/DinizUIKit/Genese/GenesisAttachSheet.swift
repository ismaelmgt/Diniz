import SwiftUI
import DinizDomain

/// « Raconter sa naissance » : depuis le panneau de mon œuvre publiée, je choisis la Genèse dont elle est née ; ses
/// fragments s'y attachent pour toujours, et ceux qui suivaient la naissance sont prévenus.
public struct GenesisAttachSheet: View {
    let center: GenesisCenter
    let workID: String
    @Environment(\.dismiss) private var dismiss
    @State private var attaching: String?

    public init(center: GenesisCenter, workID: String) {
        self.center = center
        self.workID = workID
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: DinizSpacing.lg) {
            Text("Raconter sa naissance")
                .font(DinizFont.interface(DinizFontSize.workTitle, weight: .semibold))
            Text("Choisis l'œuvre en cours dont elle est née : ses stories datées s'y accrochent pour toujours, et prouvent que tu la créais avant tout le monde.")
                .font(DinizFont.interface(DinizFontSize.body + 1))
                .foregroundStyle(DinizPalette.textSecondary)
                .fixedSize(horizontal: false, vertical: true)
            if center.openGeneses.isEmpty {
                Text("Aucune œuvre en cours. Publie des stories depuis Messages pendant que tu crées.")
                    .font(DinizFont.interface(DinizFontSize.body))
                    .foregroundStyle(DinizPalette.textMuted)
            }
            ForEach(center.openGeneses) { genesis in
                Button {
                    Task { await attach(genesis) }
                } label: {
                    HStack {
                        Text(genesis.title).font(DinizFont.oeuvre(20))
                        Spacer()
                        if attaching == genesis.id {
                            ProgressView()
                        } else {
                            Text(String(localized: "\(genesis.fragments) stories"))
                                .font(DinizFont.interface(DinizFontSize.body))
                                .foregroundStyle(DinizPalette.textSecondary)
                        }
                    }
                    .padding(DinizSpacing.lg)
                    .frame(minHeight: 52)
                    .background(RoundedRectangle(cornerRadius: 14).fill(DinizPalette.surface))
                    .contentShape(RoundedRectangle(cornerRadius: 14))
                }
                .buttonStyle(.plain)
                .disabled(attaching != nil || genesis.fragments == 0)
            }
            if let message = center.message {
                Text(message)
                    .font(DinizFont.interface(DinizFontSize.body))
                    .foregroundStyle(DinizPalette.textSecondary)
            }
        }
        .foregroundStyle(DinizPalette.textPrimary)
        .padding(.horizontal, DinizSpacing.xl)
        .padding(.vertical, DinizSpacing.xl)
        .frame(maxWidth: .infinity, alignment: .leading)
        .dinizFittedSheet()
        .task {
            center.message = nil
            await center.loadMine()
        }
    }

    private func attach(_ genesis: GenesisSummary) async {
        attaching = genesis.id
        defer { attaching = nil }
        if await center.attach(genesis.id, to: workID) { dismiss() }
    }
}

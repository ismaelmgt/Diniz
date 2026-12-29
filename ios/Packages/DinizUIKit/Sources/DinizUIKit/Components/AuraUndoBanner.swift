import SwiftUI
import DinizDomain

/// Message du don qui vient d'être réglé : « + 3 à Léa M. · Annuler », « Aura reprise · Léa M. », ou l'explication d'un refus.
/// La même pastille propose aussi d'annuler « Pas pour moi » (`WorkSetAsideUndo`) : « Retirée de tes fils · Annuler ».
public struct AuraUndoBanner: View {
    private let session: AuraGiftSession
    private let onlyMessages: Bool
    @Environment(\.dinizSetAside) private var setAside

    /// - Parameter onlyMessages: rien que l'explication d'un échec, sans « Annuler » (les deux œuvres d'un duel côte à côte).
    public init(session: AuraGiftSession, onlyMessages: Bool = false) {
        self.session = session
        self.onlyMessages = onlyMessages
    }

    public var body: some View {
        if onlyMessages {
            if let message = session.message { explanation(message) }
        } else if let setAside, setAside.workID != nil {
            Button { setAside.undo() } label: {
                HStack(spacing: DinizSpacing.md) {
                    Text("Retirée de tes fils")
                        .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                    Text("Annuler")
                        .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                        .underline()
                }
                .pill()
            }
            .buttonStyle(.plain)
            .accessibilityHint("Remet l'œuvre dans tes fils")
        } else if let message = setAside?.message {
            explanation(message)
        } else if let pending = session.pending {
            // Toute la pastille annule : une cible large, facile à atteindre du pouce.
            Button { session.undo() } label: {
                HStack(spacing: DinizSpacing.md) {
                    Text(pending.points == 0 ? String(localized: "Aura reprise · \(pending.creatorName)") : String(localized: "\(pending.points < 0 ? "−" : "+") \(abs(pending.points)) à \(pending.creatorName)"))
                        .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                        // Un nom long se coupe ; « Annuler » reste toujours entier.
                        .lineLimit(1)
                    if pending.points != 0 {
                        Text("· publique")
                            .font(DinizFont.interface(DinizFontSize.body))
                            .opacity(0.7)
                            .fixedSize()
                    }
                    Text("Annuler")
                        .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                        .underline()
                        .fixedSize()
                }
                .pill()
            }
            .buttonStyle(.plain)
            .accessibilityHint("Annule ce réglage : ton don reste comme avant")
        } else if let message = session.message {
            explanation(message)
        }
    }

    private func explanation(_ message: String) -> some View {
        Text(message)
            .font(DinizFont.interface(DinizFontSize.body))
            .multilineTextAlignment(.center)
            .pill()
    }
}

private extension View {
    func pill() -> some View {
        foregroundStyle(.white)
            .padding(.horizontal, DinizSpacing.lg)
            .padding(.vertical, DinizSpacing.sm)
            .background(Capsule().fill(.black.opacity(0.55)))
            .contentShape(Capsule())
            .padding(.horizontal, DinizSpacing.md)
    }
}

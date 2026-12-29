import SwiftUI
import DinizDomain

/// Carte d'œuvre du fil : domaine, titre en serif italique, créateur, aura + et − séparées.
public struct WorkCard: View {
    private let work: Work
    private let onAura: () -> Void

    public init(work: Work, onAura: @escaping () -> Void) {
        self.work = work
        self.onAura = onAura
    }

    public var body: some View {
        HStack(alignment: .center, spacing: DinizSpacing.lg) {
            VStack(alignment: .leading, spacing: DinizSpacing.sm) {
                Text(work.domain.salonLabel.uppercased())
                    .font(DinizFont.interface(DinizFontSize.label, weight: .medium))
                    .dinizTracking(2)
                    .foregroundStyle(DinizPalette.textSecondary)
                Text(work.title)
                    .font(DinizFont.oeuvre(DinizFontSize.title))
                    .foregroundStyle(DinizPalette.textPrimary)
                    .lineLimit(2)
                Text(work.creatorName)
                    .font(DinizFont.interface(DinizFontSize.body))
                    .foregroundStyle(DinizPalette.textSecondary)
                HStack(spacing: DinizSpacing.md) {
                    Text("+ \(work.aura.plus)")
                        .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .bold))
                        .foregroundStyle(DinizPalette.textPrimary)
                    Text("− \(work.aura.minus)")
                        .font(DinizFont.interface(DinizFontSize.body))
                        .foregroundStyle(DinizPalette.textSecondary)
                    if work.aura.contested {
                        Text("CONTESTÉ")
                            .font(DinizFont.interface(DinizFontSize.label, weight: .medium))
                            .dinizTracking(1)
                            .foregroundStyle(DinizPalette.auraText)
                            .padding(.horizontal, DinizSpacing.sm)
                            .padding(.vertical, 3)
                            .overlay(Rectangle().strokeBorder(DinizPalette.aura, lineWidth: 1))
                    }
                }
                .accessibilityElement(children: .combine)
            }
            Spacer(minLength: 0)
            AuraButton(.icon, action: onAura)
        }
        .padding(.vertical, DinizSpacing.lg)
        .overlay(alignment: .bottom) {
            Rectangle().fill(DinizPalette.border).frame(height: 1)
        }
    }
}

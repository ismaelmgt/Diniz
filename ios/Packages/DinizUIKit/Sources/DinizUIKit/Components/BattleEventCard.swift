import SwiftUI
import DinizDomain

/// Style du badge d'une carte d'événement : dégradé aura (battle) ou monochrome (appel à œuvres, palmarès).
public enum EventBadgeStyle: Sendable {
    case aura, plain
}

/// Carte d'événement d'un salon : badge, thème, ligne de détail. Carrousel du salon ; réutilisable en widget.
public struct EventCard: View {
    private let badge: String
    private let style: EventBadgeStyle
    private let theme: String
    private let detail: String

    public init(badge: String, style: EventBadgeStyle, theme: String, detail: String) {
        self.badge = badge
        self.style = style
        self.theme = theme
        self.detail = detail
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: DinizSpacing.sm) {
            HStack(spacing: DinizSpacing.xs) {
                if style == .aura {
                    AuraSparkleShape().fill(.white).frame(width: 10, height: 10)
                }
                Text(badge)
                    .font(DinizFont.interface(DinizFontSize.label, weight: .semibold))
                    .dinizTracking(1)
            }
            .foregroundStyle(style == .aura ? Color.white : DinizPalette.onPrimary)
            .padding(.horizontal, DinizSpacing.sm)
            .padding(.vertical, 4)
            .background {
                if style == .aura {
                    Capsule().fill(LinearGradient(colors: DinizGradient.aubeTexte, startPoint: .leading, endPoint: .trailing))
                } else {
                    Capsule().fill(DinizPalette.textPrimary)
                }
            }
            Spacer(minLength: 0)
            Text(theme)
                .font(DinizFont.interface(DinizFontSize.workTitle, weight: .semibold))
                .foregroundStyle(DinizPalette.textPrimary)
                .lineLimit(2)
            Text(detail)
                .font(DinizFont.interface(DinizFontSize.caption))
                .foregroundStyle(DinizPalette.textSecondary)
                .lineLimit(2)
        }
        .padding(DinizSpacing.lg)
        .frame(width: 220, height: 140, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: DinizRadius.md).fill(DinizPalette.surface))
        .overlay(RoundedRectangle(cornerRadius: DinizRadius.md).strokeBorder(DinizPalette.border, lineWidth: 1))
        .accessibilityElement(children: .combine)
    }
}

/// Battle en cours d'un salon.
public struct BattleEventCard: View {
    private let theme: String
    private let endsAt: Date
    private let creators: Int
    private let works: Int

    public init(theme: String, endsAt: Date, creators: Int, works: Int) {
        self.theme = theme
        self.endsAt = endsAt
        self.creators = creators
        self.works = works
    }

    public var body: some View {
        EventCard(
            badge: String(localized: "BATTLE · \(BattleBanner.remaining(until: endsAt))"),
            style: .aura,
            theme: theme,
            detail: String(localized: "\(creators) créateurs") + " · " + String(localized: "\(works) œuvres")
        )
    }
}

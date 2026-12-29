import SwiftUI
import DinizDomain

/// Bandeau posé sur une participation de battle : thème et temps restant.
public struct BattleBanner: View {
    private let tag: BattleTag

    public init(tag: BattleTag) {
        self.tag = tag
    }

    public var body: some View {
        HStack(spacing: DinizSpacing.sm) {
            AuraSparkleShape().fill(.white).frame(width: 12, height: 12)
            // Un duel de l'arène n'a pas de thème : « BATTLE · 23 H ».
            Text(tag.theme.isEmpty
                 ? "BATTLE · \(BattleBanner.remaining(until: tag.endsAt))"
                 : "BATTLE · \(tag.theme.uppercased()) · \(BattleBanner.remaining(until: tag.endsAt))")
                .font(DinizFont.interface(DinizFontSize.label, weight: .semibold))
                .dinizTracking(1)
                .lineLimit(1)
        }
        .foregroundStyle(.white)
        .padding(.horizontal, DinizSpacing.md)
        .padding(.vertical, 6)
        .background(Capsule().fill(LinearGradient(colors: DinizGradient.aubeTexte, startPoint: .leading, endPoint: .trailing)))
    }

    /// « 31 H », « 45 MIN » ou « CLÔTURÉE ».
    nonisolated public static func remaining(until date: Date, now: Date = .now) -> String {
        let seconds = date.timeIntervalSince(now)
        if seconds <= 0 { return String(localized: "CLÔTURÉE") }
        let hours = Int(seconds / 3600)
        return hours >= 1 ? String(localized: "\(hours) H") : String(localized: "\(max(1, Int(seconds / 60))) MIN")
    }

    /// Pour les durées longues (appels à œuvres) : « 6 J » à partir de 2 jours, sinon comme `remaining`.
    nonisolated public static func remainingDays(until date: Date, now: Date = .now) -> String {
        let days = Int(date.timeIntervalSince(now) / 86_400)
        return days >= 2 ? "\(days) J" : remaining(until: date, now: now)
    }
}

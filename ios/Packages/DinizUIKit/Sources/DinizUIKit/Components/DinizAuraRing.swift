import SwiftUI
import DinizDomain

/// Les paliers d'aura (règle du serveur) : de 1 à 12 dans chaque salon.
public enum DinizAuraScale {
    public static let paliers = 12

    /// Le salon où l'aura est la plus haute (palier, puis chiffre) ; `nil` sans aura.
    public static func best(_ auras: [DomainAura]) -> DomainAura? {
        auras.max { ($0.palier, $0.score) < ($1.palier, $1.score) }
    }
}

/// La photo entourée de l'anneau d'aura : douze crans, un par palier ; les crans atteints en améthyste, les autres en gris.
/// Tous les profils l'ont, avec ou sans aura.
public struct DinizAuraRing: View {
    private let url: URL?
    private let name: String
    private let size: CGFloat
    private let palier: Int

    public init(url: URL?, name: String, size: CGFloat, palier: Int) {
        self.url = url
        self.name = name
        self.size = size
        self.palier = palier
    }

    public var body: some View {
        let stroke = max(2.2, size * 0.045)
        let gap = size * 0.08
        let side = size + 2 * (gap + stroke)
        ZStack {
            ForEach(0..<DinizAuraScale.paliers, id: \.self) { index in
                AuraNotch(index: index, count: DinizAuraScale.paliers, lineWidth: stroke)
                    .stroke(
                        index < palier
                            ? AnyShapeStyle(LinearGradient(colors: DinizGradient.aubeTexte, startPoint: .topLeading, endPoint: .bottomTrailing))
                            : AnyShapeStyle(DinizPalette.border),
                        style: StrokeStyle(lineWidth: stroke, lineCap: .round)
                    )
            }
            DinizAvatar(url: url, name: name, size: size)
        }
        .frame(width: side, height: side)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(palier > 0 ? String(localized: "\(name), palier \(palier) sur \(DinizAuraScale.paliers)") : name)
    }
}

/// Un cran de l'anneau : un arc de cercle, séparé du suivant par un petit vide.
struct AuraNotch: Shape {
    let index: Int
    let count: Int
    let lineWidth: CGFloat

    func path(in rect: CGRect) -> Path {
        let span = 360.0 / Double(count)
        let start = -90 + Double(index) * span + span * 0.14
        let end = start + span * 0.72
        var path = Path()
        path.addArc(
            center: CGPoint(x: rect.midX, y: rect.midY), radius: min(rect.width, rect.height) / 2 - lineWidth / 2,
            startAngle: .degrees(start), endAngle: .degrees(end), clockwise: false
        )
        return path
    }
}

/// L'aura en une ligne, sous l'identifiant : « ✦ 7 en Photo · palier 8 sur 12 », ou « Pas encore d'aura ».
public struct DinizAuraLine: View {
    private let auras: [DomainAura]

    public init(auras: [DomainAura]) {
        self.auras = auras
    }

    public var body: some View {
        let best = DinizAuraScale.best(auras)
        HStack(spacing: 6) {
            AuraSparkleShape()
                .fill(best == nil ? DinizPalette.textMuted : DinizPalette.auraText)
                .frame(width: 11, height: 11)
            Group {
                if let best {
                    Text("\(best.score)").fontWeight(.semibold).foregroundStyle(DinizPalette.textPrimary)
                        + Text(" en \(best.domain.label) · palier \(best.palier) sur \(DinizAuraScale.paliers)")
                } else {
                    Text("Pas encore d'aura")
                }
            }
            .lineLimit(1)
            .minimumScaleFactor(0.85)
            Image(systemName: "chevron.right").font(.system(size: 10, weight: .semibold)).foregroundStyle(DinizPalette.textMuted)
        }
        .font(DinizFont.interface(DinizFontSize.body))
        .foregroundStyle(best == nil ? DinizPalette.textMuted : DinizPalette.textSecondary)
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
        .accessibilityHint("Voir l'aura domaine par domaine")
    }
}

/// Le détail de l'aura, salon par salon : le palier en crans, le chiffre, pairs et public ; et d'où vient l'aura.
public struct DinizAuraSheet: View {
    private let name: String
    private let url: URL?
    private let auras: [DomainAura]
    private let isMine: Bool

    public init(name: String, url: URL?, auras: [DomainAura], isMine: Bool) {
        self.name = name
        self.url = url
        self.auras = auras
        self.isMine = isMine
    }

    public var body: some View {
        let best = DinizAuraScale.best(auras)
        VStack(alignment: .leading, spacing: DinizSpacing.sm) {
            HStack(spacing: DinizSpacing.md) {
                DinizAuraRing(url: url, name: name, size: 44, palier: best?.palier ?? 0)
                VStack(alignment: .leading, spacing: 2) {
                    Text(isMine ? "Mon aura" : "L'aura de \(name)")
                        .font(DinizFont.interface(18, weight: .bold))
                    Text(best.map { "Palier le plus haut : \($0.palier) sur \(DinizAuraScale.paliers), en \($0.domain.label)" } ?? "Pas encore d'aura")
                        .font(DinizFont.interface(DinizFontSize.caption + 1))
                        .foregroundStyle(DinizPalette.textSecondary)
                }
            }
            .padding(.bottom, DinizSpacing.xs)
            ForEach(auras.sorted { ($0.palier, $0.score) > ($1.palier, $1.score) }) { aura in row(aura) }
            Text(explanation)
                .font(DinizFont.interface(DinizFontSize.caption))
                .foregroundStyle(DinizPalette.textMuted)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.top, DinizSpacing.sm)
        }
        .foregroundStyle(DinizPalette.textPrimary)
        .padding(.horizontal, DinizSpacing.xl)
        .padding(.top, DinizSpacing.xl)
        .padding(.bottom, DinizSpacing.lg)
    }

    private var explanation: String {
        let source = isMine ? String(localized: "Ton aura naît des dons reçus sur tes œuvres, domaine par domaine.") : String(localized: "L'aura vient des dons reçus sur ses œuvres, domaine par domaine.")
        let tail = auras.isEmpty && isMine
            ? String(localized: " Choisis un domaine en publiant pour allumer le premier cran.")
            : String(localized: " « Pairs » : l'aura donnée par d'autres créateurs ; « Public » : celle des autres membres.")
        return source + tail
    }

    private func row(_ aura: DomainAura) -> some View {
        HStack(spacing: DinizSpacing.md) {
            Image(systemName: aura.domain.symbolName)
                .font(.system(size: 16))
                .frame(width: 40, height: 40)
                .background(Circle().fill(DinizPalette.surfaceRaised))
            VStack(alignment: .leading, spacing: 6) {
                (Text(aura.domain.label).fontWeight(.semibold)
                    + Text(" · palier \(aura.palier) sur \(DinizAuraScale.paliers)").foregroundStyle(DinizPalette.textSecondary))
                    .font(DinizFont.interface(DinizFontSize.body))
                HStack(spacing: 2) {
                    ForEach(0..<DinizAuraScale.paliers, id: \.self) { index in
                        Capsule()
                            .fill(index < aura.palier ? DinizPalette.auraText : DinizPalette.border)
                            .frame(height: 4)
                    }
                }
                .frame(maxWidth: 180)
                (Text("Pairs ") + Text(aura.peers.lowercased()).fontWeight(.semibold).foregroundStyle(DinizPalette.textPrimary)
                    + Text(" · Public ") + Text(aura.publicLevel.lowercased()).fontWeight(.semibold).foregroundStyle(DinizPalette.textPrimary))
                    .font(DinizFont.interface(DinizFontSize.caption))
                    .foregroundStyle(DinizPalette.textSecondary)
            }
            Spacer(minLength: 0)
            HStack(alignment: .firstTextBaseline, spacing: 4) {
                AuraSparkleShape().fill(DinizPalette.auraText).frame(width: 14, height: 14)
                Text("\(aura.score)").font(DinizFont.oeuvre(30))
            }
        }
        .padding(.vertical, DinizSpacing.sm)
        .overlay(alignment: .bottom) { Rectangle().fill(DinizPalette.border).frame(height: 1) }
        .accessibilityElement(children: .combine)
    }
}

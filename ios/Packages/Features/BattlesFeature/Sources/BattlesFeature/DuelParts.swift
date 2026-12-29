import SwiftUI
import DinizDomain
import DinizUIKit

/// L'habit des gros boutons des duels : plein (Jouer, Créer mon œuvre) ou discret (Partager, Suivre).
struct DuelButtonLabel: View {
    enum Style { case primary, secondary }

    let title: String
    var style: Style = .primary
    var isSending = false

    var body: some View {
        ZStack {
            if isSending {
                ProgressView().tint(foreground)
            } else {
                Text(title).lineLimit(1).minimumScaleFactor(0.7)
            }
        }
        .font(DinizFont.interface(DinizFontSize.bodyLarge + (style == .primary ? 3 : 1), weight: style == .primary ? .bold : .semibold))
        .foregroundStyle(foreground)
        .padding(.horizontal, DinizSpacing.lg)
        .frame(maxWidth: .infinity, minHeight: 56)
        .background(Capsule().fill(style == .primary ? DinizPalette.textPrimary : DinizPalette.surfaceRaised))
        .contentShape(Capsule())
    }

    private var foreground: Color { style == .primary ? DinizPalette.onPrimary : DinizPalette.textPrimary }
}

struct DuelButton: View {
    let title: String
    var style: DuelButtonLabel.Style = .primary
    var isSending = false
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            DuelButtonLabel(title: title, style: style, isSending: isSending)
        }
        .buttonStyle(.plain)
        .disabled(isSending)
    }
}

/// Le « × » des duels, dans un rond noir cerclé du dégradé de l'aura.
struct VersusMark: View {
    var size: CGFloat = 44

    var body: some View {
        Text(verbatim: "×")
            .font(DinizFont.oeuvre(size * 0.6))
            .foregroundStyle(.white)
            .frame(width: size, height: size)
            .background(Circle().fill(.black))
            .overlay(Circle().strokeBorder(Self.ring, lineWidth: 2))
            .accessibilityHidden(true)
    }

    static let ring = LinearGradient(colors: DinizGradient.aube, startPoint: .topLeading, endPoint: .bottomTrailing)
}

/// Un visage du duel : moi (« Toi » cerclé), l'adversaire (sa photo ou ses initiales), ou « ? » tant qu'on le cherche.
struct DuelFace: View {
    enum Who {
        case me
        case opponent(BattlePerson)
        case unknown
    }

    let who: Who
    let size: CGFloat

    var body: some View {
        switch who {
        case .me:
            Text("Toi")
                .font(DinizFont.interface(max(9, size * 0.21), weight: .bold))
                .lineLimit(1)
                .minimumScaleFactor(0.6)
                .padding(.horizontal, size * 0.08)
                .foregroundStyle(DinizPalette.textPrimary)
                .frame(width: size, height: size)
                .background(Circle().fill(DinizPalette.surface))
                .overlay(Circle().strokeBorder(DinizPalette.textPrimary, lineWidth: max(1.5, size / 58)))
        case .opponent(let person):
            DinizAvatar(url: person.avatarURL, name: person.name, size: size)
        case .unknown:
            Text(verbatim: "?")
                .font(DinizFont.interface(size * 0.36, weight: .semibold))
                .foregroundStyle(DinizPalette.textSecondary)
                .frame(width: size, height: size)
                .overlay(Circle().strokeBorder(DinizPalette.textSecondary, style: StrokeStyle(lineWidth: 1.5, dash: [4, 4])))
        }
    }
}

/// La couverture d'une participation, qui remplit son cadre : la photo, ou l'image choisie d'une vidéo (sinon sa
/// première image).
struct EntryCover: View {
    let work: Work

    var body: some View {
        Color.black
            .overlay {
                if work.media.kind == .video {
                    if let poster = work.media.posterURL {
                        DinizCachedImage(url: poster, fills: true)
                            .overlay {
                                Image(systemName: "play.fill")
                                    .font(.system(size: 18, weight: .semibold))
                                    .foregroundStyle(.white)
                                    .shadow(color: .black.opacity(0.5), radius: 4)
                            }
                    } else {
                        VideoThumbnail(url: work.media.thumbnailURL)
                    }
                } else {
                    DinizCachedImage(url: work.media.shownURL, fills: true)
                }
            }
            .clipped()
            // Le toucher reste dans le cadre : l'image remplie déborde (coupée à l'œil seulement) et prendrait sinon
            // les touchers de ce qui est à côté (au vote, le bouton Aura de l'œuvre A, sous l'image de B).
            .contentShape(Rectangle())
            .accessibilityHidden(true)
    }
}

/// Une moitié coupée en biais : la gauche va de 56 % en haut à 44 % en bas, la droite de 57 % à 45 %.
struct DiagonalHalf: Shape {
    let leading: Bool

    func path(in rect: CGRect) -> Path {
        var path = Path()
        let w = rect.width
        if leading {
            path.move(to: CGPoint(x: rect.minX, y: rect.minY))
            path.addLine(to: CGPoint(x: rect.minX + w * 0.56, y: rect.minY))
            path.addLine(to: CGPoint(x: rect.minX + w * 0.44, y: rect.maxY))
            path.addLine(to: CGPoint(x: rect.minX, y: rect.maxY))
        } else {
            path.move(to: CGPoint(x: rect.minX + w * 0.57, y: rect.minY))
            path.addLine(to: CGPoint(x: rect.maxX, y: rect.minY))
            path.addLine(to: CGPoint(x: rect.maxX, y: rect.maxY))
            path.addLine(to: CGPoint(x: rect.minX + w * 0.45, y: rect.maxY))
        }
        path.closeSubpath()
        return path
    }
}

/// Les deux œuvres d'un duel, coupées en biais ; une seule (forfait) prend tout le cadre. `veiled` : l'œuvre qui a perdu,
/// voilée.
struct SplitCovers: View {
    let entries: [BattleEntry]
    var veiled: String?

    var body: some View {
        ZStack {
            Color.black
            if entries.count == 1, let only = entries.first {
                EntryCover(work: only.work)
            } else {
                ForEach(Array(entries.prefix(2).enumerated()), id: \.element.id) { index, entry in
                    EntryCover(work: entry.work)
                        .overlay(Color.black.opacity(entry.id == veiled ? 0.58 : 0))
                        .clipShape(DiagonalHalf(leading: index == 0))
                }
            }
        }
    }
}

/// Une pastille des duels : pleine (on attend quelque chose de moi), discrète, ou aux couleurs de l'aura.
struct DuelPillView: View {
    let pill: DuelPill

    var body: some View {
        Text(pill.text)
            .font(DinizFont.interface(DinizFontSize.caption, weight: pill.tone == .quiet ? .semibold : .bold))
            .lineLimit(1)
            .minimumScaleFactor(0.7)
            .foregroundStyle(foreground)
            .padding(.horizontal, 10)
            .frame(height: 24)
            .background { background }
    }

    private var foreground: Color {
        switch pill.tone {
        case .action: DinizPalette.onPrimary
        case .quiet: DinizPalette.textPrimary
        case .aura: DinizPalette.auraText
        }
    }

    @ViewBuilder
    private var background: some View {
        switch pill.tone {
        case .action: Capsule().fill(DinizPalette.textPrimary)
        case .quiet: Capsule().strokeBorder(DinizPalette.border, lineWidth: 1)
        case .aura: Capsule().fill(DinizPalette.aura.opacity(0.18))
        }
    }
}

/// Petite étiquette espacée en capitales (« À LA UNE », « TES DUELS »).
struct DuelLabel: View {
    let text: String
    var color: Color = DinizPalette.textSecondary

    var body: some View {
        Text(text.uppercased())
            .font(DinizFont.interface(DinizFontSize.label, weight: .semibold))
            .dinizTracking(2)
            .foregroundStyle(color)
            .lineLimit(1)
            .minimumScaleFactor(0.7)
    }
}

/// Un thème en serif sur plusieurs lignes, plus serrées que l'interligne de la police (« Le temps / qui passe »).
/// Un mot trop long pour la largeur rapetisse ; une langue sans espaces tient sur une ligne qui rapetisse.
struct TightTitle: View {
    let text: String
    let size: CGFloat
    var alignment: HorizontalAlignment = .leading

    var body: some View {
        TightLines(lineHeight: size * 0.92, wordSpacing: size * 0.24, centered: alignment == .center) {
            ForEach(Array(text.split(separator: " ").enumerated()), id: \.offset) { _, word in
                Text(word)
                    .font(DinizFont.oeuvre(size))
                    .lineLimit(1)
                    .minimumScaleFactor(0.4)
            }
        }
        // Les mots se suivent dans le sens du thème : « موضوع حر » se lit de droite à gauche, le reste de l'affiche
        // ne bouge pas.
        .dinizParagraph(text)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Text(verbatim: text))
        .accessibilityAddTraits(.isHeader)
    }
}

/// Les mots à la suite, à la ligne quand la largeur manque ; les lignes à `lineHeight` les unes des autres.
private struct TightLines: Layout {
    let lineHeight: CGFloat
    let wordSpacing: CGFloat
    let centered: Bool

    private struct Row {
        var indices: [Int] = []
        var width: CGFloat = 0
    }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let width = proposal.width ?? .infinity
        let rows = rows(subviews, width: width)
        let widest = rows.map(\.width).max() ?? 0
        return CGSize(width: proposal.width ?? widest, height: height(rows.count, subviews))
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        for (line, row) in rows(subviews, width: bounds.width).enumerated() {
            var x = bounds.minX + (centered ? (bounds.width - row.width) / 2 : 0)
            for index in row.indices {
                let size = fitted(subviews[index], width: bounds.width)
                subviews[index].place(
                    at: CGPoint(x: x, y: bounds.minY + CGFloat(line) * lineHeight),
                    anchor: .topLeading,
                    proposal: ProposedViewSize(size)
                )
                x += size.width + wordSpacing
            }
        }
    }

    /// Un mot à sa taille, ou à la largeur disponible s'il la dépasse (il rapetisse).
    private func fitted(_ subview: LayoutSubview, width: CGFloat) -> CGSize {
        let ideal = subview.sizeThatFits(.unspecified)
        guard ideal.width > width else { return ideal }
        return subview.sizeThatFits(ProposedViewSize(width: width, height: ideal.height))
    }

    private func rows(_ subviews: Subviews, width: CGFloat) -> [Row] {
        var rows: [Row] = []
        var current = Row()
        for index in subviews.indices {
            let wordWidth = fitted(subviews[index], width: width).width
            let needed = current.indices.isEmpty ? wordWidth : current.width + wordSpacing + wordWidth
            if needed > width, !current.indices.isEmpty {
                rows.append(current)
                current = Row(indices: [index], width: wordWidth)
            } else {
                current.indices.append(index)
                current.width = needed
            }
        }
        if !current.indices.isEmpty { rows.append(current) }
        return rows
    }

    /// Les lignes serrées, plus la hauteur entière de la dernière (ses jambages).
    private func height(_ count: Int, _ subviews: Subviews) -> CGFloat {
        guard count > 0, let first = subviews.first else { return 0 }
        return CGFloat(count - 1) * lineHeight + first.sizeThatFits(.unspecified).height
    }
}

/// La part de chaque œuvre dans l'aura reçue pendant le vote : la gagnante en dégradé de l'aura.
struct ShareBar: View {
    /// Part de l'œuvre de gauche, de 0 à 1.
    let share: Double

    var body: some View {
        GeometryReader { proxy in
            let usable = max(0, proxy.size.width - 3)
            HStack(spacing: 3) {
                Capsule()
                    .fill(LinearGradient(colors: DinizGradient.aube, startPoint: .leading, endPoint: .trailing))
                    .frame(width: max(10, usable * min(1, max(0, share))))
                Capsule().fill(DinizPalette.surfaceRaised)
            }
        }
        .frame(height: 10)
    }
}

/// Les durées des duels, au format du téléphone.
enum DuelClock {
    /// « 18:24 » : les heures et les minutes jusqu'à `date` (zéro une fois passée).
    static func hoursMinutes(until date: Date, now: Date = .now) -> String {
        let seconds = max(0, date.timeIntervalSince(now))
        return Duration.seconds(seconds).formatted(.time(pattern: .hourMinute(padHourToLength: 2, roundSeconds: .down)))
    }

    /// « 6 h », « 45 min » : le temps qui reste, en une seule unité, arrondi en dessous ; `nil` une fois passé.
    static func left(until date: Date, now: Date = .now) -> String? {
        let seconds = date.timeIntervalSince(now)
        guard seconds > 0 else { return nil }
        let shown = seconds >= 3600 ? (seconds / 3600).rounded(.down) * 3600 : max(60, (seconds / 60).rounded(.down) * 60)
        return Duration.seconds(shown).formatted(.units(allowed: [.hours, .minutes], width: .abbreviated, maximumUnitCount: 1))
    }

    /// Part écoulée d'un duel commencé : 24 h de création puis 24 h de vote.
    static func progress(voteStartsAt: Date, endsAt: Date, now: Date = .now) -> Double {
        let start = voteStartsAt.addingTimeInterval(-endsAt.timeIntervalSince(voteStartsAt))
        let total = endsAt.timeIntervalSince(start)
        guard total > 0 else { return 0 }
        return min(1, max(0, now.timeIntervalSince(start) / total))
    }
}

enum DuelFormat {
    /// « 11e », « 11th » : le rang, à la manière de la langue de l'app.
    static func ordinal(_ rank: Int) -> String {
        NumberFormatter.localizedString(from: NSNumber(value: rank), number: .ordinal)
    }

    /// « + 142 » : l'aura reçue pendant le vote.
    static func points(_ value: Int) -> String {
        value < 0 ? "− \(abs(value))" : "+ \(value)"
    }

    /// « + 3 », « − 1,5 » : l'enjeu d'aura gagné ou perdu.
    static func stake(_ value: Double) -> String {
        let shown = abs(value).formatted(.number.precision(.fractionLength(0...1)))
        return value < 0 ? "− \(shown)" : "+ \(shown)"
    }
}

/// La confirmation d'un duel, en bas de l'écran : ce qui va se passer, puis « oui » ou « annuler ». On n'entre jamais
/// dans un duel (et on n'en sort jamais) d'un seul toucher par erreur.
struct DuelConfirmPanel: View {
    let viewModel: BattlesViewModel
    let pending: DuelPending

    var body: some View {
        VStack(alignment: .leading, spacing: DinizSpacing.md) {
            DuelLabel(text: label)
            Text(title)
                .font(DinizFont.oeuvre(34))
                .foregroundStyle(DinizPalette.textPrimary)
                .lineLimit(3)
                .minimumScaleFactor(0.6)
                .fixedSize(horizontal: false, vertical: true)
            Text(detail)
                .font(DinizFont.interface(DinizFontSize.bodyLarge))
                .foregroundStyle(DinizPalette.textSecondary)
                .fixedSize(horizontal: false, vertical: true)
            VStack(spacing: 10) {
                DuelButton(title: confirm, isSending: viewModel.state.isSending) { viewModel.send(.confirmPending) }
                DuelButton(title: cancel, style: .secondary) { viewModel.send(.cancelPending) }
            }
            .padding(.top, DinizSpacing.sm)
        }
        .padding(.horizontal, DinizSpacing.xl)
        .padding(.top, DinizSpacing.xl)
        .padding(.bottom, DinizSpacing.lg)
    }

    private var theme: String { viewModel.state.home?.theme.theme ?? "" }
    private var salon: String { viewModel.state.domain.label }
    private var opponent: String { viewModel.state.detail?.opponent?.name ?? "" }

    private var label: String {
        switch pending {
        case .play: String(localized: "Jouer · \(salon)")
        case .challenge: String(localized: "Défier · \(salon)")
        case .withdraw: String(localized: "Se désister")
        }
    }

    private var title: String {
        switch pending {
        case .play: theme
        case .challenge(_, let name, let chosen): String(localized: "\(name), sur « \(chosen.isEmpty ? theme : chosen) »")
        case .withdraw: String(localized: "Te désister de ce duel ?")
        }
    }

    private var detail: String {
        switch pending {
        case .play:
            String(localized: "On te trouve un adversaire de ton niveau. Ensuite 24 h pour créer, puis 24 h de vote, sans nom. Tu peux te désister tant que le vote n'a pas commencé.")
        case .challenge(_, let name, _):
            String(localized: "Le duel commence si \(name) accepte, dans les 24 h. Ensuite 24 h pour créer, puis 24 h de vote. Tu peux te désister tant que le vote n'a pas commencé.")
        case .withdraw:
            opponent.isEmpty
                ? String(localized: "Le duel s'annule.")
                : String(localized: "Le duel s'annule. Si \(opponent) a déjà envoyé son œuvre, la victoire lui revient par forfait.")
        }
    }

    private var confirm: String {
        switch pending {
        case .play: String(localized: "Lancer la recherche")
        case .challenge(_, let name, _): String(localized: "Défier \(name)")
        case .withdraw: String(localized: "Me désister")
        }
    }

    private var cancel: String {
        pending == .withdraw ? String(localized: "Rester") : String(localized: "Annuler")
    }
}

import SwiftUI

/// La barre du haut de la création : des mots, jamais de bouton. L'action principale à droite, en gras.
struct StudioBar: View {
    let leading: String
    let title: String
    var trailing: String?
    var trailingEnabled = true
    let onLeading: () -> Void
    var onTrailing: () -> Void = {}

    var body: some View {
        StudioBarLayout {
            Text(leading)
                .font(DinizFont.interface(leading == "‹" ? 22 : DinizFontSize.bodyLarge))
                .foregroundStyle(.white.opacity(0.8))
                .frame(minWidth: 44, minHeight: 44, alignment: .leading)
                .contentShape(Rectangle())
                .onTapGesture(perform: onLeading)
                .accessibilityAddTraits(.isButton)
            Text(title)
                .font(DinizFont.interface(DinizFontSize.bodyLarge + 1, weight: .semibold))
                .foregroundStyle(.white)
                .lineLimit(1)
                .minimumScaleFactor(0.8)
            if let trailing {
                Text(trailing)
                    .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                    .foregroundStyle(.white.opacity(trailingEnabled ? 1 : 0.35))
                    .frame(minWidth: 44, minHeight: 44, alignment: .trailing)
                    .contentShape(Rectangle())
                    .onTapGesture { if trailingEnabled { onTrailing() } }
                    .accessibilityAddTraits(.isButton)
            }
        }
        .padding(.horizontal, DinizSpacing.lg)
        .frame(height: 44)
    }
}

/// Les mots de côté en entier, le titre au centre de l'écran tant qu'il tient ; trop long (le nom d'un morceau), il
/// glisse dans la place qui reste entre les deux, puis se coupe. Il ne passe jamais par-dessus.
private struct StudioBarLayout: Layout {
    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout Void) -> CGSize {
        let ideal = subviews.map { $0.sizeThatFits(.unspecified) }
        return CGSize(
            width: proposal.width ?? ideal.reduce(0) { $0 + $1.width },
            height: ideal.map(\.height).max() ?? 0
        )
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout Void) {
        guard subviews.count >= 2 else { return }
        let left = subviews[0].sizeThatFits(.unspecified).width
        let right = subviews.count > 2 ? subviews[2].sizeThatFits(.unspecified).width : 0
        let start = bounds.minX + left + DinizSpacing.md
        let end = bounds.maxX - right - DinizSpacing.md
        let room = max(0, end - start)
        let title = min(subviews[1].sizeThatFits(.unspecified).width, room)
        let x = min(max(bounds.midX - title / 2, start), max(start, end - title))
        subviews[0].place(at: CGPoint(x: bounds.minX, y: bounds.midY), anchor: .leading, proposal: .unspecified)
        subviews[1].place(
            at: CGPoint(x: x + title / 2, y: bounds.midY), anchor: .center,
            proposal: ProposedViewSize(width: title, height: bounds.height)
        )
        if subviews.count > 2 {
            subviews[2].place(at: CGPoint(x: bounds.maxX, y: bounds.midY), anchor: .trailing, proposal: .unspecified)
        }
    }
}

/// Une barre de lecture qu'on touche ou fait glisser au doigt : la tête de lecture y va (revenir en arrière, avancer).
struct StudioScrubBar: View {
    let value: Double
    let total: Double
    let onScrub: (Double) -> Void

    var body: some View {
        GeometryReader { geo in
            let progress = total > 0 ? min(max(value / total, 0), 1) : 0
            ZStack(alignment: .leading) {
                Capsule().fill(.white.opacity(0.22)).frame(height: 4)
                Capsule().fill(.white).frame(width: geo.size.width * progress, height: 4)
                Circle().fill(.white).frame(width: 14, height: 14).offset(x: geo.size.width * progress - 7)
            }
            .frame(maxHeight: .infinity)
            .contentShape(Rectangle())
            .gesture(
                DragGesture(minimumDistance: 0).onChanged { drag in
                    onScrub(min(max(drag.location.x / max(geo.size.width, 1), 0), 1) * total)
                }
            )
        }
        .frame(height: 30)
        .accessibilityElement()
        .accessibilityLabel("Position de lecture")
        .accessibilityValue("\(studioClock(value)) sur \(studioClock(total))")
        .accessibilityAdjustableAction { direction in
            onScrub(min(max(value + (direction == .increment ? 1 : -1), 0), total))
        }
    }
}

/// Un mot d'une barre du haut (« Annuler », « OK »…) : touchable sur 44 points de haut et au moins 64 de large,
/// pas seulement sur ses lettres.
struct StudioBarWord: View {
    let title: String
    var isBold = false
    var isEnabled = true
    var alignment: Alignment = .center
    let action: () -> Void

    var body: some View {
        Text(title)
            .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: isBold ? .semibold : .regular))
            .foregroundStyle(.white.opacity(isEnabled ? (isBold ? 1 : 0.85) : 0.35))
            .frame(minWidth: 64, minHeight: 44, alignment: alignment)
            .contentShape(Rectangle())
            .onTapGesture { if isEnabled { action() } }
            .accessibilityAddTraits(.isButton)
    }
}

/// Un choix en mots : le choisi en blanc, souligné ; les autres en retrait.
struct StudioWords<Value: Hashable>: View {
    let options: [Value]
    @Binding var selection: Value
    let label: (Value) -> String
    var size: CGFloat = DinizFontSize.bodyLarge
    var spacing: CGFloat = 22
    var underlineRow = true

    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: spacing) {
                ForEach(options, id: \.self) { option in
                    let isOn = option == selection
                    Text(label(option))
                        .font(DinizFont.interface(size, weight: isOn ? .semibold : .regular))
                        .foregroundStyle(.white.opacity(isOn ? 1 : 0.55))
                        .padding(.vertical, 8)
                        .overlay(alignment: .bottom) {
                            if isOn { Rectangle().fill(.white).frame(height: 2) }
                        }
                        .contentShape(Rectangle())
                        .onTapGesture { withAnimation(.easeOut(duration: 0.18)) { selection = option } }
                        .accessibilityAddTraits(isOn ? [.isButton, .isSelected] : .isButton)
                }
            }
        }
        .overlay(alignment: .bottom) {
            if underlineRow { Rectangle().fill(.white.opacity(0.12)).frame(height: 1) }
        }
    }
}

/// Un intitulé de section, en petites capitales espacées.
struct StudioLabel: View {
    let text: String
    var body: some View {
        Text(text.uppercased())
            .font(DinizFont.interface(DinizFontSize.label, weight: .medium))
            .dinizTracking(1.6)
            .foregroundStyle(.white.opacity(0.45))
    }
}

/// Où en est l'envoi d'un original : un anneau qui se remplit ; une coche quand il est reçu ; un point d'exclamation
/// sur un rond rouge quand il a échoué pour de bon (il ne repartira pas : il faut le remplacer).
struct StudioRing: View {
    let progress: Double
    var size: CGFloat = 16
    var isFailed = false

    var body: some View {
        ZStack {
            if isFailed {
                Circle().fill(DinizPalette.live)
                Image(systemName: "exclamationmark")
                    .font(.system(size: size * 0.55, weight: .heavy))
                    .foregroundStyle(DinizPalette.onLive)
            } else if progress >= 1 {
                Circle().fill(.white)
                Image(systemName: "checkmark")
                    .font(.system(size: size * 0.5, weight: .bold))
                    .foregroundStyle(.black)
            } else {
                Circle().fill(.black.opacity(0.55))
                Circle().stroke(.white.opacity(0.35), lineWidth: 2)
                Circle()
                    .trim(from: 0, to: max(progress, 0.02))
                    .stroke(.white, style: StrokeStyle(lineWidth: 2, lineCap: .round))
                    .rotationEffect(.degrees(-90))
            }
        }
        .frame(width: size, height: size)
        .accessibilityLabel(
            isFailed ? String(localized: "Envoi échoué") : progress >= 1 ? String(localized: "Envoyé") : String(localized: "Envoi \(Int(progress * 100)) %")
        )
    }
}

/// Un curseur fin : la part remplie en blanc, une pastille ; la valeur à droite.
struct StudioSlider: View {
    let title: String
    @Binding var value: Double
    var range: ClosedRange<Double> = 0...100
    var format: (Double) -> String = { "\(Int($0.rounded()))" }

    var body: some View {
        HStack(spacing: 14) {
            Text(title)
                .font(DinizFont.interface(DinizFontSize.body))
                .foregroundStyle(.white.opacity(0.7))
            GeometryReader { geo in
                let fraction = (value - range.lowerBound) / (range.upperBound - range.lowerBound)
                ZStack(alignment: .leading) {
                    Capsule().fill(.white.opacity(0.2)).frame(height: 2)
                    Capsule().fill(.white).frame(width: geo.size.width * fraction, height: 2)
                    Circle().fill(.white)
                        .frame(width: 16, height: 16)
                        .shadow(color: .black.opacity(0.5), radius: 2, y: 1)
                        .offset(x: geo.size.width * fraction - 8)
                }
                .frame(maxHeight: .infinity)
                .contentShape(Rectangle())
                .gesture(DragGesture(minimumDistance: 0).onChanged { drag in
                    let f = min(max(drag.location.x / geo.size.width, 0), 1)
                    value = range.lowerBound + f * (range.upperBound - range.lowerBound)
                })
            }
            .frame(height: 24)
            Text(format(value))
                .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                .foregroundStyle(.white)
                .frame(width: 36, alignment: .trailing)
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(title)
        .accessibilityValue(format(value))
        .accessibilityAdjustableAction { direction in
            let step = (range.upperBound - range.lowerBound) / 20
            value = min(max(value + (direction == .increment ? step : -step), range.lowerBound), range.upperBound)
        }
    }
}

/// Une règle centrée sur zéro : la valeur au-dessus, le trait plein du zéro jusqu'à elle ; on la fait glisser.
struct StudioRuler: View {
    @Binding var value: Double
    var range: ClosedRange<Double> = -100...100
    var unit = ""
    @State private var start: Double?

    var body: some View {
        VStack(spacing: 8) {
            Text(label)
                .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                .foregroundStyle(.white)
                .monospacedDigit()
            GeometryReader { geo in
                let width = geo.size.width
                let fraction = (value - range.lowerBound) / (range.upperBound - range.lowerBound)
                let zero = (0 - range.lowerBound) / (range.upperBound - range.lowerBound)
                ZStack(alignment: .leading) {
                    ForEach(0..<41, id: \.self) { k in
                        Rectangle()
                            .fill(.white.opacity(k == 20 ? 1 : (k % 5 == 0 ? 0.45 : 0.25)))
                            .frame(width: 1, height: k % 5 == 0 ? 14 : 8)
                            .offset(x: width * CGFloat(k) / 40, y: k % 5 == 0 ? 0 : 3)
                    }
                    Rectangle().fill(.white)
                        .frame(width: abs(fraction - zero) * width, height: 2)
                        .offset(x: min(fraction, zero) * width, y: 6)
                    Capsule().fill(.white)
                        .frame(width: 2, height: 22)
                        .offset(x: fraction * width - 1, y: -3)
                }
                // Les graduations sont décalées : sans largeur explicite, la règle ne ferait qu'un point de large.
                .frame(width: width, height: 16, alignment: .topLeading)
                .contentShape(Rectangle().inset(by: -12))
                .gesture(DragGesture(minimumDistance: 0)
                    .onChanged { drag in
                        let base = start ?? value
                        if start == nil { start = value }
                        let span = range.upperBound - range.lowerBound
                        let next = base + drag.translation.width / width * span
                        value = min(max(next.rounded(), range.lowerBound), range.upperBound)
                    }
                    .onEnded { _ in start = nil })
                .onTapGesture(count: 2) { value = 0 }
            }
            .frame(height: 16)
        }
        .padding(.horizontal, 22)
        .accessibilityElement(children: .ignore)
        .accessibilityValue(label)
        .accessibilityAdjustableAction { direction in
            value = min(max(value + (direction == .increment ? 5 : -5), range.lowerBound), range.upperBound)
        }
    }

    private var label: String {
        let rounded = Int(value.rounded())
        let sign = rounded > 0 ? "+" : (rounded < 0 ? "−" : "")
        return "\(sign)\(abs(rounded))\(unit)"
    }
}

/// Une ligne d'option : l'intitulé, le détail en retrait, un chevron. Toute la ligne se touche.
struct StudioRow: View {
    let title: String
    let detail: String
    var leading: AnyView? = nil
    let action: () -> Void

    var body: some View {
        HStack(spacing: 10) {
            if let leading { leading }
            Text(title)
                .font(DinizFont.interface(DinizFontSize.bodyLarge - 0.5))
                .foregroundStyle(.white)
                .lineLimit(2)
                .truncationMode(.middle)
            Spacer(minLength: DinizSpacing.md)
            Text(detail)
                .font(DinizFont.interface(DinizFontSize.body))
                .foregroundStyle(.white.opacity(0.55))
                .lineLimit(1)
            Image(systemName: "chevron.right")
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(.white.opacity(0.4))
        }
        .padding(.horizontal, DinizSpacing.lg)
        .padding(.vertical, 12)
        .overlay(alignment: .top) { Rectangle().fill(.white.opacity(0.08)).frame(height: 1) }
        .contentShape(Rectangle())
        .onTapGesture(perform: action)
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isButton)
    }
}

/// Une action en mot : blanche et grasse quand elle est la principale, en retrait sinon.
struct StudioAction: View {
    let title: String
    var systemImage: String?
    var isPrimary = false
    let action: () -> Void

    var body: some View {
        HStack(spacing: 6) {
            if let systemImage { Image(systemName: systemImage).font(.system(size: 14, weight: .medium)) }
            Text(title).font(DinizFont.interface(DinizFontSize.body, weight: isPrimary ? .semibold : .regular))
        }
        .foregroundStyle(.white.opacity(isPrimary ? 1 : 0.75))
        .frame(minHeight: 36)
        .contentShape(Rectangle())
        .onTapGesture(perform: action)
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isButton)
    }
}

/// Des mots qui passent à la ligne : tous visibles d'un coup d'œil, sans défilement.
struct StudioFlow: Layout {
    var spacing: CGFloat = 18
    var lineSpacing: CGFloat = 2

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let width = proposal.width ?? .infinity
        var x: CGFloat = 0, y: CGFloat = 0, line: CGFloat = 0, widest: CGFloat = 0
        for view in subviews {
            let size = view.sizeThatFits(.unspecified)
            if x > 0, x + size.width > width {
                y += line + lineSpacing
                x = 0
                line = 0
            }
            x += size.width + spacing
            widest = max(widest, x - spacing)
            line = max(line, size.height)
        }
        return CGSize(width: proposal.width ?? widest, height: y + line)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var x = bounds.minX, y = bounds.minY, line: CGFloat = 0
        for view in subviews {
            let size = view.sizeThatFits(.unspecified)
            if x > bounds.minX, x + size.width > bounds.maxX {
                y += line + lineSpacing
                x = bounds.minX
                line = 0
            }
            view.place(at: CGPoint(x: x, y: y), proposal: ProposedViewSize(size))
            x += size.width + spacing
            line = max(line, size.height)
        }
    }
}

/// Un choix en mots qui passent à la ligne ; `optional` : toucher le mot choisi le retire.
struct StudioWordsWrap<Value: Hashable>: View {
    let options: [Value]
    let selection: Value?
    let label: (Value) -> String
    var optional = false
    let onSelect: (Value?) -> Void

    var body: some View {
        StudioFlow {
            ForEach(options, id: \.self) { option in
                let isOn = option == selection
                Text(label(option))
                    .font(DinizFont.interface(DinizFontSize.body + 1, weight: isOn ? .semibold : .regular))
                    .foregroundStyle(.white.opacity(isOn ? 1 : 0.55))
                    .padding(.vertical, 7)
                    .overlay(alignment: .bottom) { if isOn { Rectangle().fill(.white).frame(height: 1.5) } }
                    .contentShape(Rectangle())
                    .onTapGesture { onSelect(isOn && optional ? nil : option) }
                    .accessibilityAddTraits(isOn ? [.isButton, .isSelected] : .isButton)
            }
        }
    }
}

/// Une vignette du carrousel qu'on déplace : laquelle, et de combien le doigt l'a portée.
struct StudioReorder {
    var dragged: UUID?
    var offset: CGFloat = 0

    /// La place qu'elle prendrait si on la lâchait maintenant.
    func target(in ids: [UUID], step: CGFloat) -> Int? {
        guard let dragged, let from = ids.firstIndex(of: dragged) else { return nil }
        return min(max(from + Int((offset / step).rounded()), 0), ids.count - 1)
    }

    /// Les autres vignettes s'écartent pour lui laisser la place.
    func shift(_ index: Int, in ids: [UUID], step: CGFloat) -> CGFloat {
        guard let dragged, let from = ids.firstIndex(of: dragged), let to = target(in: ids, step: step) else { return 0 }
        if ids[index] == dragged { return offset }
        if from < to, index > from, index <= to { return -step }
        if to < from, index >= to, index < from { return step }
        return 0
    }
}

extension View {
    /// Un appui long soulève la vignette ; glissée, elle change de place (`step` : sa largeur et son écart).
    func studioReorderable(
        index: Int, ids: [UUID], step: CGFloat, state: Binding<StudioReorder>, onMove: @escaping (Int, Int) -> Void
    ) -> some View {
        let id = ids[index]
        let isDragged = state.wrappedValue.dragged == id
        return scaleEffect(isDragged ? 1.15 : 1)
            .shadow(color: .black.opacity(isDragged ? 0.6 : 0), radius: 6)
            .offset(x: state.wrappedValue.shift(index, in: ids, step: step))
            .zIndex(isDragged ? 1 : 0)
            .animation(.snappy(duration: 0.2), value: state.wrappedValue.target(in: ids, step: step))
            .gesture(
                LongPressGesture(minimumDuration: 0.25)
                    .sequenced(before: DragGesture(minimumDistance: 0))
                    .onChanged { value in
                        guard case .second(true, let drag) = value else { return }
                        if state.wrappedValue.dragged == nil { state.wrappedValue.dragged = id }
                        state.wrappedValue.offset = drag?.translation.width ?? 0
                    }
                    .onEnded { _ in
                        let target = state.wrappedValue.target(in: ids, step: step)
                        var instant = Transaction()
                        instant.disablesAnimations = true
                        withTransaction(instant) {
                            if let target, let from = ids.firstIndex(of: id), target != from { onMove(from, target) }
                            state.wrappedValue = StudioReorder()
                        }
                    },
                including: ids.count > 1 ? .all : .subviews
            )
            .accessibilityHint(ids.count > 1 ? "Maintiens, puis glisse pour changer sa place" : "")
            .accessibilityAction(named: "Avancer d'une place") { onMove(index, max(index - 1, 0)) }
            .accessibilityAction(named: "Reculer d'une place") { onMove(index, min(index + 1, ids.count - 1)) }
    }
}


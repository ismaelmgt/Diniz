import SwiftUI

/// La place d'un élément posé sur une image : son centre (en proportion du cadre), sa taille (largeur d'un élément,
/// taille des lettres d'un texte, en proportion de la largeur) et son angle (en degrés, dans le sens des aiguilles).
struct StudioPlacement: Equatable {
    var x: Double
    var y: Double
    var scale: Double
    var rotation: Double
}

/// Ce que montre l'aperçu pendant un geste : les repères du centre, la corbeille, l'angle.
struct StudioDragFeedback: Equatable {
    var isDragging = false
    var overTrash = false
    var centeredX = false
    var centeredY = false
    var angle: Double?
}

/// Le nom de l'espace de l'aperçu, où se mesurent les gestes (indépendant de l'angle de l'élément).
enum StudioCanvasSpace {
    static let name = "studio-canvas"
}

/// Un élément qu'on manipule au doigt, comme dans une story : le glisser (il s'aimante au centre, une corbeille
/// apparaît en bas pour le jeter), le pincer, le tourner à deux doigts. Choisi, il porte un cadre : le rond du haut
/// le tourne, le coin du bas l'agrandit, la croix le retire. Le geste ne change rien avant d'être fini : la place
/// finale part d'un coup (`onCommit`), une seule trace dans « Annuler ».
struct StudioManipulable<Content: View>: View {
    let placement: StudioPlacement
    /// Le cadre de l'image dans l'aperçu.
    let rect: CGRect
    /// La taille de l'aperçu entier (la corbeille est en bas).
    let canvas: CGSize
    let isSelected: Bool
    let scaleRange: ClosedRange<Double>
    var snaps = true
    /// Le cadre et ses poignées autour de l'élément choisi ; `false` : aucun (un texte de story).
    var showsFrame = true
    /// Un toucher modifie tout de suite, sans choisir d'abord.
    var tapEdits = false
    /// Pincer et tourner sur l'élément lui-même ; `false` : un pincement ailleurs s'en charge (`StudioTextPinch`).
    var pinches = true
    @Binding var feedback: StudioDragFeedback
    let onSelect: () -> Void
    let onTapSelected: () -> Void
    let onCommit: (StudioPlacement) -> Void
    let onDelete: () -> Void
    /// L'élément droit, à cette taille (l'angle est appliqué autour).
    @ViewBuilder let content: (Double) -> Content

    @State private var live: StudioPlacement?
    @State private var grab: StudioPlacement?
    @State private var reach: CGFloat = 1

    var body: some View {
        let shown = live ?? placement
        content(shown.scale)
            .overlay { if isSelected, showsFrame { frame } }
            // Sans cadre, une marge autour pour l'attraper et le pincer plus facilement.
            .padding(showsFrame ? 0 : 12)
            .contentShape(Rectangle())
            .rotationEffect(.degrees(shown.rotation))
            .position(x: rect.minX + shown.x * rect.width, y: rect.minY + shown.y * rect.height)
            .onTapGesture { isSelected || tapEdits ? onTapSelected() : onSelect() }
            .gesture(move)
            .simultaneousGesture(pinchAndTurn, including: pinches ? .all : .subviews)
            .accessibilityAddTraits(.isButton)
            .accessibilityHint(isSelected || tapEdits ? String(localized: "Touche pour modifier ; glisse pour déplacer") : String(localized: "Touche pour choisir"))
            .accessibilityAction(named: "Retirer") { onDelete() }
    }

    private var centre: CGPoint {
        let shown = live ?? placement
        return CGPoint(x: rect.minX + shown.x * rect.width, y: rect.minY + shown.y * rect.height)
    }

    // MARK: - Le cadre et ses poignées

    private var frame: some View {
        RoundedRectangle(cornerRadius: 4)
            .strokeBorder(.white.opacity(0.95), lineWidth: 1.5)
            .padding(-8)
            .overlay(alignment: .topLeading) {
                handle(symbol: "xmark", filled: true)
                    .offset(x: -20, y: -20)
                    .onTapGesture(perform: onDelete)
                    .accessibilityLabel("Retirer")
            }
            .overlay(alignment: .bottomTrailing) {
                handle(symbol: "arrow.up.left.and.arrow.down.right", filled: false)
                    .offset(x: 20, y: 20)
                    .gesture(resize)
                    .accessibilityLabel("Agrandir ou réduire")
            }
            .overlay(alignment: .top) {
                VStack(spacing: 0) {
                    handle(symbol: "arrow.clockwise", filled: false).gesture(turnKnob)
                    Rectangle().fill(.white).frame(width: 1.5, height: 12)
                }
                .offset(y: -48)
                .accessibilityLabel("Tourner")
            }
    }

    private func handle(symbol: String, filled: Bool) -> some View {
        Image(systemName: symbol)
            .font(.system(size: 10, weight: .bold))
            .foregroundStyle(filled ? Color(dinizHex: 0x0A0A0B) : .white)
            .frame(width: 24, height: 24)
            .background(Circle().fill(filled ? Color.white : Color(dinizHex: 0x0A0A0B)))
            .overlay(Circle().strokeBorder(.white, lineWidth: 1.5))
            .contentShape(Circle().inset(by: -10))
    }

    // MARK: - Les gestes

    private func begin() {
        guard grab == nil else { return }
        grab = placement
        if !isSelected { onSelect() }
    }

    private func finish(delete: Bool = false) {
        let final = live
        live = nil
        grab = nil
        feedback = StudioDragFeedback()
        if delete { onDelete() } else if let final, final != placement { onCommit(final) }
    }

    private var move: some Gesture {
        DragGesture(minimumDistance: 2, coordinateSpace: .named(StudioCanvasSpace.name))
            .onChanged { value in
                begin()
                guard let start = grab else { return }
                var x = start.x + value.translation.width / max(rect.width, 1)
                var y = start.y + value.translation.height / max(rect.height, 1)
                let centeredX = snaps && abs(x - 0.5) < 0.015
                let centeredY = snaps && abs(y - 0.5) < 0.015
                if centeredX { x = 0.5 }
                if centeredY { y = 0.5 }
                var next = live ?? start
                next.x = min(max(x, 0), 1)
                next.y = min(max(y, 0), 1)
                live = next
                feedback = StudioDragFeedback(
                    isDragging: true, overTrash: isOverTrash(value.location), centeredX: centeredX, centeredY: centeredY
                )
            }
            .onEnded { _ in finish(delete: feedback.overTrash) }
    }

    private var pinchAndTurn: some Gesture {
        SimultaneousGesture(MagnifyGesture(), RotateGesture())
            .onChanged { value in
                begin()
                guard let start = grab else { return }
                var next = live ?? start
                if let pinch = value.first { next.scale = clamp(start.scale * pinch.magnification) }
                if let turn = value.second { next.rotation = snapped(start.rotation + turn.rotation.degrees) }
                live = next
                feedback.angle = next.rotation
            }
            .onEnded { _ in finish() }
    }

    /// Le coin du bas : la taille suit la distance au centre.
    private var resize: some Gesture {
        DragGesture(minimumDistance: 0, coordinateSpace: .named(StudioCanvasSpace.name))
            .onChanged { value in
                if grab == nil {
                    begin()
                    reach = max(distance(value.startLocation, centre), 1)
                }
                guard let start = grab else { return }
                var next = live ?? start
                next.scale = clamp(start.scale * distance(value.location, centre) / reach)
                live = next
            }
            .onEnded { _ in finish() }
    }

    /// Le rond du haut : l'angle suit le doigt autour du centre.
    private var turnKnob: some Gesture {
        DragGesture(minimumDistance: 0, coordinateSpace: .named(StudioCanvasSpace.name))
            .onChanged { value in
                begin()
                guard let start = grab else { return }
                let c = centre
                let degrees = atan2(value.location.y - c.y, value.location.x - c.x) * 180 / .pi + 90
                var next = live ?? start
                next.rotation = snapped(degrees)
                live = next
                feedback.angle = next.rotation
            }
            .onEnded { _ in finish() }
    }

    private func clamp(_ scale: Double) -> Double { min(max(scale, scaleRange.lowerBound), scaleRange.upperBound) }

    /// Entre −180° et 180°, aimanté à 0°, 90°, 180° quand on en passe tout près.
    private func snapped(_ degrees: Double) -> Double {
        var value = degrees.truncatingRemainder(dividingBy: 360)
        if value > 180 { value -= 360 }
        if value < -180 { value += 360 }
        guard snaps else { return value }
        for target in [-180.0, -90, 0, 90, 180] where abs(value - target) < 4 { return target }
        return value
    }

    private func distance(_ a: CGPoint, _ b: CGPoint) -> CGFloat { hypot(a.x - b.x, a.y - b.y) }

    private func isOverTrash(_ point: CGPoint) -> Bool {
        distance(point, StudioDragOverlay.trashCentre(in: canvas)) < 44
    }
}

/// Par-dessus l'aperçu pendant un geste : les repères du centre, l'angle, et la corbeille en bas.
struct StudioDragOverlay: View {
    let feedback: StudioDragFeedback
    let rect: CGRect
    let canvas: CGSize

    static func trashCentre(in canvas: CGSize) -> CGPoint { CGPoint(x: canvas.width / 2, y: canvas.height - 40) }

    var body: some View {
        ZStack {
            if feedback.centeredX {
                Rectangle().fill(.white.opacity(0.9)).frame(width: 1, height: rect.height).position(x: rect.midX, y: rect.midY)
            }
            if feedback.centeredY {
                Rectangle().fill(.white.opacity(0.9)).frame(width: rect.width, height: 1).position(x: rect.midX, y: rect.midY)
            }
            if let angle = feedback.angle {
                Text("\(angle.formatted(.number.precision(.fractionLength(0))))°")
                    .font(DinizFont.interface(DinizFontSize.caption, weight: .semibold))
                    .monospacedDigit()
                    .foregroundStyle(Color(dinizHex: 0x0A0A0B))
                    .padding(.horizontal, 8)
                    .padding(.vertical, 3)
                    .background(Capsule().fill(.white))
                    .position(x: canvas.width / 2, y: 22)
            }
            if feedback.isDragging {
                Image(systemName: "trash")
                    .font(.system(size: feedback.overTrash ? 20 : 16, weight: .semibold))
                    .foregroundStyle(feedback.overTrash ? Color(dinizHex: 0x0A0A0B) : .white)
                    .frame(width: feedback.overTrash ? 56 : 44, height: feedback.overTrash ? 56 : 44)
                    .background(Circle().fill(feedback.overTrash ? Color.white : Color.black.opacity(0.45)))
                    .overlay(Circle().strokeBorder(.white, lineWidth: 1.5))
                    .position(Self.trashCentre(in: canvas))
                    .animation(.spring(duration: 0.2), value: feedback.overTrash)
                    .accessibilityLabel("Corbeille")
            }
        }
        .allowsHitTesting(false)
        .sensoryFeedback(.impact(weight: .medium), trigger: feedback.overTrash) { _, new in new }
        .sensoryFeedback(.selection, trigger: feedback.centeredX || feedback.centeredY) { _, new in new }
    }
}

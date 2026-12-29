import SwiftUI
import UIKit

/// Un glissé horizontal posé dans ce qui défile à la verticale (une ligne qu'on écarte, une page qu'on referme) :
/// le geste d'iOS, qui ne démarre que sur un mouvement franchement horizontal dans le bon sens, et laisse toujours le
/// défilement se faire à côté. Un `DragGesture` SwiftUI posé dans une liste bloquait le défilement quand le doigt
/// partait de lui.
public struct DinizHorizontalPan: UIGestureRecognizerRepresentable {
    public enum Direction: Sendable { case left, right }

    private let direction: Direction
    private let sparing: CGRect
    private let changed: (CGFloat) -> Void
    private let ended: (CGFloat, CGFloat) -> Void

    /// - Parameters:
    ///   - direction: le sens physique du glissé (il ne se retourne pas avec la langue).
    ///   - sparing: une zone (repère de la fenêtre) où le glissé ne démarre pas, parce qu'elle défile elle-même.
    ///   - changed: la distance parcourue dans ce sens.
    ///   - ended: au lâcher, cette distance et celle où le doigt allait (lancé) ; (0, 0) si le geste est annulé.
    public init(
        direction: Direction, sparing: CGRect = .null, changed: @escaping (CGFloat) -> Void,
        ended: @escaping (CGFloat, CGFloat) -> Void
    ) {
        self.direction = direction
        self.sparing = sparing
        self.changed = changed
        self.ended = ended
    }

    public func makeCoordinator(converter: CoordinateSpaceConverter) -> Coordinator { Coordinator(direction: direction) }

    public func makeUIGestureRecognizer(context: Context) -> UIPanGestureRecognizer {
        let pan = UIPanGestureRecognizer()
        pan.delegate = context.coordinator
        context.coordinator.sparing = sparing
        return pan
    }

    public func updateUIGestureRecognizer(_ pan: UIPanGestureRecognizer, context: Context) {
        context.coordinator.sparing = sparing
    }

    public func handleUIGestureRecognizerAction(_ pan: UIPanGestureRecognizer, context: Context) {
        let sign: CGFloat = direction == .right ? 1 : -1
        let moved = pan.translation(in: pan.view).x * sign
        switch pan.state {
        case .began, .changed:
            changed(max(0, moved))
        case .ended:
            ended(max(0, moved), moved + pan.velocity(in: pan.view).x * sign * 0.25)
        case .cancelled, .failed:
            ended(0, 0)
        default:
            break
        }
    }

    public final class Coordinator: NSObject, UIGestureRecognizerDelegate {
        let direction: Direction
        var sparing: CGRect = .null

        init(direction: Direction) {
            self.direction = direction
        }

        /// Seulement un mouvement surtout horizontal, dans le bon sens, hors de la zone épargnée : sinon le
        /// défilement l'a tout entier.
        public func gestureRecognizerShouldBegin(_ gestureRecognizer: UIGestureRecognizer) -> Bool {
            guard let pan = gestureRecognizer as? UIPanGestureRecognizer else { return false }
            if !sparing.isNull, sparing.contains(pan.location(in: nil)) { return false }
            let velocity = pan.velocity(in: pan.view)
            let towards = direction == .right ? velocity.x : -velocity.x
            return towards > 0 && abs(velocity.x) > abs(velocity.y) * 1.5
        }

        /// Le défilement n'attend jamais ce glissé.
        public func gestureRecognizer(
            _ gestureRecognizer: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer
        ) -> Bool {
            true
        }
    }
}

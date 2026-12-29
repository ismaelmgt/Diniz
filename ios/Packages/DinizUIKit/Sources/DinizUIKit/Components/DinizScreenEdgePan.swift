import SwiftUI
import UIKit

/// Le glissé depuis un bord de l'écran, confié au geste d'iOS fait pour ça (celui du retour d'une navigation) : il
/// passe avant les défilements posés dessous (fil vertical, carrousels de photos), qui attendent qu'il ait échoué.
/// Une bande SwiftUI transparente au-dessus du fil ne recevait plus le geste sur iPhone en iOS 27.
@available(iOS 18, *)
public struct DinizScreenEdgePan: UIGestureRecognizerRepresentable {
    private let edge: UIRectEdge
    private let isEnabled: Bool
    private let changed: (CGFloat) -> Void
    private let ended: (CGFloat, CGFloat) -> Void

    /// - Parameters:
    ///   - edge: `.left` ou `.right`, le bord physique de l'écran (il ne se retourne pas avec la langue).
    ///   - changed: la distance parcourue depuis le bord, vers l'intérieur de l'écran.
    ///   - ended: au lâcher, cette distance et celle où le doigt allait (lancé) ; (0, 0) si le geste est annulé.
    public init(
        edge: UIRectEdge, isEnabled: Bool = true, changed: @escaping (CGFloat) -> Void,
        ended: @escaping (CGFloat, CGFloat) -> Void
    ) {
        self.edge = edge
        self.isEnabled = isEnabled
        self.changed = changed
        self.ended = ended
    }

    public func makeCoordinator(converter: CoordinateSpaceConverter) -> Coordinator { Coordinator() }

    public func makeUIGestureRecognizer(context: Context) -> UIScreenEdgePanGestureRecognizer {
        let pan = UIScreenEdgePanGestureRecognizer()
        pan.edges = edge
        pan.delegate = context.coordinator
        pan.isEnabled = isEnabled
        return pan
    }

    public func updateUIGestureRecognizer(_ pan: UIScreenEdgePanGestureRecognizer, context: Context) {
        pan.isEnabled = isEnabled
    }

    public func handleUIGestureRecognizerAction(_ pan: UIScreenEdgePanGestureRecognizer, context: Context) {
        let inward: CGFloat = edge == .right ? -1 : 1
        let moved = pan.translation(in: pan.view).x * inward
        switch pan.state {
        case .began, .changed:
            changed(max(0, moved))
        case .ended:
            ended(moved, moved + pan.velocity(in: pan.view).x * inward * 0.25)
        case .cancelled, .failed:
            ended(0, 0)
        default:
            break
        }
    }

    public final class Coordinator: NSObject, UIGestureRecognizerDelegate {
        /// Les défilements attendent que le glissé depuis le bord ait échoué.
        public func gestureRecognizer(
            _ gestureRecognizer: UIGestureRecognizer, shouldBeRequiredToFailBy other: UIGestureRecognizer
        ) -> Bool {
            other.view is UIScrollView
        }
    }
}

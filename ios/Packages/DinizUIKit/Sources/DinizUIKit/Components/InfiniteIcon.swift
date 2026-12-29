import SwiftUI
import UIKit

/// Le signe de l'Infinite : un infini d'un seul trait, ses deux boucles entières ; au croisement du centre, un des
/// deux passages s'interrompt (deux bouts coupés, pas quatre), comme s'il passait sous l'autre. Aussi large que les
/// autres icônes de la barre.
public struct InfiniteShape: Shape {
    /// L'interruption au centre, de part et d'autre du croisement, en radians de la courbe.
    private static let gap = 0.3

    public init() {}

    public func path(in rect: CGRect) -> Path {
        // Lemniscate de Bernoulli, étirée en hauteur pour garder des boucles rondes à cette largeur.
        let a = rect.width / 2
        let lift = rect.height / (a * 0.71)
        func point(_ t: Double) -> CGPoint {
            let d = 1 + sin(t) * sin(t)
            return CGPoint(x: rect.midX + a * cos(t) / d, y: rect.midY + a * sin(t) * cos(t) / d * lift)
        }
        // Un seul trait, qui part juste après le croisement du bas et y revient juste avant : l'autre passage, lui,
        // traverse le centre sans s'arrêter.
        let start = 1.5 * .pi + Self.gap
        let end = 1.5 * .pi + 2 * .pi - Self.gap
        var path = Path()
        path.move(to: point(start))
        for step in 1...120 {
            path.addLine(to: point(start + (end - start) * Double(step) / 120))
        }
        return path
    }
}

public enum InfiniteIcon {
    /// Les icônes déjà dessinées, par taille : la barre redemande la sienne à chaque rendu, elle n'est dessinée
    /// qu'une fois (en noir, teinte de modèle : la couleur vient de la barre).
    @MainActor private static var drawn: [String: UIImage] = [:]

    /// L'icône de l'onglet Infinite, teintée par la barre comme les symboles du système.
    @MainActor
    public static func tabImage(width: CGFloat = 29, lineWidth: CGFloat = 2.1) -> UIImage {
        let key = "\(width)-\(lineWidth)"
        if let image = drawn[key] { return image }
        let image = render(width: width, lineWidth: lineWidth)
        if image.size != .zero { drawn[key] = image }  // un dessin raté se refait au rendu suivant
        return image
    }

    @MainActor
    private static func render(width: CGFloat, lineWidth: CGFloat) -> UIImage {
        let height = width * 0.52
        let renderer = ImageRenderer(
            content: InfiniteShape()
                .stroke(.black, style: StrokeStyle(lineWidth: lineWidth, lineCap: .round, lineJoin: .round))
                .frame(width: width - lineWidth, height: height - lineWidth)
                .frame(width: width, height: height)
        )
        renderer.scale = 3
        return (renderer.uiImage ?? UIImage()).withRenderingMode(.alwaysTemplate)
    }
}

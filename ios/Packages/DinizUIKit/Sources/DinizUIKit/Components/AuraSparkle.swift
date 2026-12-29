import SwiftUI
import UIKit

/// Le petit logo aura : étoile à quatre branches. Même tracé sur iOS et Android.
public struct AuraSparkleShape: Shape {
    public init() {}

    public func path(in rect: CGRect) -> Path {
        let c = CGPoint(x: rect.midX, y: rect.midY)
        let r = min(rect.width, rect.height) / 2
        let k = r * 0.28 * 0.3
        var p = Path()
        p.move(to: CGPoint(x: c.x, y: c.y - r))
        p.addQuadCurve(to: CGPoint(x: c.x + r, y: c.y), control: CGPoint(x: c.x + k, y: c.y - k))
        p.addQuadCurve(to: CGPoint(x: c.x, y: c.y + r), control: CGPoint(x: c.x + k, y: c.y + k))
        p.addQuadCurve(to: CGPoint(x: c.x - r, y: c.y), control: CGPoint(x: c.x - k, y: c.y + k))
        p.addQuadCurve(to: CGPoint(x: c.x, y: c.y - r), control: CGPoint(x: c.x - k, y: c.y - k))
        p.closeSubpath()
        return p
    }
}

public enum AuraSparkle {
    /// Bulle de l'onglet Battles : rond en dégradé Aube, étoile blanche. Rendue en couleurs d'origine.
    @MainActor
    public static func tabBubble(size: CGFloat = 34) -> UIImage {
        let renderer = ImageRenderer(
            content: ZStack {
                Circle()
                    .fill(LinearGradient(colors: DinizGradient.aube, startPoint: .topLeading, endPoint: .bottomTrailing))
                AuraSparkleShape()
                    .fill(.white)
                    .frame(width: size * 0.46, height: size * 0.46)
            }
            .frame(width: size, height: size)
        )
        renderer.scale = 3
        return (renderer.uiImage ?? UIImage()).withRenderingMode(.alwaysOriginal)
    }
}

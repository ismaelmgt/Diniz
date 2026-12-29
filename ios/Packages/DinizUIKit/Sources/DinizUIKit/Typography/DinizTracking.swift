import SwiftUI

/// L'espacement des lettres des titres (« S T U D I O », grands titres resserrés), sauf dans une écriture de droite à
/// gauche : en arabe, les lettres se lient, et les écarter casse les liaisons (« الــورشــة »).
private struct DinizTracking: ViewModifier {
    @Environment(\.layoutDirection) private var direction
    let value: CGFloat

    func body(content: Content) -> some View {
        // La langue compte aussi : une pièce fixe (page d'une œuvre) reste de gauche à droite, ses textes arabes non.
        content.tracking(direction == .rightToLeft || DinizLanguage.isRightToLeft ? 0 : value)
    }
}

public extension View {
    /// `tracking(_:)`, sans effet dans une écriture de droite à gauche (arabe, hébreu).
    func dinizTracking(_ value: CGFloat) -> some View {
        modifier(DinizTracking(value: value))
    }
}

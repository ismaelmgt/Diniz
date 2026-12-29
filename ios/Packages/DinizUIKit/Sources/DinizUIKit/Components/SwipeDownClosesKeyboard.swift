import SwiftUI
import UIKit

/// Un glissé vers le bas referme le clavier, n'importe où dans la vue, même hors d'un défilement (l'en-tête d'une
/// feuille). Tant que le clavier est ouvert, ce glissé ne referme pas la feuille : ce qu'on vient d'écrire reste.
private struct SwipeDownClosesKeyboard: ViewModifier {
    @State private var keyboardUp = false

    func body(content: Content) -> some View {
        content
            .simultaneousGesture(
                DragGesture(minimumDistance: 12).onChanged { drag in
                    guard keyboardUp, drag.translation.height > 24, abs(drag.translation.width) < drag.translation.height
                    else { return }
                    UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
                }
            )
            .interactiveDismissDisabled(keyboardUp)
            .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillShowNotification)) { _ in
                keyboardUp = true
            }
            .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillHideNotification)) { _ in
                keyboardUp = false
            }
    }
}

public extension View {
    /// Un glissé vers le bas referme le clavier partout dans la vue (pour une feuille dont l'en-tête a un champ texte).
    func dinizSwipeDownClosesKeyboard() -> some View {
        modifier(SwipeDownClosesKeyboard())
    }
}

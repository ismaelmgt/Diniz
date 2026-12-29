import SwiftUI
import UIKit

/// Une ligne qu'on retire d'un glissé vers la droite (dans toutes les langues : de droite à gauche, rien ne bouge) :
/// la corbeille apparaît derrière elle et, lâchée assez loin, `onRemove` est appelé puis la ligne revient à sa place
/// (à l'appelant de la retirer, ou de demander confirmation). Un glissé surtout vertical laisse défiler la liste.
/// La boîte de la messagerie s'en sert (l'activité du Profil passe par la liste d'iOS et ses `swipeActions`).
///
/// `onOpen` (toucher) et `onLongPress` sont facultatifs : sans eux, les boutons de la ligne restent seuls à répondre.
public struct DinizSwipeToRemove<Content: View>: View {
    private let onOpen: (() -> Void)?
    private let onLongPress: (() -> Void)?
    private let onRemove: () -> Void
    private let content: Content
    @State private var offset: CGFloat = 0
    /// Distance à partir de laquelle lâcher retire la ligne.
    private let threshold: CGFloat = 96

    public init(
        onOpen: (() -> Void)? = nil,
        onLongPress: (() -> Void)? = nil,
        onRemove: @escaping () -> Void,
        @ViewBuilder content: () -> Content
    ) {
        self.onOpen = onOpen
        self.onLongPress = onLongPress
        self.onRemove = onRemove
        self.content = content()
    }

    public var body: some View {
        content
            // Fond plein : la corbeille, derrière, n'apparaît que là où la ligne s'est écartée.
            .background(DinizPalette.background)
            .contentShape(Rectangle())
            .modifier(RowGestures(onOpen: onOpen, onLongPress: onLongPress))
            .offset(x: offset)
            .background(alignment: .leading) {
                if offset > 0 {
                    DinizPalette.live
                        .overlay(alignment: .leading) {
                            Image(systemName: "trash")
                                .font(.system(size: 20, weight: .semibold))
                                .foregroundStyle(.white)
                                .scaleEffect(offset > threshold ? 1.15 : 1)
                                .padding(.leading, DinizSpacing.xl)
                                .animation(.snappy(duration: 0.15), value: offset > threshold)
                        }
                        .frame(width: offset)
                        .accessibilityHidden(true)
                }
            }
            // Le glissé vers la droite ne démarre que s'il est franchement horizontal : la liste défile librement, même
            // quand le doigt part d'une ligne. Annulé, la ligne revient à sa place.
            .gesture(DinizHorizontalPan(direction: .right) { distance in
                let wasPast = offset > threshold
                offset = distance
                if (offset > threshold) != wasPast { UIImpactFeedbackGenerator(style: .light).impactOccurred() }
            } ended: { distance, _ in
                let confirm = distance > threshold
                withAnimation(.snappy(duration: 0.25)) { offset = 0 }
                if confirm { onRemove() }
            })
    }
}

/// Toucher pour ouvrir, appui long : seulement quand la ligne en a (un simple toucher, qui cède dès que le doigt glisse).
private struct RowGestures: ViewModifier {
    let onOpen: (() -> Void)?
    let onLongPress: (() -> Void)?

    func body(content: Content) -> some View {
        if let onOpen, let onLongPress {
            // L'appui long passe à côté du défilement (`onLongPressGesture` le bloquait quand le doigt partait de la
            // ligne) : la liste défile, et tenir le doigt immobile déclenche quand même l'appui long.
            content
                .onTapGesture(perform: onOpen)
                .simultaneousGesture(
                    LongPressGesture(minimumDuration: 0.4).onEnded { _ in
                        UIImpactFeedbackGenerator(style: .medium).impactOccurred()
                        onLongPress()
                    }
                )
                .accessibilityAddTraits(.isButton)
        } else if let onOpen {
            content
                .onTapGesture(perform: onOpen)
                .accessibilityAddTraits(.isButton)
        } else {
            content
        }
    }
}

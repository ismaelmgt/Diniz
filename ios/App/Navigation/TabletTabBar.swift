import SwiftUI
import DinizUIKit

/// Sur iPad, la barre d'onglets de l'iPhone en capsule flottante, centrée en bas : les mêmes icônes en trait, sans texte
/// (les noms restent lus par les lecteurs d'écran et s'affichent au survol du pointeur), plus la messagerie, qui a sa
/// place à elle sur un grand écran. Les œuvres passent dessous, comme sous la barre de l'iPhone.
struct TabletTabBar: View {
    struct Item: Identifiable {
        let id: String
        let label: String
        let image: Image
        /// Un point discret : quelque chose attend (un message non lu, une demande).
        var hasNews = false
    }

    let items: [Item]
    let selection: String
    let onSelect: (String) -> Void

    var body: some View {
        HStack(spacing: 4) {
            ForEach(items) { item in
                button(item)
            }
        }
        .padding(6)
        .glassEffect(.regular, in: Capsule())
    }

    private func button(_ item: Item) -> some View {
        let isSelected = item.id == selection
        return Button { onSelect(item.id) } label: {
            item.image
                .font(.system(size: 22, weight: .regular))
                .environment(\.symbolVariants, .none)
                .frame(width: Self.itemWidth, height: Self.itemHeight)
                // L'onglet affiché : un fond discret, comme la barre de l'iPhone.
                .background {
                    if isSelected { Capsule().fill(DinizPalette.textPrimary.opacity(0.1)) }
                }
                .overlay(alignment: .topTrailing) {
                    if item.hasNews {
                        Circle().fill(DinizPalette.aura).frame(width: 8, height: 8).padding(.top, 10).padding(.trailing, 18)
                    }
                }
                .contentShape(Capsule())
        }
        .buttonStyle(.plain)
        .hoverEffect(.highlight)
        .help(item.label)
        .accessibilityLabel(item.label)
        .accessibilityAddTraits(isSelected ? [.isSelected, .isButton] : .isButton)
    }

    private static let itemWidth: CGFloat = 76
    private static let itemHeight: CGFloat = 52
    /// La hauteur de la capsule : celle de ses onglets et de sa marge.
    static let height: CGFloat = itemHeight + 12
    /// L'écart entre la capsule et le bas de l'écran (au-dessus de la barre d'accueil) : le reste de la place gardée.
    static let bottomGap: CGFloat = DinizTablet.tabBarClearance - height
}

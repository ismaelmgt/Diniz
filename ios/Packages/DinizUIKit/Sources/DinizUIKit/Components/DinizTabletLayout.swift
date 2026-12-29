import SwiftUI

/// Les mesures de la mise en page tablette (iPad, ou toute fenêtre de largeur « regular ») : sur iPhone, aucune ne
/// s'applique, tout passe par la taille horizontale.
public enum DinizTablet {
    /// La colonne de lecture d'une liste, d'un réglage, d'un texte : au-delà, les lignes deviennent trop longues.
    public static let readingWidth: CGFloat = 720
    /// La colonne d'une page riche (profil, salon, projets) : plus large que la lecture, mais jamais d'un bord à l'autre
    /// d'un écran de 13 pouces.
    public static let pageWidth: CGFloat = 1_000
    /// La colonne d'un formulaire ou d'un écran d'accueil (boutons, champs) : des boutons à taille de main.
    public static let formWidth: CGFloat = 540
    /// La colonne de côté (la boîte des messages, un profil ouvert à côté de ce qu'on regardait).
    public static let sideWidth: CGFloat = 400
    /// À partir de cette largeur de fenêtre, un profil visité s'ouvre en colonne à côté au lieu de recouvrir l'écran.
    public static let sideBySideMinWidth: CGFloat = 1_000
    /// La scène d'une œuvre en plein écran (fil, Infinite) : au plus 3 de large pour 4 de haut, centrée, le noir autour.
    public static let stageRatio: CGFloat = 3 / 4
    /// La place gardée en bas pour la capsule d'onglets de l'iPad (sa hauteur et son écart au bord).
    public static let tabBarClearance: CGFloat = 72
}

public extension View {
    /// iPad : le contenu se centre dans une colonne de largeur `maxWidth`, le fond restant d'un bord à l'autre.
    /// iPhone (taille horizontale compacte) : rien ne change.
    func dinizTabletColumn(_ maxWidth: CGFloat = DinizTablet.readingWidth) -> some View {
        modifier(DinizTabletColumn(maxWidth: maxWidth))
    }

    /// iPad : une œuvre en plein écran (fil, Infinite) se pose sur une scène au format portrait, centrée sur du noir,
    /// au lieu d'être étirée et rognée sur toute la largeur d'un écran en paysage. iPhone : rien ne change.
    /// - Parameter background: ce qui entoure la scène (le noir des œuvres, le fond du studio).
    func dinizTabletStage(background: Color = .black) -> some View {
        modifier(DinizTabletStage(background: background))
    }
}

private struct DinizTabletColumn: ViewModifier {
    let maxWidth: CGFloat
    @Environment(\.horizontalSizeClass) private var sizeClass
    /// La largeur offerte : à peine plus large que la colonne, on la prend toute plutôt que de laisser deux bandes
    /// étroites sur les côtés.
    @State private var available: CGFloat = 0

    func body(content: Content) -> some View {
        if sizeClass == .regular {
            content
                .frame(maxWidth: available > maxWidth * Self.slack ? maxWidth : .infinity)
                .frame(maxWidth: .infinity)
                .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { available = $0 }
        } else {
            content
        }
    }

    /// Au-delà de 20 % de plus que la colonne, les marges valent la peine ; en deçà, elles gênent.
    private static let slack: CGFloat = 1.2
}

private struct DinizTabletStage: ViewModifier {
    let background: Color
    @Environment(\.horizontalSizeClass) private var sizeClass

    func body(content: Content) -> some View {
        if sizeClass == .regular {
            GeometryReader { proxy in
                // La hauteur de toute la fenêtre (les œuvres passent sous la barre d'état) donne la largeur de la scène.
                let height = proxy.size.height + proxy.safeAreaInsets.top + proxy.safeAreaInsets.bottom
                let width = min(proxy.size.width, (height * DinizTablet.stageRatio).rounded())
                content
                    .frame(width: width)
                    .frame(maxWidth: .infinity)
            }
            .background(background.ignoresSafeArea())
        } else {
            content
        }
    }
}

/// iPad : la capsule d'onglets se retire quand un écran le demande (une conversation, un duel), comme la barre
/// d'onglets de l'iPhone. Les écrans s'inscrivent à leur apparition et se retirent à leur disparition.
@MainActor
@Observable
public final class DinizTabBarVisibility {
    private var hiders: Set<UUID> = []

    public init() {}

    /// Vrai tant qu'au moins un écran à l'écran demande à cacher la capsule.
    public var isHidden: Bool { !hiders.isEmpty }

    func hide(_ id: UUID) { hiders.insert(id) }
    func show(_ id: UUID) { hiders.remove(id) }
}

public extension EnvironmentValues {
    @Entry var dinizTabBarVisibility: DinizTabBarVisibility?
}

public extension View {
    /// Cache la barre d'onglets tant que l'écran est affiché : celle du système (iPhone), et la capsule de l'iPad.
    func dinizHidesTabBar() -> some View {
        modifier(DinizHidesTabBar(isHidden: true))
    }

    /// Cache la barre d'onglets tant que `hidden` est vrai (une œuvre ouverte en grand), la rend sinon.
    func dinizHidesTabBar(_ hidden: Bool) -> some View {
        modifier(DinizHidesTabBar(isHidden: hidden))
    }
}

private struct DinizHidesTabBar: ViewModifier {
    let isHidden: Bool
    @Environment(\.dinizTabBarVisibility) private var visibility
    @State private var id = UUID()

    func body(content: Content) -> some View {
        content
            .toolbar(isHidden ? .hidden : .visible, for: .tabBar)
            .onAppear { if isHidden { visibility?.hide(id) } }
            .onChange(of: isHidden) { _, hidden in if hidden { visibility?.hide(id) } else { visibility?.show(id) } }
            .onDisappear { visibility?.show(id) }
    }
}

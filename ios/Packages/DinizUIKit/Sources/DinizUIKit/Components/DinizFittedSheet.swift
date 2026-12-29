import SwiftUI

/// Feuille à la hauteur de son contenu, fixe : elle ne monte pas plus haut que nécessaire et ne se tire pas vers le haut.
/// Plus haute que l'écran, elle s'ouvre à mi-hauteur : le contenu défile, et on peut la tirer jusqu'en haut.
private struct DinizFittedSheet: ViewModifier {
    @State private var contentHeight: CGFloat = 0
    @State private var bottomInset: CGFloat = 0
    /// Hauteur affichée : la feuille y passe dès que le contenu est mesuré (et suit ses changements).
    @State private var detent: PresentationDetent = .height(320)
    @State private var detents: Set<PresentationDetent> = [.height(320)]
    /// Contenu plus haut que l'écran : mi-hauteur ou plein écran, au choix de qui la tire.
    @State private var isTall = false
    /// Hauteur qu'une feuille peut prendre dans sa fenêtre : la fenêtre, moins la zone sûre du haut et l'écart laissé
    /// au-dessus. Relue quand la fenêtre change de taille.
    @State private var maxHeight: CGFloat = .infinity

    /// Hauteur du contenu dans le panneau iPad : mesurée à part, l'une ne doit jamais servir à l'autre.
    @State private var panelHeight: CGFloat = 0

    @Environment(\.horizontalSizeClass) private var sizeClass
    /// La fenêtre de l'iPad est-elle large ? Une feuille s'y dit « étroite » dès qu'elle est ouverte (elle fait la largeur
    /// d'un formulaire) : c'est la fenêtre qui décide, et ce que la feuille savait en s'ouvrant tant qu'on ne l'a pas lue.
    @State private var isWindowWide: Bool?
    @State private var opening = Opening()

    /// Le panneau centré, à la hauteur de son contenu, n'existe que sur iPad : sur un iPhone Duo ouvert, large lui aussi,
    /// le système l'étire sur toute la hauteur. La feuille du téléphone y est la bonne.
    private var isTablet: Bool {
        UIDevice.current.userInterfaceIdiom == .pad && (isWindowWide ?? opening.isWide(sizeClass))
    }

    /// La taille lue au tout premier affichage, avant que la feuille se dise étroite : gardée hors de l'état observé,
    /// pour que le panneau ne passe jamais, même un instant, par la feuille du téléphone.
    private final class Opening {
        private var wide: Bool?

        func isWide(_ now: UserInterfaceSizeClass?) -> Bool {
            if let wide { return wide }
            wide = now == .regular
            return now == .regular
        }
    }

    func body(content: Content) -> some View {
        Group {
            if isTablet { tablet(content) } else { phone(content) }
        }
        .background(DinizWindowReader { window in
            maxHeight = window.bounds.height - window.safeAreaInsets.top - 10
            isWindowWide = window.traitCollection.horizontalSizeClass == .regular
            fit()
        })
    }

    /// iPad : un panneau au centre de l'écran, de la largeur d'un formulaire, à la hauteur de son contenu (il défile
    /// s'il est plus haut que l'écran).
    private func tablet(_ content: Content) -> some View {
        ScrollView {
            content
                .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { panelHeight = $0 }
        }
        .frame(idealHeight: panelHeight > 0 ? panelHeight.rounded(.up) : nil)
        .scrollBounceBehavior(.basedOnSize)
        .presentationSizing(.form.fitted(horizontal: false, vertical: true))
        .presentationDragIndicator(.hidden)
        .presentationBackground(DinizPalette.background)
    }

    private func phone(_ content: Content) -> some View {
        ScrollView {
            content
                .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { height in
                    contentHeight = height
                    fit()
                }
        }
        .scrollBounceBehavior(.basedOnSize)
        .onGeometryChange(for: CGFloat.self) { $0.safeAreaInsets.bottom } action: { inset in
            bottomInset = inset
            fit()
        }
        .presentationDetents(detents, selection: $detent)
        .presentationContentInteraction(.scrolls)
        .presentationDragIndicator(.visible)
        .presentationBackground(DinizPalette.background)
    }

    private func fit() {
        guard contentHeight > 0 else { return }
        // La feuille s'arrête au-dessus de la barre d'accueil : son contenu n'a pas à réserver cette place une seconde
        // fois (sinon un grand vide reste sous le dernier bouton).
        let height = contentHeight.rounded(.up)
        if height > maxHeight {
            // Plus haute que l'écran : elle s'ouvre à mi-hauteur, le contenu défile ; tirée, elle monte en grand.
            guard !isTall else { return }
            isTall = true
            detents = [.medium, .large]
            detent = .medium
        } else {
            isTall = false
            detents = [.height(height)]
            detent = .height(height)
        }
    }
}

public extension View {
    /// Présente la vue dans une feuille à la hauteur de son contenu (fiche d'une œuvre, panneau Enregistrer…).
    func dinizFittedSheet() -> some View {
        modifier(DinizFittedSheet())
    }
}

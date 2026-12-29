import CoreText
import SwiftUI
import UIKit

/// Polices de la charte (Inter Tight, Instrument Serif), embarquées dans ce package : les deux seules de l'app.
public enum DinizFont {
    /// Ce que dessine UIKit (titres des barres de navigation, choix segmentés) passe lui aussi en Inter Tight, au lieu
    /// de la police du système. À appeler une fois, au lancement, après `registerFonts()`.
    public static func styleSystemText() {
        // La pastille d'un onglet (les non-lus de Messages) : aux couleurs de l'aura, comme dans la boîte, pas le rouge
        // du système.
        let tabBar = UITabBarAppearance()
        for layout in [tabBar.stackedLayoutAppearance, tabBar.inlineLayoutAppearance, tabBar.compactInlineLayoutAppearance] {
            for state in [layout.normal, layout.selected] {
                state.badgeBackgroundColor = UIColor(DinizPalette.aura)
                state.badgeTextAttributes = [.foregroundColor: UIColor(DinizPalette.onAura)]
            }
        }
        UITabBar.appearance().standardAppearance = tabBar
        UITabBar.appearance().scrollEdgeAppearance = tabBar
        guard let title = UIFont(name: Weight.semibold.postScriptName, size: 17),
              let large = UIFont(name: Weight.bold.postScriptName, size: 34),
              let segment = UIFont(name: Weight.medium.postScriptName, size: 13),
              let segmentOn = UIFont(name: Weight.semibold.postScriptName, size: 13) else { return }
        let bar = UINavigationBar.appearance()
        bar.titleTextAttributes = [.font: title]
        bar.largeTitleTextAttributes = [.font: large]
        let segmented = UISegmentedControl.appearance()
        segmented.setTitleTextAttributes([.font: segment], for: .normal)
        segmented.setTitleTextAttributes([.font: segmentOn], for: .selected)
    }

    /// Enregistre les polices du package. À appeler une fois, au lancement de l'app.
    public static func registerFonts() {
        guard let urls = Bundle.module.urls(forResourcesWithExtension: "ttf", subdirectory: "Fonts") else { return }
        for url in urls {
            CTFontManagerRegisterFontsForURL(url as CFURL, .process, nil)
        }
    }

    /// Interface, chiffres, titres d'écran — Inter Tight.
    public static func interface(_ size: CGFloat, weight: Weight = .regular) -> Font {
        .custom(weight.postScriptName, size: size)
    }

    /// Titres d'œuvres uniquement — Instrument Serif italique.
    public static func oeuvre(_ size: CGFloat) -> Font {
        .custom("InstrumentSerif-Italic", size: size)
    }

    public enum Weight: Sendable {
        case regular, medium, semibold, bold

        var postScriptName: String {
            switch self {
            case .regular: "InterTight-Regular"
            case .medium: "InterTight-Medium"
            case .semibold: "InterTight-SemiBold"
            case .bold: "InterTight-Bold"
            }
        }
    }
}

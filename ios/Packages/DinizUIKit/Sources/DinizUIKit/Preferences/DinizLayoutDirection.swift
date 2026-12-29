import SwiftUI
import UIKit

public extension DinizLanguage {
    /// Vrai quand l'interface est dans une langue écrite de droite à gauche (arabe, hébreu…).
    static var isRightToLeft: Bool {
        Locale.Language(identifier: current).characterDirection == .rightToLeft
    }

    /// L'alignement d'un texte de plusieurs lignes écrit dans la langue de l'app : ses lignes partent du bord où la
    /// langue commence (à droite en arabe), sans que rien ne bouge autour.
    static var readingAlignment: TextAlignment {
        isRightToLeft ? .trailing : .leading
    }

    /// Le sens de lecture d'un texte d'après ses lettres (la première lettre qui a un sens) : un nom latin se lit de
    /// gauche à droite dans l'app en arabe, une bio en arabe de droite à gauche dans l'app en français. Sans lettre
    /// (chiffres, emojis), le sens de la langue de l'app.
    static func readingDirection(of text: String) -> LayoutDirection {
        for scalar in text.unicodeScalars where scalar.properties.isAlphabetic {
            return rightToLeftScripts.contains(where: { $0.contains(scalar.value) }) ? .rightToLeft : .leftToRight
        }
        return isRightToLeft ? .rightToLeft : .leftToRight
    }

    /// Les écritures de droite à gauche : hébreu, arabe, syriaque, thâna, n'ko, et leurs formes de présentation.
    private static let rightToLeftScripts: [ClosedRange<UInt32>] = [
        0x0590...0x08FF, 0xFB1D...0xFDFF, 0xFE70...0xFEFF, 0x10800...0x10FFF, 0x1E800...0x1EFFF,
    ]

    /// UIKit garde le sens du français (barre de navigation, flèche et glissé de retour, feuilles, listes) : de droite à
    /// gauche, l'app se déclare de gauche à droite. À appeler une fois au lancement, avant la première fenêtre ;
    /// `dinizAppLayout()` fait le reste côté SwiftUI.
    static func fixUIKitLayoutDirection() {
        guard isRightToLeft else { return }
        UserDefaults.standard.register(defaults: ["NSForceLeftToRightWritingDirection": true, "AppleTextDirection": false])
    }

    /// L'alignement des lignes d'un texte de l'artiste dans sa propre case : du côté où le texte commence.
    static func readingAlignment(of text: String) -> TextAlignment {
        readingDirection(of: text) == .rightToLeft ? .trailing : .leading
    }
}

/// La règle de DINIZ dans les langues de droite à gauche (arabe, hébreu, persan, ourdou) : rien ne bouge, seule
/// l'écriture se lit dans son sens. La disposition est celle du français partout ; un paragraphe arabe s'aligne à
/// droite dans sa case, et ce qu'on tape dans un champ part de la droite.
public extension View {
    /// La racine de l'app : disposition de gauche à droite ; les textes de plusieurs lignes et les champs partent du
    /// bord où la langue de l'app commence.
    func dinizAppLayout() -> some View {
        environment(\.layoutDirection, .leftToRight)
            .multilineTextAlignment(DinizLanguage.readingAlignment)
            .background(FixedWindowDirection().frame(width: 0, height: 0).accessibilityHidden(true))
    }

    /// Une pièce qui ne se retourne jamais, même posée dans un paragraphe (une bande de temps, des codes latins).
    func dinizFixedLayout() -> some View {
        environment(\.layoutDirection, .leftToRight)
    }

    /// Un paragraphe de l'artiste (bio, légende, message, texte d'une page) : il s'aligne du côté où son texte
    /// commence, quelle que soit la langue de l'app. Rien ne bouge autour ; à poser sur le bloc qui prend la largeur.
    func dinizParagraph(_ text: String) -> some View {
        environment(\.layoutDirection, DinizLanguage.readingDirection(of: text))
            .multilineTextAlignment(.leading)
    }
}

/// Fixe le sens de toute la scène (sa fenêtre, ses feuilles, ses listes, sa pile de navigation) dès que la racine de
/// l'app y entre : sans elle, UIKit retournerait ce que SwiftUI ne retourne plus.
private struct FixedWindowDirection: UIViewRepresentable {
    func makeUIView(context: Context) -> Probe { Probe() }
    func updateUIView(_ uiView: Probe, context: Context) {}

    final class Probe: UIView {
        override func didMoveToWindow() {
            super.didMoveToWindow()
            window?.windowScene?.traitOverrides.layoutDirection = .leftToRight
        }
    }
}

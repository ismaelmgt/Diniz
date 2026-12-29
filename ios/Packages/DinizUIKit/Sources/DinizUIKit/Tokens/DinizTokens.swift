// Fichier généré par tools/gen_tokens.py depuis design/tokens.json — ne pas modifier.

import SwiftUI
import UIKit

public enum DinizPalette {
    /// Fond d'écran
    public static let background = Color(dinizLight: 0xFAFAF9, dark: 0x0A0A0B)
    /// Zones posées sur le fond
    public static let surface = Color(dinizLight: 0xFFFFFF, dark: 0x141416)
    /// Contrôles sélectionnés discrets (segments)
    public static let surfaceRaised = Color(dinizLight: 0xECECE8, dark: 0x1F1F23)
    /// Filets fins, contours des filtres
    public static let border = Color(dinizLight: 0xE4E4E0, dark: 0x2A2A2F)
    /// Texte principal, boutons pleins, filtre actif
    public static let textPrimary = Color(dinizLight: 0x0A0A0B, dark: 0xF4F4F5)
    /// Texte courant secondaire, étiquettes
    public static let textSecondary = Color(dinizLight: 0x52525B, dark: 0xA1A1AA)
    /// Métadonnées
    public static let textMuted = Color(dinizLight: 0x6B6B73, dark: 0x71717A)
    /// Texte sur bouton plein textPrimary
    public static let onPrimary = Color(dinizLight: 0xFAFAF9, dark: 0x0A0A0B)
    /// Seule couleur de marque de l'interface : bouton et signal d'aura
    public static let aura = Color(dinizLight: 0x5B3FD1, dark: 0x9B7BFF)
    /// Aura en texte : tendance, badge contesté
    public static let auraText = Color(dinizLight: 0x5B3FD1, dark: 0xB8A4FF)
    /// Aura en texte posée sur une œuvre (voile sombre) : tendance du jour
    public static let auraTextOnMedia = Color(dinizLight: 0xB8A4FF, dark: 0xB8A4FF)
    /// Texte et icône sur fond aura
    public static let onAura = Color(dinizLight: 0xFFFFFF, dark: 0x0A0A0B)
    /// Badge Direct
    public static let live = Color(dinizLight: 0xA32D2D, dark: 0xA32D2D)
    public static let onLive = Color(dinizLight: 0xFCEBEB, dark: 0xFCEBEB)
}

public enum DinizGradient {
    /// Logo, icône d'app et bouton Aura sans texte. Aucun autre élément de l'interface.
    public static let aube: [Color] = [Color(dinizHex: 0x3B2A9E), Color(dinizHex: 0x9B5FD6), Color(dinizHex: 0xE58FB8)]
    /// Bouton Aura avec libellé : variante plus profonde, texte blanc lisible (contraste ≥ 5:1).
    public static let aubeTexte: [Color] = [Color(dinizHex: 0x3B2A9E), Color(dinizHex: 0x6A3FC0), Color(dinizHex: 0xA04E9A)]
    /// Mon don positif sur une œuvre : les crans du bouton Aura et la barre de la fiche ; dans l'écho, l'écusson
    /// « + » d'une réponse qui soutient son œuvre. Rien d'autre.
    public static let positive: [Color] = [Color(dinizHex: 0x5BE7A9), Color(dinizHex: 0x0E9F6E)]
    /// Mon don négatif sur une œuvre : les crans du bouton Aura (qui tournent à l'envers) et la barre de la fiche ;
    /// dans l'écho, l'écusson « − » d'une réponse qui conteste son œuvre. Rien d'autre.
    public static let negative: [Color] = [Color(dinizHex: 0xFF8A8A), Color(dinizHex: 0xD62F45)]
}

public enum DinizFontFamily {
    /// Interface, chiffres, titres d'écran
    public static let ui = String(localized: "Inter Tight")
    /// Uniquement les titres d'œuvres
    public static let oeuvre = String(localized: "Instrument Serif")
}

public enum DinizSpacing {
    public static let xs: CGFloat = 4
    public static let sm: CGFloat = 8
    public static let md: CGFloat = 12
    public static let lg: CGFloat = 16
    public static let xl: CGFloat = 20
    public static let xxl: CGFloat = 28
}

public enum DinizRadius {
    public static let sm: CGFloat = 8
    public static let md: CGFloat = 12
    public static let pill: CGFloat = 22
}

public enum DinizFontSize {
    public static let label: CGFloat = 11
    public static let caption: CGFloat = 12
    public static let body: CGFloat = 13
    public static let bodyLarge: CGFloat = 15
    public static let workTitle: CGFloat = 19
    public static let title: CGFloat = 28
    public static let display: CGFloat = 44
    public static let figure: CGFloat = 56
}

extension Color {
    init(dinizHex hex: UInt32) {
        self.init(uiColor: UIColor(dinizHex: hex))
    }

    init(dinizLight light: UInt32, dark: UInt32) {
        self.init(uiColor: UIColor { traits in
            UIColor(dinizHex: traits.userInterfaceStyle == .dark ? dark : light)
        })
    }
}

extension UIColor {
    convenience init(dinizHex hex: UInt32) {
        self.init(
            red: CGFloat((hex >> 16) & 0xFF) / 255,
            green: CGFloat((hex >> 8) & 0xFF) / 255,
            blue: CGFloat(hex & 0xFF) / 255,
            alpha: 1
        )
    }
}

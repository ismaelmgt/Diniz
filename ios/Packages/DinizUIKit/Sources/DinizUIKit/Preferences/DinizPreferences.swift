import DinizDomain
import Network
import SwiftUI
import UIKit

/// Réglages d'affichage et de lecture, propres à l'appareil (Paramètres → Apparence, Lecture et données).
public enum DinizPreferences {
    public static let themeKey = "diniz.theme"
    public static let autoplayKey = "diniz.video.autoplay"
    /// Clé déjà utilisée par le bouton muet des vidéos : « son au démarrage » en est l'inverse.
    public static let mutedKey = "diniz.video.muted"
    /// La phrase d'aide sur l'aura, fermée par la personne : elle ne revient qu'à la connexion suivante.
    public static let auraHintDismissedKey = "diniz.hint.aura.dismissed"
    /// Le fil choisi dans le Général (Pour toi, Abonnements, Récent) : on le retrouve en revenant dans l'app.
    public static let feedModeKey = "diniz.feed.mode"
    /// Le fil choisi dans l'Infinite, gardé à part de celui du Général : on le retrouve en revenant dans l'app.
    public static let echoModeKey = "diniz.echo.mode"
    /// Défilement automatique du Général (désactivé par défaut) : chaque œuvre laisse place à la suivante.
    public static let autoScrollKey = "diniz.feed.autoscroll"
    /// Combien de temps une photo reste à l'écran quand le Général défile tout seul : 5, 8 ou 12 secondes.
    public static let autoScrollPhotoKey = "diniz.feed.autoscroll.photo"
    public static let autoScrollPhotoChoices = [5, 8, 12]
    /// Défilement automatique de l'Infinite (désactivé par défaut), et ses réglages : le chemin, les embranchements, la
    /// longueur d'un fil avant de passer au suivant.
    public static let infiniteAutoKey = "diniz.echo.autoscroll"
    public static let infinitePathKey = "diniz.echo.autoscroll.path"
    public static let infiniteForkKey = "diniz.echo.autoscroll.fork"
    public static let infiniteLengthKey = "diniz.echo.autoscroll.length"
    /// Avant de publier une image sans description, la demander une fois (activé par défaut).
    public static let describeReminderKey = "diniz.alt.remind"
    /// Montrer la pastille « ALT » sur les images décrites : la toucher affiche leur description (désactivé par défaut).
    public static let showDescriptionsKey = "diniz.alt.show"
    /// Qualité des médias, réseau par réseau (Lecture et données) : en Wi‑Fi, sur les données mobiles, à l'étranger.
    public static let qualityWifiKey = "diniz.quality.wifi"
    public static let qualityCellularKey = "diniz.quality.cellular"
    public static let qualityAbroadKey = "diniz.quality.abroad"
    /// Forfait limité (carte prépayée…) : sur les données mobiles, tout en économie, sans lecture automatique.
    public static let limitedPlanKey = "diniz.quality.limited"
}

/// La qualité des photos et des vidéos. « Adaptative » : la vidéo suit le débit pendant la lecture (flux HLS), la photo
/// suit le réseau. Les autres paliers sont fixes ; « Économie » coupe aussi la lecture automatique et le préchargement.
public enum DinizMediaQuality: String, CaseIterable, Sendable {
    case adaptive, high, standard, economy

    public var label: String {
        switch self {
        case .adaptive: String(localized: "Adaptative")
        case .high: String(localized: "Haute")
        case .standard: String(localized: "Standard")
        case .economy: String(localized: "Économie")
        }
    }

    /// Le réglage de chaque réseau, par défaut : adaptative partout, économie à l'étranger.
    public static func defaultFor(_ network: DinizNetworkKind) -> DinizMediaQuality {
        network == .abroad ? .economy : .adaptive
    }

    /// Le palier du moment : celui du réseau en cours, ou l'économie sur un forfait limité.
    public static var current: DinizMediaQuality {
        let network = DinizNetworkPath.shared.kind
        let defaults = UserDefaults.standard
        if network != .wifi, defaults.bool(forKey: DinizPreferences.limitedPlanKey) { return .economy }
        let stored = defaults.string(forKey: network.qualityKey).flatMap(DinizMediaQuality.init(rawValue:))
        return stored ?? defaultFor(network)
    }
}

/// Le réseau du moment, tel que l'app le voit pour la qualité des médias. iOS ne dit pas l'itinérance : « à
/// l'étranger », c'est le Mode données réduites d'iOS (à allumer en voyage), sur les données mobiles comme en Wi‑Fi.
public enum DinizNetworkKind: Sendable {
    case wifi, cellular, abroad

    public var qualityKey: String {
        switch self {
        case .wifi: DinizPreferences.qualityWifiKey
        case .cellular: DinizPreferences.qualityCellularKey
        case .abroad: DinizPreferences.qualityAbroadKey
        }
    }
}

public extension DinizMediaQuality {
    /// La version à montrer en grand d'un média (œuvre, story, message), selon la qualité du moment.
    static func shown(isVideo: Bool, url: URL, eco: URL?, standard: URL?, stream: URL?) -> URL {
        switch (isVideo, current) {
        case (_, .high): return url
        case (_, .standard): return standard ?? url
        case (_, .economy): return eco ?? standard ?? url
        case (true, .adaptive): return stream ?? (DinizNetworkPath.shared.kind == .wifi ? url : standard ?? url)
        case (false, .adaptive):
            switch DinizNetworkPath.shared.kind {
            case .wifi: return url
            case .cellular: return standard ?? url
            case .abroad: return eco ?? standard ?? url
            }
        }
    }
}

public extension ChatMedia {
    /// En grand (la visionneuse d'un message), selon la qualité du moment ; `nil` : le média n'existe plus.
    var shownURL: URL? {
        url.map { DinizMediaQuality.shown(isVideo: kind == .video, url: $0, eco: ecoURL, standard: standardURL, stream: streamURL) }
    }

    /// Dans la bulle : la plus légère.
    var thumbnailURL: URL? { ecoURL ?? standardURL ?? url }
}

public extension WorkMedia {
    /// L'adresse à montrer en grand (fil, Infinite, stories), selon la qualité du moment.
    var shownURL: URL {
        DinizMediaQuality.shown(isVideo: kind == .video, url: url, eco: ecoURL, standard: standardURL, stream: streamURL)
    }

    /// L'adresse d'une vignette (grilles, listes) : toujours la plus légère, la case est petite.
    var thumbnailURL: URL { ecoURL ?? standardURL ?? url }

    /// Plein cadre ou entière, si la taille est connue : un flux HLS ne la donne pas au lecteur avant de jouer.
    var fillsIfKnown: Bool? { width > 0 && height > 0 ? fillsScreen : nil }
}

/// Le chemin du défilement automatique de l'Infinite : en profondeur (de suite en suite, puis le fil suivant) ou en
/// surface (les œuvres de départ seules, l'une après l'autre).
public enum InfiniteAutoPath: String, CaseIterable, Sendable {
    case depth, surface
    public var label: String { self == .depth ? String(localized: "En profondeur") : String(localized: "En surface") }
}

/// Aux embranchements : la première suite créée par l'artiste, la plus récente, ou tous les chemins l'un après l'autre
/// (sans jamais rejouer une œuvre déjà vue).
public enum InfiniteAutoFork: String, CaseIterable, Sendable {
    case artist, recent, all
    public var label: String {
        switch self {
        case .artist: String(localized: "Le chemin de l'artiste")
        case .recent: String(localized: "La plus récente")
        case .all: String(localized: "Tous les chemins")
        }
    }
}

public enum DinizTheme: String, CaseIterable, Sendable {
    case system, light, dark

    public var label: String {
        switch self {
        case .system: String(localized: "Système")
        case .light: String(localized: "Clair")
        case .dark: String(localized: "Sombre")
        }
    }

    /// `nil` : l'app suit le réglage du téléphone.
    public var colorScheme: ColorScheme? {
        switch self {
        case .system: nil
        case .light: .light
        case .dark: .dark
        }
    }

    fileprivate var interfaceStyle: UIUserInterfaceStyle {
        switch self {
        case .system: .unspecified
        case .light: .light
        case .dark: .dark
        }
    }

    /// Applique le thème à toutes les fenêtres de l'app, pages ouvertes comprises, avec un court fondu.
    /// (Plus direct que `preferredColorScheme`, qui tarde sur les pages présentées et revient mal sur « Système ».)
    @MainActor
    public func apply(animated: Bool = true) {
        let windows = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.flatMap(\.windows)
        for window in windows where window.overrideUserInterfaceStyle != interfaceStyle {
            if animated {
                UIView.transition(with: window, duration: 0.25, options: .transitionCrossDissolve) {
                    window.overrideUserInterfaceStyle = interfaceStyle
                }
            } else {
                window.overrideUserInterfaceStyle = interfaceStyle
            }
        }
    }
}

public extension View {
    /// Le thème choisi posé sur la fenêtre de cette vue dès qu'elle s'ouvre : sur iPad, une fenêtre de DINIZ ouverte
    /// après le choix du thème le prend aussi. (À poser à la racine de chaque fenêtre.)
    func dinizTheme(_ theme: DinizTheme) -> some View {
        background(DinizWindowReader { window in
            if window.overrideUserInterfaceStyle != theme.interfaceStyle {
                window.overrideUserInterfaceStyle = theme.interfaceStyle
            }
        })
    }
}

public enum DinizAutoplay: String, CaseIterable, Sendable {
    case always, wifi, never

    public var label: String {
        switch self {
        case .always: String(localized: "Toujours")
        case .wifi: String(localized: "Wi‑Fi")
        case .never: String(localized: "Jamais")
        }
    }

    /// Vrai si une vidéo doit partir seule, compte tenu du réseau du moment (jamais en économie).
    public var allowsNow: Bool {
        if DinizMediaQuality.current == .economy { return false }
        return switch self {
        case .always: true
        case .wifi: !DinizNetworkPath.shared.isExpensive
        case .never: false
        }
    }
}

/// Réseau du moment : forfait mobile (ou partage de connexion) ou non, Mode données réduites d'iOS ou non.
public final class DinizNetworkPath: @unchecked Sendable {
    public static let shared = DinizNetworkPath()
    private let monitor = NWPathMonitor()
    private let lock = NSLock()
    private var expensive = false
    private var constrained = false

    private init() {
        monitor.pathUpdateHandler = { [weak self] path in
            guard let self else { return }
            lock.lock()
            expensive = path.isExpensive
            constrained = path.isConstrained
            lock.unlock()
        }
        monitor.start(queue: DispatchQueue(label: "app.diniz.network-path"))
    }

    public var isExpensive: Bool {
        lock.lock()
        defer { lock.unlock() }
        return expensive
    }

    /// Le réseau pour la qualité des médias : le Mode données réduites passe avant (« à l'étranger »).
    public var kind: DinizNetworkKind {
        lock.lock()
        defer { lock.unlock() }
        if constrained { return .abroad }
        return expensive ? .cellular : .wifi
    }
}

import Observation
import SwiftUI

/// Où l'app reprend après l'arrière-plan : selon le temps passé dehors,
/// on retrouve tout, la page sans ses fenêtres de passage, le début de l'onglet, ou le fil Général le lendemain.
/// Rien de ce qui est en cours d'écriture ne se perd : une fenêtre de travail ne se referme jamais d'elle-même.
public enum DinizResumeLevel: Int, Comparable, Sendable {
    /// Moins d'une minute : tout reste tel quel.
    case intact
    /// D'une minute à un quart d'heure : les fenêtres de passage se referment.
    case transient
    /// Plus d'un quart d'heure : on retrouve l'onglet, à son début.
    case reading
    /// Plus de huit heures : le fil Général, en haut.
    case fresh

    public static func < (lhs: Self, rhs: Self) -> Bool { lhs.rawValue < rhs.rawValue }

    /// Le niveau qui suit une absence de cette durée, en secondes.
    public static func after(_ absence: TimeInterval) -> Self {
        // Pour les essais sur simulateur seulement : `-DinizResumeScale 0.01` au lancement rend les seuils cent fois
        // plus courts (0,6 s, 9 s, 4 min 48). Sans cet argument, l'échelle vaut 1.
        let scale = UserDefaults.standard.double(forKey: "DinizResumeScale")
        return switch absence / (scale > 0 ? scale : 1) {
        case ..<60: .intact
        case ..<(15 * 60): .transient
        case ..<(8 * 3600): .reading
        default: .fresh
        }
    }
}

/// La sorte d'une fenêtre (feuille ou page plein écran), qui dit quand elle se referme d'elle-même au retour.
public enum DinizLayer: Sendable {
    /// Un menu, une confirmation, un choix, une recherche : refermée après une minute dehors.
    case transient
    /// Une œuvre en plein écran, un fil, une page qu'on lit : refermée après un quart d'heure.
    case reading
    /// Une création, un texte qu'on écrit : jamais refermée d'elle-même.
    case work
    /// Un appel, un envoi : jamais interrompu.
    case live

    var closesAt: DinizResumeLevel? {
        switch self {
        case .transient: .transient
        case .reading: .reading
        case .work, .live: nil
        }
    }
}

/// Un retour dans l'app, avec son niveau ; `serial` grandit à chaque retour, pour que deux retours de même niveau
/// se distinguent.
public struct DinizResume: Equatable, Sendable {
    public let level: DinizResumeLevel
    public let serial: Int
}

/// L'horloge du retour : l'app lui dit quand elle passe en arrière-plan et quand elle revient ; chaque fenêtre et
/// chaque onglet regardent `resume` pour se refermer au bon niveau.
@MainActor
@Observable
public final class DinizResumeClock {
    public private(set) var resume = DinizResume(level: .intact, serial: 0)
    /// L'onglet touché alors qu'on y était déjà : il revient à son début.
    public private(set) var reselection = DinizReselection(tab: "", serial: 0)
    private var leftAt: Date?

    public init() {}

    public func left(at moment: Date = .now) {
        if leftAt == nil { leftAt = moment }
    }

    public func returned(at moment: Date = .now) {
        guard let leftAt else { return }
        self.leftAt = nil
        let level = DinizResumeLevel.after(moment.timeIntervalSince(leftAt))
        guard level > .intact else { return }
        resume = DinizResume(level: level, serial: resume.serial + 1)
    }

    /// Une notification touchée : l'app s'ouvre sur ce qu'elle désigne. iOS la remet avant le retour au premier plan ;
    /// l'absence oubliée, le retour ne referme pas aussitôt la page qu'elle vient d'ouvrir.
    public func forgetAbsence() {
        leftAt = nil
    }

    public func reselect(_ tab: String) {
        reselection = DinizReselection(tab: tab, serial: reselection.serial + 1)
    }
}

/// Un onglet touché à nouveau.
public struct DinizReselection: Equatable, Sendable {
    public let tab: String
    public let serial: Int
}

public extension EnvironmentValues {
    @Entry var dinizResumeClock: DinizResumeClock?
}

private struct DinizLayerModifier: ViewModifier {
    let layer: DinizLayer
    @Environment(\.dinizResumeClock) private var clock
    @Environment(\.dismiss) private var dismiss

    func body(content: Content) -> some View {
        content.onChange(of: clock?.resume) { _, resume in
            guard let resume, let closes = layer.closesAt, resume.level >= closes else { return }
            dismiss()
        }
    }
}

public extension View {
    /// À poser sur le contenu d'une feuille ou d'une page plein écran : elle se referme d'elle-même au retour dans
    /// l'app, selon sa sorte et le temps passé dehors.
    func dinizLayer(_ layer: DinizLayer) -> some View {
        modifier(DinizLayerModifier(layer: layer))
    }

    /// L'onglet `tab` touché alors qu'on y était déjà : il revient à son début.
    func onDinizReselect(_ tab: String, perform action: @escaping () -> Void) -> some View {
        modifier(DinizReselectAction(tab: tab, action: action))
    }

    /// Pour une pile de pages ou un état d'onglet : `action` est appelée à chaque retour d'au moins ce niveau.
    func onDinizResume(atLeast level: DinizResumeLevel, perform action: @escaping () -> Void) -> some View {
        modifier(DinizResumeAction(level: level, action: action))
    }
}

private struct DinizResumeAction: ViewModifier {
    let level: DinizResumeLevel
    let action: () -> Void
    @Environment(\.dinizResumeClock) private var clock

    func body(content: Content) -> some View {
        content.onChange(of: clock?.resume) { _, resume in
            if let resume, resume.level >= level { action() }
        }
    }
}

private struct DinizReselectAction: ViewModifier {
    let tab: String
    let action: () -> Void
    @Environment(\.dinizResumeClock) private var clock

    func body(content: Content) -> some View {
        content.onChange(of: clock?.reselection) { _, reselection in
            if reselection?.tab == tab { action() }
        }
    }
}

/// Les noms des onglets, partagés par la barre (qui signale l'onglet retouché) et les onglets (qui reviennent au début).
public enum DinizTabName {
    public static let general = "general"
    public static let echo = "echo"
    public static let battles = "battles"
    public static let messages = "messages"
    public static let profil = "profil"
}

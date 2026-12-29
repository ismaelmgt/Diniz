import SwiftUI
import DinizDomain

/// Panneau « ••• » d'une œuvre, fourni par l'app (il a besoin des services) : chaque fil le présente de la même façon.
public struct WorkInfoPresenter: Sendable {
    public let make: @MainActor @Sendable (Work, WorkPanelContext) -> AnyView

    public init(make: @escaping @MainActor @Sendable (Work, WorkPanelContext) -> AnyView) {
        self.make = make
    }
}

/// Ce que la page d'une œuvre confie à son panneau : ce qui dépend d'elle (où elle est affichée, ce qu'elle sait
/// ouvrir) plutôt que des services de l'app.
public struct WorkPanelContext {
    /// Pourquoi l'œuvre est dans ce fil (exigence DSA) ; `nil` hors fil.
    public let why: String?
    /// Suivre l'artiste depuis le fil ; `nil` ailleurs.
    public let follow: FollowAction?
    /// Voir le fil dans Infinite : une œuvre continuée, hors de l'infini ; `nil` sinon.
    public let openThread: (() -> Void)?
    /// Continuer l'œuvre (seulement la mienne : le panneau le vérifie) ; `nil` quand ce n'est pas possible ici.
    public let continueWork: (() -> Void)?
    /// La photo ou la vidéo seule, sans les boutons.
    public let showBare: () -> Void
    /// Ouvrir le profil d'une personne citée dans le panneau (qui a donné de l'aura), une fois le panneau refermé ;
    /// `nil` : les noms ne réagissent pas.
    public let openProfile: ((String) -> Void)?

    public init(
        why: String?, follow: FollowAction?, openThread: (() -> Void)?, continueWork: (() -> Void)?,
        showBare: @escaping () -> Void, openProfile: ((String) -> Void)? = nil
    ) {
        self.why = why
        self.follow = follow
        self.openThread = openThread
        self.continueWork = continueWork
        self.showBare = showBare
        self.openProfile = openProfile
    }
}


private struct WorkInfoKey: EnvironmentKey {
    static let defaultValue: WorkInfoPresenter? = nil
}

extension EnvironmentValues {
    /// Sans panneau fourni, le bouton « ••• » montre seulement pourquoi l'œuvre est proposée.
    public var workInfo: WorkInfoPresenter? {
        get { self[WorkInfoKey.self] }
        set { self[WorkInfoKey.self] = newValue }
    }
}

extension Notification.Name {
    /// Une œuvre a été modifiée, supprimée ou écartée depuis son panneau : les listes qui l'affichent se rechargent.
    public static let dinizWorkChanged = Notification.Name("dinizWorkChanged")
}

/// « Pas pour moi » vient d'écarter une œuvre de mes fils : le panneau se ferme, et « Annuler » reste possible quelques
/// secondes dans la pastille des dons d'aura (`AuraUndoBanner`), sur l'écran d'où il a été ouvert. Fourni une fois par
/// l'app.
@MainActor
@Observable
public final class WorkSetAsideUndo {
    /// Le temps du don d'aura, plus la fermeture du panneau (la pastille n'apparaît qu'après elle).
    public static let delay: Duration = AuraGiftSession.undoDelay + .seconds(1)

    /// L'œuvre qu'« Annuler » remettrait dans mes fils ; `nil` : rien à annuler.
    public private(set) var workID: String?
    /// Le retour n'a pas abouti : dit un instant à la place de la pastille.
    public private(set) var message: String?
    private var restore: (@MainActor @Sendable () async throws -> Void)?
    private var expiry: Task<Void, Never>?

    public init() {}

    /// L'œuvre vient de quitter mes fils ; `restore` l'y remet.
    public func offer(workID: String, restore: @escaping @MainActor @Sendable () async throws -> Void) {
        self.workID = workID
        self.restore = restore
        message = nil
        expire(after: Self.delay)
    }

    /// « Annuler » : l'œuvre revient dans mes fils, sans confirmation.
    public func undo() {
        guard let restore else { return }
        clear()
        Task {
            do {
                try await restore()
            } catch {
                message = String(localized: "L'œuvre n'a pas pu revenir dans tes fils.")
                expire(after: AuraGiftSession.undoDelay)
            }
        }
    }

    private func expire(after delay: Duration) {
        expiry?.cancel()
        expiry = Task { [weak self] in
            try? await Task.sleep(for: delay)
            guard !Task.isCancelled else { return }
            self?.clear()
        }
    }

    private func clear() {
        expiry?.cancel()
        expiry = nil
        workID = nil
        restore = nil
        message = nil
    }
}

public extension EnvironmentValues {
    /// « Annuler » après « Pas pour moi » ; `nil` : la pastille des dons ne le propose pas.
    @Entry var dinizSetAside: WorkSetAsideUndo? = nil
}

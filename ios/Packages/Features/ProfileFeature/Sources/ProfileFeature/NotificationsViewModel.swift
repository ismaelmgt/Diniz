import Foundation
import Observation
import DinizDomain

/// Activité (cloche du Profil) et choix des notifications (Paramètres).
@MainActor
@Observable
public final class NotificationsViewModel {
    public private(set) var items: [ActivityItem] = []
    /// Un simple point sur la cloche, jamais de chiffre.
    public private(set) var hasUnread = false
    public private(set) var loadState: LoadState = .idle
    public private(set) var settings: NotificationSettings?
    public private(set) var message: String?

    private let loadActivity: LoadActivity
    private let manageSettings: ManageNotificationSettings

    public init(loadActivity: LoadActivity, manageSettings: ManageNotificationSettings) {
        self.loadActivity = loadActivity
        self.manageSettings = manageSettings
    }

    public func refreshStatus() async {
        hasUnread = (try? await loadActivity.hasUnread()) ?? hasUnread
    }

    /// Ouvre l'activité : elle est lue en même temps (le point disparaît).
    public func open() async {
        loadState = .loading
        do {
            items = try await loadActivity()
            loadState = .loaded
            if items.contains(where: \.isUnread) {
                try? await loadActivity.markRead()
            }
            hasUnread = false
        } catch {
            loadState = .failed
        }
    }

    /// Effacer une ligne (glissée vers la droite), sans confirmation ; elle revient à sa place si le serveur refuse.
    public func remove(_ item: ActivityItem) async {
        guard let index = items.firstIndex(where: { $0.id == item.id }) else { return }
        items.remove(at: index)
        do {
            try await loadActivity.remove(id: item.id)
        } catch {
            items.insert(item, at: min(index, items.count))
        }
    }

    /// Une décision de modération qui me concerne ; `nil` si elle ne se charge pas.
    public func moderationNotice(id: String) async -> ModerationNotice? {
        try? await loadActivity.moderationNotice(id: id)
    }

    /// Contester une décision ; rend la raison d'un refus, ou `nil` si le recours est parti.
    public func appeal(decisionID: String, statement: String) async -> String? {
        do {
            try await loadActivity.appeal(decisionID: decisionID, statement: statement)
            return nil
        } catch DinizFailure.rejected(let reason) {
            return reason
        } catch {
            return String(localized: "Le recours n'a pas pu être envoyé. Réessaie dans un instant.")
        }
    }

    public func loadSettings() async {
        settings = try? await manageSettings.load()
    }

    /// Bascule optimiste ; revient en arrière si le serveur refuse.
    public func set(_ keyPath: WritableKeyPath<NotificationSettings, Bool>, _ value: Bool) async {
        guard var next = settings else { return }
        let previous = next
        next[keyPath: keyPath] = value
        settings = next
        message = nil
        do {
            settings = try await manageSettings.save(next)
        } catch {
            settings = previous
            message = String(localized: "Le réglage n'a pas pu être enregistré. Réessaie dans un instant.")
        }
    }
}

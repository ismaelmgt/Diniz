import UIKit
import UserNotifications

/// Les notifications sur ce téléphone (messages, appel manqué, activité) et la pastille de l'icône. L'autorisation d'iOS
/// se demande une fois après la connexion, puis reste dans Paramètres → Notifications.
public enum DinizPushPermission {
    public enum Status: Sendable, Equatable {
        /// Jamais demandé.
        case undecided
        case allowed
        /// Refusé : seuls les Réglages de l'iPhone peuvent les rallumer.
        case refused
    }

    public static func status() async -> Status {
        switch await UNUserNotificationCenter.current().notificationSettings().authorizationStatus {
        case .authorized, .provisional, .ephemeral: .allowed
        case .denied: .refused
        default: .undecided
        }
    }

    /// La demande d'iOS, puis, accordée, le jeton des notifications (il part au serveur par l'app).
    @MainActor
    public static func request() async -> Status {
        let granted = (try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound, .badge])) ?? false
        if granted { UIApplication.shared.registerForRemoteNotifications() }
        return await status()
    }

    /// À chaque lancement : déjà autorisées, le jeton se redemande (iOS peut l'avoir changé).
    @MainActor
    public static func refreshRegistration() async {
        if await status() == .allowed { UIApplication.shared.registerForRemoteNotifications() }
    }
}

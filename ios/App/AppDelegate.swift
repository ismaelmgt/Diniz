import UIKit
import UserNotifications
import DinizUIKit

/// Le lancement de l'app, même en arrière-plan (un appel qui arrive app fermée) : les push VoIP s'enregistrent à chaque
/// lancement, comme iOS l'exige ; le jeton des notifications part au serveur ; toucher une notification ouvre ce
/// qu'elle désigne (une conversation, un duel, un projet, les demandes d'abonnement, l'activité).
@MainActor
final class AppDelegate: NSObject, UIApplicationDelegate, @preconcurrency UNUserNotificationCenterDelegate {
    /// Les modules de l'app, créés ici pour exister même sans écran (lancement par un push VoIP).
    let container = AppContainer()

    func application(_ application: UIApplication, didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil) -> Bool {
        UNUserNotificationCenter.current().delegate = self
        let devices = container.pushDevices
        #if DINIZ_CALLS
        container.voiceCalls?.registerForVoIPPushes { token in devices.update(.voip, token: token) }
        #endif
        Task { await DinizPushPermission.refreshRegistration() }
        return true
    }

    func application(_ application: UIApplication, didRegisterForRemoteNotificationsWithDeviceToken deviceToken: Data) {
        container.pushDevices.update(.alert, token: deviceToken.map { String(format: "%02x", $0) }.joined())
    }

    func application(_ application: UIApplication, didFailToRegisterForRemoteNotificationsWithError error: Error) {}

    // MARK: - Notifications

    /// L'app ouverte : la notification s'affiche quand même (le serveur n'envoie les messages qu'hors du temps réel), et
    /// sa pastille se pose sur l'icône. Une ligne de l'activité (ni message, ni appel : elle porte `open`, pas de
    /// `conversation_id`) rallume aussi le point de la cloche du Profil, sans retarder la bannière.
    nonisolated func userNotificationCenter(
        _ center: UNUserNotificationCenter, willPresent notification: UNNotification
    ) async -> UNNotificationPresentationOptions {
        let info = notification.request.content.userInfo
        if info["conversation_id"] == nil, info["open"] != nil {
            Task { await self.refreshActivityBell() }
        }
        return [.banner, .list, .sound, .badge]
    }

    private func refreshActivityBell() async {
        await container.profileViewModel.notifications.refreshStatus()
    }

    /// Toucher une notification : sa conversation, son duel, son projet, les demandes d'abonnement ou l'activité.
    /// Sur le fil principal (pas `nonisolated`) : iOS termine la réponse par UIKit, qui l'exige ; ailleurs, l'app
    /// s'arrêtait au toucher.
    func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse) async {
        let info = response.notification.request.content.userInfo
        // Touchée après une longue absence : le retour qui suit ne vide pas la page ni l'onglet qu'elle ouvre.
        container.resumeClock.forgetAbsence()
        if let conversation = info["conversation_id"] as? String, !conversation.isEmpty {
            await openConversation(conversation)
        } else if let route = PushRoute(userInfo: info) {
            await open(route)
        }
    }

    private func openConversation(_ id: String) {
        container.messagesCenter.show(conversationID: id)
    }

    private func open(_ route: PushRoute) {
        container.pushRouter.requested = route
    }
}

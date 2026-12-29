import Foundation
import UserNotifications
import DinizDomain
import DinizUIKit

/// Les jetons push de ce téléphone (notifications d'alerte et appels VoIP) : iOS les donne à chaque lancement, ils
/// partent au serveur tant qu'un compte est connecté (avec le fuseau du téléphone, pour le résumé du soir), et ils sont
/// retirés à la déconnexion. La pastille de l'icône suit ce qui reste à lire.
@MainActor
final class PushDevices {
    private let manage: ManagePushDevices
    private let isSignedIn: @Sendable () -> Bool
    /// Les jetons connus d'iOS.
    private var tokens: [PushDeviceKind: String] = [:]
    /// Ceux que le serveur a pour le compte connecté.
    private var sent: [PushDeviceKind: String] = [:]

    /// Une app de développement reçoit ses push par le serveur APNs de test.
    #if DEBUG
    private let sandbox = true
    #else
    private let sandbox = false
    #endif

    init(manage: ManagePushDevices, isSignedIn: @escaping @Sendable () -> Bool) {
        self.manage = manage
        self.isSignedIn = isSignedIn
    }

    /// Un jeton nouveau (ou retiré par iOS : `nil`).
    func update(_ kind: PushDeviceKind, token: String?) {
        if let previous = sent[kind], previous != token {
            sent[kind] = nil
            Task { [manage] in try? await manage.unregister(token: previous) }
        }
        tokens[kind] = token
        send()
    }

    /// Un compte vient de se connecter (ou l'app s'ouvre connectée) : il reçoit les jetons de ce téléphone. Si iOS n'a
    /// encore jamais posé la question des notifications, elle se pose ici, une seule fois : sans elle, aucun message
    /// n'arrive app fermée. Accordée, le jeton arrive par `update(_:token:)`.
    func signedIn() {
        sent = [:]
        send()
        refreshBadge()
        Task {
            if await DinizPushPermission.status() == .undecided { _ = await DinizPushPermission.request() }
        }
    }

    /// La pastille de l'icône, demandée au serveur (lignes d'activité pas lues, conversations qui ont du nouveau) :
    /// après une lecture, au retour dans l'app. Sans réseau, elle garde son chiffre.
    func refreshBadge() {
        guard isSignedIn() else { return }
        Task { [manage] in
            guard let count = try? await manage.badge() else { return }
            try? await UNUserNotificationCenter.current().setBadgeCount(count)
        }
    }

    /// Déconnecté : plus rien à lire pour personne sur ce téléphone.
    func clearBadge() {
        Task { try? await UNUserNotificationCenter.current().setBadgeCount(0) }
    }

    /// Avant la déconnexion, pendant que le compte l'est encore : ce téléphone ne reçoit plus rien pour lui.
    func forgetAll() async {
        let leaving = sent
        sent = [:]
        for token in leaving.values {
            try? await manage.unregister(token: token)
        }
    }

    private func send() {
        guard isSignedIn() else { return }
        for (kind, token) in tokens where sent[kind] != token {
            sent[kind] = token
            Task { [manage, sandbox] in
                do {
                    try await manage.register(
                        token: token, kind: kind, sandbox: sandbox, timeZone: TimeZone.current.identifier
                    )
                } catch {
                    // Réessayé au prochain lancement ou à la prochaine connexion.
                    if self.sent[kind] == token { self.sent[kind] = nil }
                }
            }
        }
    }
}

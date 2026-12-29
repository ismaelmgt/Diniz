import Foundation

/// Les deux jetons push d'un iPhone : les notifications d'alerte (messages, appel manqué, activité) et les appels (VoIP).
public enum PushDeviceKind: String, Sendable, CaseIterable {
    case alert, voip
}

/// Les jetons push rattachés au compte connecté (`/v1/me/devices`).
public protocol PushDeviceRepository: Sendable {
    /// Rattache le jeton au compte connecté ; passé à un autre compte, il change de compte.
    /// - Parameter sandbox: le jeton vient d'une app de développement (serveur APNs de test).
    /// - Parameter timeZone: le fuseau du téléphone (« Europe/Paris ») : le résumé du soir part à son heure.
    func register(token: String, kind: PushDeviceKind, sandbox: Bool, timeZone: String) async throws
    func unregister(token: String) async throws
    /// La pastille de l'icône : les lignes d'activité pas lues et les conversations qui ont du nouveau.
    func badge() async throws -> Int
}

public struct ManagePushDevices: Sendable {
    private let repository: any PushDeviceRepository

    public init(repository: any PushDeviceRepository) {
        self.repository = repository
    }

    public func register(token: String, kind: PushDeviceKind, sandbox: Bool, timeZone: String) async throws {
        try await repository.register(token: token, kind: kind, sandbox: sandbox, timeZone: timeZone)
    }

    public func badge() async throws -> Int {
        try await repository.badge()
    }

    public func unregister(token: String) async throws {
        try await repository.unregister(token: token)
    }
}

import Foundation
import DinizDomain
import DinizNetwork

/// Les jetons push de ce téléphone (`/v1/me/devices`).
public struct PushDeviceRepositoryLive: PushDeviceRepository {
    private let client: Client

    public init(client: Client) {
        self.client = client
    }

    public func register(token: String, kind: PushDeviceKind, sandbox: Bool, timeZone: String) async throws {
        try await mapUnavailable {
            let body = Components.Schemas.DeviceIn(
                kind: kind == .voip ? .voip : .alert, platform: .ios, sandbox: sandbox, timeZone: timeZone, token: token
            )
            switch try await client.registerDevice(body: .json(body)) {
            case .noContent: return
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func badge() async throws -> Int {
        try await mapUnavailable {
            switch try await client.getBadge() {
            case .ok(let response): return try response.body.json.count
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func unregister(token: String) async throws {
        try await mapUnavailable {
            switch try await client.removeDevice(path: .init(token: token)) {
            case .noContent: return
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }
}

import Foundation
import DinizDomain
import DinizNetwork

/// Les appels audio (`/v1/voice/*`). Les clés et les charges partent en base64 standard ; le serveur ne voit jamais
/// ce qu'elles contiennent.
public struct VoiceRepositoryLive: VoiceRepository {
    private let client: Client
    private let baseURL: URL

    public init(client: Client, baseURL: URL) {
        self.client = client
        self.baseURL = baseURL
    }

    public func iceServers() async throws -> [VoiceIceServer] {
        try await mapUnavailable {
            switch try await client.voiceIceServers() {
            case .ok(let response):
                return try response.body.json.iceServers.map {
                    VoiceIceServer(urls: $0.urls, username: $0.username, credential: $0.credential)
                }
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func start(callee handle: String, x25519: Data, mlkem: Data) async throws -> VoiceCall {
        try await mapUnavailable {
            let body = Components.Schemas.VoiceCallIn(
                callee: handle, mlkem: mlkem.base64EncodedString(), x25519: x25519.base64EncodedString()
            )
            switch try await client.startVoiceCall(body: .json(body)) {
            case .ok(let response): return call(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func accept(callID: String, x25519: Data, kemCiphertext: Data) async throws {
        try await mapUnavailable {
            let body = Components.Schemas.VoiceAcceptIn(kemCt: kemCiphertext.base64EncodedString(), x25519: x25519.base64EncodedString())
            switch try await client.acceptVoiceCall(path: .init(callId: callID), body: .json(body)) {
            case .ok: return
            case .unauthorized: throw DinizFailure.notSignedIn
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .conflict(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func decline(callID: String) async throws {
        try await mapUnavailable {
            switch try await client.declineVoiceCall(path: .init(callId: callID)) {
            case .ok: return
            case .unauthorized: throw DinizFailure.notSignedIn
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .conflict(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func end(callID: String) async throws {
        try await mapUnavailable {
            switch try await client.endVoiceCall(path: .init(callId: callID)) {
            case .ok: return
            case .unauthorized: throw DinizFailure.notSignedIn
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func signal(callID: String, payload: Data) async throws {
        try await mapUnavailable {
            let body = Components.Schemas.VoiceSignalIn(payload: payload.base64EncodedString())
            switch try await client.signalVoiceCall(path: .init(callId: callID), body: .json(body)) {
            case .noContent: return
            case .unauthorized: throw DinizFailure.notSignedIn
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .conflict(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func call(id: String) async throws -> VoiceCall {
        try await mapUnavailable {
            switch try await client.getVoiceCall(path: .init(callId: id)) {
            case .ok(let response): return call(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    /// Le corps d'un push VoIP n'est pas dans le contrat : `{call_id, caller: Person, x25519, mlkem}`.
    public func incoming(fromPush json: Data) -> VoiceIncoming? {
        guard let push = try? JSONDecoder().decode(VoicePush.self, from: json),
              let x25519 = Data(base64Encoded: push.x25519), let mlkem = Data(base64Encoded: push.mlkem) else { return nil }
        let caller = Person(
            handle: push.caller.handle, displayName: push.caller.displayName ?? push.caller.handle,
            avatarURL: mediaURL(push.caller.avatarUrl, baseURL: baseURL)
        )
        return VoiceIncoming(callID: push.callId, caller: caller, x25519: x25519, mlkem: mlkem)
    }

    private func call(_ out: Components.Schemas.VoiceCallOut) -> VoiceCall {
        VoiceCall(
            id: out.id, state: VoiceCallState(rawValue: out.state.rawValue) ?? .ended, caller: person(out.caller),
            callee: person(out.callee), createdAt: out.createdAt
        )
    }

    private func person(_ out: Components.Schemas.PersonOut) -> Person {
        Person(handle: out.handle, displayName: out.displayName, avatarURL: mediaURL(out.avatarUrl, baseURL: baseURL))
    }
}

private struct VoicePush: Decodable {
    struct Caller: Decodable {
        let handle: String
        let displayName: String?
        let avatarUrl: String?

        enum CodingKeys: String, CodingKey {
            case handle
            case displayName = "display_name"
            case avatarUrl = "avatar_url"
        }
    }

    let callId: String
    let caller: Caller
    let x25519: String
    let mlkem: String

    enum CodingKeys: String, CodingKey {
        case callId = "call_id"
        case caller, x25519, mlkem
    }
}

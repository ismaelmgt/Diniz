import DinizDomain
import DinizNetwork
import Foundation
import OpenAPIRuntime

public struct StreamRepositoryLive: StreamRepository {
    private let client: Client
    private let baseURL: URL

    public init(client: Client, baseURL: URL) {
        self.client = client
        self.baseURL = baseURL
    }

    public func live() async throws -> [LiveStream] {
        try await mapUnavailable {
            switch try await client.listStreams() {
            case .ok(let response): return try response.body.json.map(stream)
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func start(genesisID: String?, newTitle: String?, signingKey: String) async throws -> LiveAccess {
        try await mapUnavailable {
            switch try await client.startStream(
                body: .json(.init(genesisId: genesisID ?? "", newTitle: newTitle ?? "", signingKey: signingKey))
            ) {
            case .created(let response): return access(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .tooManyRequests(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func join(streamID: String) async throws -> LiveAccess {
        try await mapUnavailable {
            switch try await client.joinStream(path: .init(streamId: streamID)) {
            case .ok(let response): return access(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func end(streamID: String) async throws {
        try await mapUnavailable {
            switch try await client.endStream(path: .init(streamId: streamID)) {
            case .noContent: return
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func replay(streamID: String, mediaID: String) async throws {
        try await mapUnavailable {
            switch try await client.replayStream(path: .init(streamId: streamID), body: .json(.init(mediaId: mediaID))) {
            case .created: return
            case .unauthorized: throw DinizFailure.notSignedIn
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .conflict(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func sendSnapshot(streamID: String, jpeg: Data) async throws {
        try await mapUnavailable {
            switch try await client.sendStreamSnapshot(path: .init(streamId: streamID), body: .jpeg(HTTPBody(jpeg))) {
            case .noContent: return
            case .unauthorized: throw DinizFailure.notSignedIn
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    private func stream(_ out: Components.Schemas.StreamOut) -> LiveStream {
        LiveStream(
            id: out.id,
            creator: Person(
                handle: out.creator.handle, displayName: out.creator.displayName,
                avatarURL: mediaURL(out.creator.avatarUrl, baseURL: baseURL)
            ),
            title: out.title, startedAt: out.startedAt, isMine: out.isMine,
            snapshotURL: mediaURL(out.snapshotUrl, baseURL: baseURL), signingKey: out.signingKey ?? ""
        )
    }

    private func access(_ out: Components.Schemas.StreamAccessOut) -> LiveAccess {
        LiveAccess(stream: stream(out.stream), url: out.url, token: out.token)
    }
}

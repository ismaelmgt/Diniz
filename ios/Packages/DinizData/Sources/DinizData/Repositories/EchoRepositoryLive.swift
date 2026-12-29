import Foundation
import DinizDomain
import DinizNetwork

/// L'écho : les mères, une œuvre avec son portefeuille, répondre, et mes échos enregistrés.
public struct EchoRepositoryLive: EchoRepository {
    private let client: Client
    private let baseURL: URL

    public init(client: Client, baseURL: URL) {
        self.client = client
        self.baseURL = baseURL
    }

    public func mothers() async throws -> [EchoWork] {
        try await mapUnavailable {
            switch try await client.listEchoMothers(query: .init(limit: 50)) {
            case .ok(let response): return try response.body.json.map { EchoWork($0, baseURL: baseURL) }
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func gallery() async throws -> [EchoGalleryItem] {
        try await mapUnavailable {
            switch try await client.listEchoGallery(query: .init(limit: 50)) {
            case .ok(let response): return try response.body.json.map { EchoGalleryItem($0, baseURL: baseURL) }
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func work(id: String) async throws -> EchoWork {
        try await mapUnavailable {
            switch try await client.getEchoWork(path: .init(contentId: id)) {
            case .ok(let response): return EchoWork(try response.body.json, baseURL: baseURL)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func thread(of id: String) async throws -> EchoThread {
        try await mapUnavailable {
            switch try await client.getEchoTree(path: .init(contentId: id)) {
            case .ok(let response): return EchoThread(try response.body.json, baseURL: baseURL)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func save(id: String) async throws {
        try await mapUnavailable {
            switch try await client.saveEcho(path: .init(contentId: id)) {
            case .noContent: return
            case .unauthorized: throw DinizFailure.notSignedIn
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func unsave(id: String) async throws {
        try await mapUnavailable {
            switch try await client.unsaveEcho(path: .init(contentId: id)) {
            case .noContent: return
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func saved() async throws -> [EchoCard] {
        try await mapUnavailable {
            switch try await client.listMyEchoSaves() {
            case .ok(let response): return try response.body.json.map { EchoCard($0, baseURL: baseURL) }
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func echoes(of handle: String) async throws -> [EchoGalleryItem] {
        try await mapUnavailable {
            switch try await client.listCreatorEchoes(path: .init(handle: handle)) {
            case .ok(let response): return try response.body.json.map { EchoGalleryItem($0, baseURL: baseURL) }
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }
}

extension EchoCard {
    init(_ card: Components.Schemas.EchoCardOut, baseURL: URL) {
        self.init(
            id: card.id, media: WorkMedia(card.media, baseURL: baseURL), domain: ArtDomain(rawValue: card.domain),
            creatorHandle: card.creator.handle, creatorName: card.creator.displayName,
            creatorAvatarURL: mediaURL(card.creator.avatarUrl, baseURL: baseURL)
        )
    }
}

extension EchoWork {
    init(_ out: Components.Schemas.EchoWorkOut, baseURL: URL) {
        self.init(
            work: Work(out.work, baseURL: baseURL),
            mother: out.mother.first.map { EchoCard($0, baseURL: baseURL) },
            replies: out.replies.map { EchoCard($0, baseURL: baseURL) }, isSaved: out.saved,
            path: (out.path ?? []).map { EchoStep(id: $0.id, label: $0.label) },
            continueBlock: out.continueBlock ?? ""
        )
    }
}

extension EchoGalleryItem {
    init(_ item: Components.Schemas.EchoGalleryItemOut, baseURL: URL) {
        self.init(
            card: EchoCard(item.card, baseURL: baseURL), title: item.title, echoes: item.echoes,
            arts: item.arts.map { ArtDomain(rawValue: $0) }, under: item.under.map { WorkMedia($0, baseURL: baseURL) },
            aura: WorkAura(item.aura), branches: item.branches ?? 0, depth: item.depth ?? 0,
            lastAt: (item.lastAt ?? "").isEmpty ? nil : ISO8601DateFormatter.flexible.date(from: item.lastAt ?? ""),
            following: item.following ?? false
        )
    }
}

extension EchoThread {
    init(_ out: Components.Schemas.EchoTreeOut, baseURL: URL) {
        self.init(
            rootID: out.rootId,
            nodes: out.nodes.map {
                EchoThreadNode(card: EchoCard($0.card, baseURL: baseURL), parentID: $0.parentId, depth: $0.depth, label: $0.label)
            }
        )
    }
}

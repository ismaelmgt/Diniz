import Foundation
import DinizDomain
import DinizNetwork

public struct SaveRepositoryLive: SaveRepository {
    private let client: Client
    private let baseURL: URL

    public init(client: Client, baseURL: URL) {
        self.client = client
        self.baseURL = baseURL
    }

    public func savedIDs() async throws -> [String] {
        try await mapUnavailable {
            switch try await client.listSavedIds() {
            case .ok(let response): return try response.body.json
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func savedWorks() async throws -> [Work] {
        try await mapUnavailable {
            switch try await client.listSavedWorks() {
            case .ok(let response): return try response.body.json.map { Work($0, baseURL: baseURL) }
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func overview() async throws -> SavedOverview {
        try await mapUnavailable {
            switch try await client.getSavedOverview() {
            case .ok(let response):
                let body = try response.body.json
                return SavedOverview(total: body.total, covers: body.coverUrls.compactMap(url), collections: body.collections.map(collection))
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func state(workID: String) async throws -> SaveState {
        try await mapUnavailable {
            switch try await client.getSaveState(path: .init(contentId: workID)) {
            case .ok(let response):
                let body = try response.body.json
                return SaveState(saved: body.saved, collectionIDs: Set(body.collectionIds))
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func save(workID: String) async throws {
        try await mapUnavailable {
            switch try await client.saveWork(path: .init(contentId: workID)) {
            case .noContent: return
            case .unauthorized: throw DinizFailure.notSignedIn
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func unsave(workID: String) async throws {
        try await mapUnavailable {
            switch try await client.unsaveWork(path: .init(contentId: workID)) {
            case .noContent: return
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func createCollection(name: String) async throws -> SaveCollection {
        try await mapUnavailable {
            switch try await client.createCollection(body: .json(.init(name: name))) {
            case .created(let response): return collection(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func renameCollection(id: String, name: String) async throws -> SaveCollection {
        try await mapUnavailable {
            switch try await client.renameCollection(path: .init(collectionId: id), body: .json(.init(name: name))) {
            case .ok(let response): return collection(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func deleteCollection(id: String) async throws {
        try await mapUnavailable {
            switch try await client.deleteCollection(path: .init(collectionId: id)) {
            case .noContent: return
            case .unauthorized: throw DinizFailure.notSignedIn
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func collectionWorks(id: String) async throws -> [Work] {
        try await mapUnavailable {
            switch try await client.listCollectionWorks(path: .init(collectionId: id)) {
            case .ok(let response): return try response.body.json.map { Work($0, baseURL: baseURL) }
            case .unauthorized: throw DinizFailure.notSignedIn
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func add(workID: String, to collectionID: String) async throws {
        try await mapUnavailable {
            switch try await client.addToCollection(path: .init(collectionId: collectionID, contentId: workID)) {
            case .noContent: return
            case .unauthorized: throw DinizFailure.notSignedIn
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func remove(workID: String, from collectionID: String) async throws {
        try await mapUnavailable {
            switch try await client.removeFromCollection(path: .init(collectionId: collectionID, contentId: workID)) {
            case .noContent: return
            case .unauthorized: throw DinizFailure.notSignedIn
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    private func url(_ path: String) -> URL? {
        path.isEmpty ? nil : URL(string: path, relativeTo: baseURL)?.absoluteURL
    }

    private func collection(_ c: Components.Schemas.CollectionOut) -> SaveCollection {
        SaveCollection(id: c.id, name: c.name, worksCount: c.worksCount, covers: c.coverUrls.compactMap(url))
    }
}

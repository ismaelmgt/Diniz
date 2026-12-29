import Foundation

/// Une collection d'enregistrements, comme une playlist (« Lumière de nuit »). Privée.
public struct SaveCollection: Sendable, Hashable, Identifiable {
    public let id: String
    public let name: String
    public let worksCount: Int
    public let covers: [URL]

    public init(id: String, name: String, worksCount: Int, covers: [URL]) {
        self.id = id
        self.name = name
        self.worksCount = worksCount
        self.covers = covers
    }
}

/// L'onglet « Enregistrés » : la collection générale, puis les collections.
public struct SavedOverview: Sendable, Hashable {
    public let total: Int
    public let covers: [URL]
    public let collections: [SaveCollection]

    public init(total: Int, covers: [URL], collections: [SaveCollection]) {
        self.total = total
        self.covers = covers
        self.collections = collections
    }
}

/// Où se trouve une œuvre dans mes enregistrements.
public struct SaveState: Sendable, Hashable {
    public let saved: Bool
    public let collectionIDs: Set<String>

    public init(saved: Bool, collectionIDs: Set<String>) {
        self.saved = saved
        self.collectionIDs = collectionIDs
    }
}

/// Enregistrements privés : personne d'autre ne les voit, pas même l'auteur.
public protocol SaveRepository: Sendable {
    func savedIDs() async throws -> [String]
    func savedWorks() async throws -> [Work]
    func overview() async throws -> SavedOverview
    func state(workID: String) async throws -> SaveState
    func save(workID: String) async throws
    func unsave(workID: String) async throws
    func createCollection(name: String) async throws -> SaveCollection
    func renameCollection(id: String, name: String) async throws -> SaveCollection
    func deleteCollection(id: String) async throws
    func collectionWorks(id: String) async throws -> [Work]
    func add(workID: String, to collectionID: String) async throws
    func remove(workID: String, from collectionID: String) async throws
}

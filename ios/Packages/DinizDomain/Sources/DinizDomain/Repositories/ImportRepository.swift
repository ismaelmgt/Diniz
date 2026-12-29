import Foundation

public protocol ImportRepository: Sendable {
    /// Envoie l'archive .zip (format JSON) ; ses publications rejoignent la liste d'import.
    func importInstagram(archive: URL) async throws -> ImportSummary
    func pending() async throws -> [ImportItem]
    /// Renvoie le nombre d'œuvres publiées.
    func publish(_ choices: [ImportChoice]) async throws -> Int
    func discard(itemID: String) async throws
}

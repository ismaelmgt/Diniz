import Foundation

/// L'infini : le fil d'un artiste. Seul l'auteur continue son œuvre, d'un art à l'autre, avec autant de variantes qu'il veut.
public protocol EchoRepository: Sendable {
    /// Les œuvres qui ont reçu des réponses, celle qui en a reçu une le plus récemment d'abord.
    func mothers() async throws -> [EchoWork]
    /// La galerie : une pile par œuvre mère, dans le même ordre.
    func gallery() async throws -> [EchoGalleryItem]
    /// Une œuvre dans l'écho, avec sa mère et ses réponses.
    func work(id: String) async throws -> EchoWork
    /// Le plan du fil auquel appartient cette œuvre.
    func thread(of id: String) async throws -> EchoThread
    /// Enregistrer un écho : à part des œuvres, dans la catégorie Échos de mes enregistrements.
    func save(id: String) async throws
    func unsave(id: String) async throws
    /// Mes échos enregistrés (privés), le dernier d'abord.
    func saved() async throws -> [EchoCard]
    /// La section Échos d'un profil : ses fils, une pile par œuvre de départ.
    func echoes(of handle: String) async throws -> [EchoGalleryItem]
}

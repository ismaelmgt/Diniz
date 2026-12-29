public protocol FeedRepository: Sendable {
    func recentWorks(limit: Int) async throws -> [Work]
    /// Pour toi : les œuvres auxquelles je donnerais de l'aura, avec l'exploration et les nouveaux créateurs.
    func forYouWorks(limit: Int) async throws -> [Work]
    /// Abonnements : les artistes que je suis, ce que je n'ai pas encore vu d'abord.
    func followingWorks(limit: Int) async throws -> [Work]
    /// « Pas pour moi » : l'œuvre quitte mes fils ; elle reste sur le profil de son auteur.
    func hide(workID: String) async throws
    func unhide(workID: String) async throws
}

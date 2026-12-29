public protocol NotificationRepository: Sendable {
    func activity() async throws -> [ActivityItem]
    func hasUnread() async throws -> Bool
    func markRead() async throws
    /// Effacer une ligne de mon activité ; déjà partie, rien ne se passe.
    func remove(id: String) async throws
    func settings() async throws -> NotificationSettings
    func update(_ settings: NotificationSettings) async throws -> NotificationSettings
    /// Une décision de modération qui me concerne (`ref` d'une ligne d'activité de modération).
    func moderationNotice(id: String) async throws -> ModerationNotice
    /// Contester une décision qui me touche, dans les six mois.
    func appeal(decisionID: String, statement: String) async throws
}

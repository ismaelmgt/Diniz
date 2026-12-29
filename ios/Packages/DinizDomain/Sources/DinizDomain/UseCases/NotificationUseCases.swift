/// Activité du compte et choix des notifications.
public struct LoadActivity: Sendable {
    private let repository: any NotificationRepository
    public init(repository: any NotificationRepository) { self.repository = repository }
    public func callAsFunction() async throws -> [ActivityItem] { try await repository.activity() }
    public func hasUnread() async throws -> Bool { try await repository.hasUnread() }
    public func markRead() async throws { try await repository.markRead() }
    public func remove(id: String) async throws { try await repository.remove(id: id) }
    public func moderationNotice(id: String) async throws -> ModerationNotice { try await repository.moderationNotice(id: id) }
    public func appeal(decisionID: String, statement: String) async throws {
        try await repository.appeal(decisionID: decisionID, statement: statement)
    }
}

public struct ManageNotificationSettings: Sendable {
    private let repository: any NotificationRepository
    public init(repository: any NotificationRepository) { self.repository = repository }
    public func load() async throws -> NotificationSettings { try await repository.settings() }
    public func save(_ settings: NotificationSettings) async throws -> NotificationSettings { try await repository.update(settings) }
}

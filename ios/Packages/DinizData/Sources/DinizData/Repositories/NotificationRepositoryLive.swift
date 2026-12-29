import Foundation
import DinizDomain
import DinizNetwork

public struct NotificationRepositoryLive: NotificationRepository {
    private let client: Client
    private let baseURL: URL

    public init(client: Client, baseURL: URL) {
        self.client = client
        self.baseURL = baseURL
    }

    public func activity() async throws -> [ActivityItem] {
        try await mapUnavailable {
            switch try await client.listNotifications() {
            case .ok(let response):
                return try response.body.json.compactMap { n in
                    guard let kind = ActivityItem.Kind(rawValue: n.kind.rawValue) else { return nil }
                    return ActivityItem(
                        id: n.id, kind: kind, actorName: n.actorName, othersCount: n.othersCount, title: n.title,
                        points: n.points, rank: n.rank, createdAt: n.createdAt, isUnread: n.unread,
                        actorAvatarURL: mediaURL(n.actorAvatarUrl, baseURL: baseURL), actorHandle: n.actorHandle, ref: n.refId
                    )
                }
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func hasUnread() async throws -> Bool {
        try await mapUnavailable {
            switch try await client.getNotificationStatus() {
            case .ok(let response): return try response.body.json.hasUnread
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func remove(id: String) async throws {
        try await mapUnavailable {
            switch try await client.removeNotification(path: .init(notificationId: id)) {
            case .noContent: return
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func markRead() async throws {
        try await mapUnavailable {
            switch try await client.markNotificationsRead() {
            case .noContent: return
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func settings() async throws -> NotificationSettings {
        try await mapUnavailable {
            switch try await client.getNotificationSettings() {
            case .ok(let response): return Self.settings(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func update(_ s: NotificationSettings) async throws -> NotificationSettings {
        try await mapUnavailable {
            let body = Components.Schemas.NotificationSettingsIO(
                auraNegative: s.auraNegative, auraReceived: s.auraReceived,
                challenge: s.challenge, followRequest: s.followRequest, newCall: s.newCall, newWork: s.newWork,
                results: s.results, weeklyMail: s.weeklyMail
            )
            switch try await client.updateNotificationSettings(body: .json(body)) {
            case .ok(let response): return Self.settings(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func moderationNotice(id: String) async throws -> ModerationNotice {
        try await mapUnavailable {
            switch try await client.getModerationNotice(path: .init(decisionId: id)) {
            case .ok(let response):
                let n = try response.body.json
                return ModerationNotice(
                    id: n.decisionId, isAuthor: n.role == .author,
                    target: ModerationNotice.Target(rawValue: n.targetKind.rawValue) ?? .work,
                    targetLabel: n.targetLabel,
                    action: ModerationNotice.Action(rawValue: n.action.rawValue) ?? .warn,
                    rule: n.rule, statement: n.statement, days: (n.days ?? 0) > 0 ? n.days : nil,
                    isAutomated: n.automated, createdAt: n.createdAt,
                    appealUntil: n.contestable == true ? n.appealUntil : nil,
                    appeal: n.appeals?.first.map { a in
                        ModerationNotice.Appeal(
                            statement: a.statement, createdAt: a.createdAt,
                            outcome: ModerationNotice.Appeal.Outcome(rawValue: a.status ?? ""),
                            response: a.response
                        )
                    }
                )
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func appeal(decisionID: String, statement: String) async throws {
        try await mapUnavailable {
            switch try await client.appealModerationDecision(
                path: .init(decisionId: decisionID), body: .json(.init(statement: statement))
            ) {
            case .created: return
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    private static func settings(_ s: Components.Schemas.NotificationSettingsIO) -> NotificationSettings {
        NotificationSettings(
            auraReceived: s.auraReceived, auraNegative: s.auraNegative,
            challenge: s.challenge, results: s.results, newCall: s.newCall, followRequest: s.followRequest,
            newWork: s.newWork, weeklyMail: s.weeklyMail ?? false
        )
    }
}

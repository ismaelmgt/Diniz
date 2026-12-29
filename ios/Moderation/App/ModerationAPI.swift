import Foundation

/// Le serveur DINIZ, vu par l'app de modération : la file des signalements, les dossiers, les décisions, les recours,
/// l'examen automatique et l'état des services. Les routes sont réservées à l'équipe de modération.
struct ModerationAPI: Sendable {
    let baseURL: URL
    var token: String?

    enum Failure: Error, Equatable {
        case notSignedIn
        case notModerator
        case rejected(String)
        case unavailable

        var message: String {
            switch self {
            case .notSignedIn: String(localized: "La session a expiré : reconnecte-toi.")
            case .notModerator: String(localized: "Ce compte ne fait pas partie de l'équipe de modération.")
            case .rejected(let reason): reason
            case .unavailable: String(localized: "Le serveur ne répond pas. Réessaie dans un instant.")
            }
        }
    }

    // MARK: Session

    func login(handle: String, password: String) async throws -> String {
        let answer: LoginAnswer = try await send("POST", "/v1/sessions", body: LoginBody(handle: handle, password: password))
        return answer.accessToken
    }

    func me() async throws -> Me { try await send("GET", "/v1/accounts/me") }

    // MARK: Signalements

    func queue() async throws -> [CaseItem] { try await send("GET", "/v1/moderation/queue") }

    func caseDetail(kind: String, target: String) async throws -> CaseDetail {
        try await send("GET", "/v1/moderation/cases/\(kind)/\(escaped(target))")
    }

    func claim(kind: String, target: String) async throws {
        let _: Empty = try await send("POST", "/v1/moderation/cases/\(kind)/\(escaped(target))/claim")
    }

    func decide(_ decision: DecisionBody) async throws -> DecisionInfo {
        try await send("POST", "/v1/moderation/decisions", body: decision)
    }

    // MARK: Recours

    func appeals() async throws -> [AppealCase] { try await send("GET", "/v1/moderation/appeals") }

    func settle(decisionID: String, outcome: String, response: String) async throws {
        let _: Empty = try await send(
            "POST", "/v1/moderation/appeals/\(decisionID)/settle", body: SettleBody(outcome: outcome, response: response)
        )
    }

    // MARK: Examen automatique et santé

    func automated(days: Int = 7) async throws -> [AutomatedItem] {
        try await send("GET", "/v1/moderation/automated?days=\(days)")
    }

    func health() async throws -> Health { try await send("GET", "/v1/moderation/health") }

    /// Une décision automatique revue et laissée telle quelle.
    func check(decisionID: String) async throws {
        let _: Empty = try await send("POST", "/v1/moderation/automated/\(decisionID)/check")
    }

    // MARK: Le reste du moniteur

    func templates() async throws -> Templates { try await send("GET", "/v1/moderation/templates") }

    func suspended() async throws -> [SuspendedAccount] { try await send("GET", "/v1/moderation/suspended") }

    func journal(limit: Int = 100) async throws -> [JournalEntry] {
        try await send("GET", "/v1/moderation/journal?limit=\(limit)")
    }

    func problems() async throws -> [Problem] { try await send("GET", "/v1/moderation/problems") }

    func closeProblem(id: String) async throws {
        let _: Empty = try await send("POST", "/v1/moderation/problems/\(id)/done")
    }

    // MARK: Envoi

    private func send<Answer: Decodable>(_ method: String, _ path: String) async throws -> Answer {
        try await send(method, path, body: Optional<Empty>.none)
    }

    private func send<Answer: Decodable, Body: Encodable>(_ method: String, _ path: String, body: Body?) async throws -> Answer {
        guard let url = URL(string: path, relativeTo: baseURL) else { throw Failure.unavailable }
        var request = URLRequest(url: url, timeoutInterval: 20)
        request.httpMethod = method
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        request.setValue(String(localized: "DINIZ Modération, iPhone"), forHTTPHeaderField: "X-Diniz-Device")
        if let token { request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization") }
        if let body {
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
            request.httpBody = try Self.encoder.encode(body)
        }
        let data: Data
        let response: URLResponse
        do {
            (data, response) = try await URLSession.shared.data(for: request)
        } catch {
            throw Failure.unavailable
        }
        let status = (response as? HTTPURLResponse)?.statusCode ?? 0
        switch status {
        case 200..<300:
            if Answer.self == Empty.self || data.isEmpty, let empty = Empty() as? Answer { return empty }
            do {
                return try Self.decoder.decode(Answer.self, from: data)
            } catch {
                throw Failure.unavailable
            }
        case 401: throw Failure.notSignedIn
        default:
            let message = (try? Self.decoder.decode(ErrorBody.self, from: data))?.message ?? ""
            // Une route de l'équipe refusée sans autre raison : ce compte n'en fait pas partie.
            if status == 403, path.hasPrefix("/v1/moderation/queue") { throw Failure.notModerator }
            if !message.isEmpty { throw Failure.rejected(message) }
            throw Failure.unavailable
        }
    }

    private func escaped(_ value: String) -> String {
        value.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? value
    }

    private static let encoder: JSONEncoder = {
        let encoder = JSONEncoder()
        encoder.keyEncodingStrategy = .convertToSnakeCase
        return encoder
    }()

    private static let decoder: JSONDecoder = {
        let decoder = JSONDecoder()
        decoder.keyDecodingStrategy = .convertFromSnakeCase
        decoder.dateDecodingStrategy = .custom { decoder in
            let text = try decoder.singleValueContainer().decode(String.self)
            if let date = serverDate(text) { return date }
            throw DecodingError.dataCorrupted(.init(codingPath: decoder.codingPath, debugDescription: text))
        }
        return decoder
    }()
}

/// Une date du serveur (ISO 8601, en UTC, avec ou sans fractions de seconde, jusqu'à la microseconde).
func serverDate(_ text: String) -> Date? {
    var value = text
    // Les microsecondes du serveur : ramenées aux millisecondes, que lit le formateur.
    if let dot = value.firstIndex(of: "."),
       let end = value[dot...].firstIndex(where: { $0 == "Z" || $0 == "+" || $0 == "-" }) {
        let digits = value[value.index(after: dot)..<end].prefix(3)
        value = String(value[..<dot]) + "." + digits.padding(toLength: 3, withPad: "0", startingAt: 0) + String(value[end...])
    }
    let precise = ISO8601DateFormatter()
    precise.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
    return precise.date(from: value) ?? ISO8601DateFormatter().date(from: value)
}

// MARK: - Ce que le serveur envoie et reçoit

struct Empty: Codable { init() {} }

private struct ErrorBody: Decodable { let message: String? }

private struct LoginBody: Encodable {
    let handle: String
    let password: String
}

private struct LoginAnswer: Decodable { let accessToken: String }

struct Me: Decodable {
    let handle: String
    let displayName: String
}

/// Un dossier de la file : une œuvre, un compte ou un son, ses motifs et ses signalements.
struct CaseItem: Decodable, Identifiable, Hashable {
    let targetKind: String
    let target: String
    let targetLabel: String
    let reasons: [String]
    let severity: Int
    let reports: Int
    let verifiedReporters: Int
    let inReview: Bool
    let oldestAt: Date

    var id: String { "\(targetKind):\(target)" }
}

struct MediaInfo: Decodable, Hashable {
    let url: String
    let kind: String
    let posterUrl: String?
}

struct WorkInfo: Decodable, Hashable {
    let id: String
    let title: String
    let domain: String
    let media: MediaInfo
}

struct AccountInfo: Decodable, Hashable {
    let handle: String
    let displayName: String
    let avatarUrl: String?
}

struct ReportInfo: Decodable, Identifiable, Hashable {
    let id: String
    let reason: String
    let details: String
    let status: String
    let createdAt: Date
}

struct DecisionInfo: Decodable, Identifiable, Hashable {
    let id: String
    let targetKind: String
    let target: String
    let targetLabel: String
    let action: String
    let reason: String
    let rule: String
    let statement: String
    let days: Int?
    let automated: Bool
    let createdAt: Date
}

struct CaseDetail: Decodable, Hashable {
    let targetKind: String
    let target: String
    let targetLabel: String
    let work: WorkInfo?
    let workState: String?
    let account: AccountInfo?
    let suspendedUntil: Date?
    /// Un message signalé : son texte, ou ce qu'en garde le signalement s'il a disparu.
    let messageText: String?
    let reports: [ReportInfo]
    let decisions: [DecisionInfo]
}

struct DecisionBody: Encodable {
    let targetKind: String
    let target: String
    let action: String
    let reason: String
    let rule: String
    let statement: String
    let days: Int?
}

struct AppealInfo: Decodable, Hashable {
    let decisionId: String
    let statement: String
    let createdAt: Date
}

struct AppealCase: Decodable, Identifiable, Hashable {
    let appeal: AppealInfo
    let decision: DecisionInfo
    let file: CaseDetail
    let canSettle: Bool

    var id: String { appeal.decisionId }

    enum CodingKeys: String, CodingKey {
        case appeal, decision, canSettle
        case file = "case"
    }
}

private struct SettleBody: Encodable {
    let outcome: String
    let response: String
}

struct AutomatedItem: Decodable, Identifiable, Hashable {
    let decisionId: String
    let contentId: String
    let action: String
    let reason: String
    let statement: String
    let createdAt: Date
    let title: String
    let authorHandle: String
    let thumbnailUrl: String
    let mediaKind: String
    let scores: [String: Double]
    let superseded: Bool
    /// Une personne l'a revue et laissée telle quelle.
    let checked: Bool

    var id: String { decisionId }
}

struct Meter: Decodable, Hashable {
    let key: String
    let used: Int
    let limit: Int

    var ratio: Double { limit > 0 ? Double(used) / Double(limit) : 0 }
}

struct ServiceHealth: Decodable, Identifiable, Hashable {
    let key: String
    let state: String
    let count: Int
    let meters: [Meter]

    var id: String { key }
}

struct Health: Decodable, Hashable {
    let services: [ServiceHealth]
    let checkedAt: Date
}

/// Une motivation type : règle et phrase déjà écrites pour un motif.
struct Template: Decodable, Identifiable, Hashable {
    let key: String
    let label: String
    let kinds: [String]
    let actions: [String]
    let reason: String
    let rule: String
    let statement: String

    var id: String { key }
}

struct Templates: Decodable, Hashable {
    let decisions: [Template]
    let appealUpheld: String
    let appealOverturned: String
}

struct SuspendedAccount: Decodable, Identifiable, Hashable {
    let handle: String
    let displayName: String
    let until: Date
    let decision: DecisionInfo?
    let appealOpen: Bool

    var id: String { handle }
}

struct JournalEntry: Decodable, Identifiable, Hashable {
    let decision: DecisionInfo
    /// Vide pour l'examen automatique.
    let moderatorHandle: String

    var id: String { decision.id }
}

/// Un problème de l'app signalé par un membre : rien à décider, seulement à voir.
struct Problem: Decodable, Identifiable, Hashable {
    let id: String
    let reason: String
    let details: String
    let reporterHandle: String
    let createdAt: Date
}

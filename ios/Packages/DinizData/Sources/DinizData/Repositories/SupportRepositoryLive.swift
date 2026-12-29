import Foundation
import DinizDomain
import DinizNetwork
import OpenAPIRuntime

public struct SupportRepositoryLive: SupportRepository {
    private let client: Client

    public init(client: Client) {
        self.client = client
    }

    public func report(kind: ReportKind, target: String, reason: ReportReason, details: String) async throws -> Report {
        try await mapUnavailable {
            let body = Components.Schemas.ReportIn(
                details: details,
                kind: .init(rawValue: kind.rawValue) ?? .problem,
                reason: .init(rawValue: reason.rawValue) ?? .other,
                target: target
            )
            switch try await client.createReport(body: .json(body)) {
            case .created(let response): return Self.report(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .tooManyRequests(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func myReports() async throws -> [Report] {
        try await mapUnavailable {
            switch try await client.listMyReports() {
            case .ok(let response): return try response.body.json.map(Self.report)
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func legalText(_ page: LegalPage) async throws -> LegalText {
        try await mapUnavailable {
            switch try await client.getLegalText(path: .init(page: .init(rawValue: page.rawValue) ?? .mentions)) {
            case .ok(let response):
                let out = try response.body.json
                return LegalText(page: page, title: out.title, markdown: out.markdown)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func downloadArchive() async throws -> URL {
        try await mapUnavailable {
            switch try await client.downloadMyArchive() {
            case .ok(let response):
                let data = try await Data(collecting: try response.body.applicationZip, upTo: 4 * 1024 * 1024 * 1024)
                let url = FileManager.default.temporaryDirectory.appendingPathComponent("diniz-archive.zip")
                try data.write(to: url, options: .atomic)
                return url
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func requestDeletion(confirmHandle: String) async throws -> Date {
        try await mapUnavailable {
            switch try await client.requestAccountDeletion(body: .json(.init(handle: confirmHandle))) {
            case .ok(let response): return try response.body.json.erasedAt
            case .unauthorized: throw DinizFailure.notSignedIn
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    private static func report(_ r: Components.Schemas.ReportOut) -> Report {
        Report(
            id: r.id,
            kind: ReportKind(rawValue: r.kind.rawValue) ?? .problem,
            targetLabel: r.targetLabel,
            reason: ReportReason(rawValue: r.reason.rawValue) ?? .other,
            isReviewed: r.status == .reviewed,
            createdAt: r.createdAt
        )
    }
}

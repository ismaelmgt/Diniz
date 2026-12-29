import Foundation

public struct SendReport: Sendable {
    private let repository: any SupportRepository
    public init(repository: any SupportRepository) { self.repository = repository }
    public func callAsFunction(kind: ReportKind, target: String, reason: ReportReason, details: String) async throws -> Report {
        try await repository.report(kind: kind, target: target, reason: reason, details: details)
    }
}

public struct LoadMyReports: Sendable {
    private let repository: any SupportRepository
    public init(repository: any SupportRepository) { self.repository = repository }
    public func callAsFunction() async throws -> [Report] { try await repository.myReports() }
}

public struct DownloadMyArchive: Sendable {
    private let repository: any SupportRepository
    public init(repository: any SupportRepository) { self.repository = repository }
    public func callAsFunction() async throws -> URL { try await repository.downloadArchive() }
}

public struct DeleteMyAccount: Sendable {
    private let repository: any SupportRepository
    public init(repository: any SupportRepository) { self.repository = repository }
    public func callAsFunction(confirmHandle: String) async throws -> Date {
        try await repository.requestDeletion(confirmHandle: confirmHandle)
    }
}

public struct LoadLegalText: Sendable {
    private let repository: any SupportRepository
    public init(repository: any SupportRepository) { self.repository = repository }
    public func callAsFunction(_ page: LegalPage) async throws -> LegalText { try await repository.legalText(page) }
}

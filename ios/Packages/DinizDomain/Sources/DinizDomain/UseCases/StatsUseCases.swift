import Foundation

/// Statistiques du créateur sur lui-même : chiffres, donateurs, œuvres, export.
public struct LoadMyStats: Sendable {
    private let repository: any StatsRepository
    public init(repository: any StatsRepository) { self.repository = repository }
    public func callAsFunction(period: StatsPeriod) async throws -> MyStats { try await repository.overview(period: period) }
}

public struct LoadMyDonors: Sendable {
    private let repository: any StatsRepository
    public init(repository: any StatsRepository) { self.repository = repository }
    public func callAsFunction(period: StatsPeriod) async throws -> [Donor] { try await repository.donors(period: period) }
}

public struct LoadMyWorkStats: Sendable {
    private let repository: any StatsRepository
    public init(repository: any StatsRepository) { self.repository = repository }
    public func callAsFunction(period: StatsPeriod) async throws -> [WorkStats] { try await repository.works(period: period) }
    public func callAsFunction(workID: String, period: StatsPeriod) async throws -> WorkStats {
        try await repository.work(id: workID, period: period)
    }
}

public struct ExportMyStats: Sendable {
    private let repository: any StatsRepository
    public init(repository: any StatsRepository) { self.repository = repository }
    public func callAsFunction(period: StatsPeriod) async throws -> URL { try await repository.exportCSV(period: period) }
}

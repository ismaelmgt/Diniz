import Foundation

public protocol StatsRepository: Sendable {
    func overview(period: StatsPeriod) async throws -> MyStats
    func donors(period: StatsPeriod) async throws -> [Donor]
    func works(period: StatsPeriod) async throws -> [WorkStats]
    func work(id: String, period: StatsPeriod) async throws -> WorkStats
    /// Fichier CSV (séparateur « ; », pour Excel, Numbers ou Sheets), écrit dans un dossier temporaire.
    func exportCSV(period: StatsPeriod) async throws -> URL
}

import Foundation
import Observation
import DinizDomain

/// Mes statistiques : vue d'ensemble, donateurs, œuvres, export CSV. Visibles par moi seul.
@MainActor
@Observable
public final class StatsViewModel {
    public enum DonorOrder: Sendable { case byAura, recent }

    public private(set) var period: StatsPeriod = .month
    public private(set) var stats: MyStats?
    public private(set) var donors: [Donor] = []
    public var donorOrder: DonorOrder = .byAura
    public private(set) var works: [WorkStats] = []
    /// Œuvre ouverte depuis l'atelier ou la liste « Par œuvre ».
    public private(set) var work: WorkStats?
    public private(set) var loadState: LoadState = .idle
    public private(set) var exportURL: URL?
    public private(set) var isExporting = false
    public private(set) var message: String?

    private let loadMyStats: LoadMyStats
    private let loadMyDonors: LoadMyDonors
    private let loadMyWorkStats: LoadMyWorkStats
    private let exportMyStats: ExportMyStats

    public init(
        loadMyStats: LoadMyStats, loadMyDonors: LoadMyDonors, loadMyWorkStats: LoadMyWorkStats, exportMyStats: ExportMyStats
    ) {
        self.loadMyStats = loadMyStats
        self.loadMyDonors = loadMyDonors
        self.loadMyWorkStats = loadMyWorkStats
        self.exportMyStats = exportMyStats
    }

    public var sortedDonors: [Donor] {
        switch donorOrder {
        case .byAura: donors
        case .recent: donors.sorted { $0.lastGivenAt > $1.lastGivenAt }
        }
    }

    public func load() async {
        loadState = .loading
        do {
            stats = try await loadMyStats(period: period)
            loadState = .loaded
        } catch {
            loadState = .failed
        }
    }

    public func select(_ period: StatsPeriod) async {
        guard period != self.period else { return }
        self.period = period
        exportURL = nil
        await load()
    }

    public func loadDonors() async {
        donors = (try? await loadMyDonors(period: period)) ?? []
    }

    public func loadWorks() async {
        works = (try? await loadMyWorkStats(period: .all)) ?? []
    }

    /// Métriques d'une œuvre, depuis sa création.
    public func open(workID: String) async {
        if work?.id != workID { work = works.first { $0.id == workID } }
        if let fresh = try? await loadMyWorkStats(workID: workID, period: .all) { work = fresh }
    }

    public func export() async {
        guard !isExporting else { return }
        isExporting = true
        message = nil
        defer { isExporting = false }
        do {
            exportURL = try await exportMyStats(period: period)
        } catch {
            message = String(localized: "L'export n'a pas pu être préparé. Réessaie dans un instant.")
        }
    }
}

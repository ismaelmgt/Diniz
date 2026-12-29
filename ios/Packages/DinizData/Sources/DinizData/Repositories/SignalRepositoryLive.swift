import Foundation
import DinizDomain
import DinizNetwork

/// File d'attente des visionnages, envoyée par lots de 20 (ou au passage en arrière-plan).
/// Un envoi raté est abandonné : ces données ne doivent jamais gêner l'usage de l'app.
public actor SignalRepositoryLive: SignalRepository {
    private let client: Client
    private var pending: [WorkView] = []
    private static let batch = 20

    public init(client: Client) {
        self.client = client
    }

    public func record(_ view: WorkView) async {
        pending.append(view)
        if pending.count >= Self.batch { await flush() }
    }

    public func flush() async {
        guard !pending.isEmpty else { return }
        let views = pending
        pending = []
        let body = Components.Schemas.SignalBatchIn(views: views.compactMap { view in
            guard let surface = Components.Schemas.Surface(rawValue: view.surface.rawValue) else { return nil }
            return .init(
                contentId: view.workID,
                dwellMs: view.dwellMilliseconds,
                position: view.position,
                seenAt: view.seenAt,
                surface: surface,
                watchedRatio: view.watchedRatio
            )
        })
        _ = try? await client.recordViews(body: .json(body))
    }
}

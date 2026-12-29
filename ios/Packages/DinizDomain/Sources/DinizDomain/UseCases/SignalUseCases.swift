/// Journal des visionnages : il n'influence rien pour l'instant, il prépare l'entraînement de la recommandation.
public struct RecordWorkView: Sendable {
    private let repository: any SignalRepository
    public init(repository: any SignalRepository) { self.repository = repository }
    public func callAsFunction(_ view: WorkView) async { await repository.record(view) }
}

public struct FlushWorkViews: Sendable {
    private let repository: any SignalRepository
    public init(repository: any SignalRepository) { self.repository = repository }
    public func callAsFunction() async { await repository.flush() }
}
